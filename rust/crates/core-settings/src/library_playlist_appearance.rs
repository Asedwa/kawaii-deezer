//! Per-playlist Library card appearance (span, shape, style, custom cover).
//!
//! Appearance is purely local: Deezer has no equivalent, so nothing here is synced.

use core_domain::{DomainError, DomainResult};
use serde::{Deserialize, Serialize};

use super::SettingsService;

pub const LIBRARY_PLAYLIST_APPEARANCE_KEY: &str = "ui.library_playlist_appearance_v1";

/// Android `QuickCardShape` names.
pub const PLAYLIST_CARD_SHAPES: &[&str] = &["ROUNDED", "SQUIRCLE", "CIRCLE", "SHARP"];
/// Android `QuickCardStyle` names.
pub const PLAYLIST_CARD_STYLES: &[&str] = &["THEME_ADAPTIVE", "VIBRANT_GRADIENT"];

const MAX_COVER_STEM_LEN: usize = 80;

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "snake_case")]
pub enum PlaylistCardSpan {
    #[default]
    Normal,
    Wide,
    Full,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct PlaylistAppearance {
    pub playlist_id: String,
    #[serde(default)]
    pub span: PlaylistCardSpan,
    #[serde(default)]
    pub shape: Option<String>,
    #[serde(default)]
    pub style: Option<String>,
    #[serde(default)]
    pub custom_cover_file: Option<String>,
}

impl PlaylistAppearance {
    fn is_default(&self) -> bool {
        self.span == PlaylistCardSpan::Normal
            && self.shape.is_none()
            && self.style.is_none()
            && self.custom_cover_file.is_none()
    }
}

fn known_value(raw: Option<String>, allowed: &[&str]) -> Option<String> {
    raw.and_then(|v| {
        let trimmed = v.trim();
        allowed
            .iter()
            .find(|candidate| **candidate == trimmed)
            .map(|candidate| (*candidate).to_string())
    })
}

/// Accepts only a bare `<stem>.png` file name inside the app's cover directory.
fn safe_cover_file(raw: Option<String>) -> Option<String> {
    raw.and_then(|name| {
        let stem = name.strip_suffix(".png")?;
        let valid = !stem.is_empty()
            && stem.len() <= MAX_COVER_STEM_LEN
            && stem
                .chars()
                .all(|c| c.is_ascii_alphanumeric() || c == '_' || c == '-');
        valid.then_some(name)
    })
}

fn sanitize(appearance: PlaylistAppearance) -> Option<PlaylistAppearance> {
    let playlist_id = appearance.playlist_id.trim().to_string();
    if playlist_id.is_empty() {
        return None;
    }
    let clean = PlaylistAppearance {
        playlist_id,
        span: appearance.span,
        shape: known_value(appearance.shape, PLAYLIST_CARD_SHAPES),
        style: known_value(appearance.style, PLAYLIST_CARD_STYLES),
        custom_cover_file: safe_cover_file(appearance.custom_cover_file),
    };
    (!clean.is_default()).then_some(clean)
}

fn normalize(raw: Vec<PlaylistAppearance>) -> Vec<PlaylistAppearance> {
    let mut out: Vec<PlaylistAppearance> = Vec::with_capacity(raw.len());
    for item in raw.into_iter().filter_map(sanitize) {
        if let Some(existing) = out.iter_mut().find(|e| e.playlist_id == item.playlist_id) {
            *existing = item;
        } else {
            out.push(item);
        }
    }
    out
}

impl SettingsService {
    pub fn playlist_appearances(&self) -> DomainResult<Vec<PlaylistAppearance>> {
        let Some(raw) = self.store.get(LIBRARY_PLAYLIST_APPEARANCE_KEY)? else {
            return Ok(Vec::new());
        };
        Ok(serde_json::from_str::<Vec<PlaylistAppearance>>(&raw)
            .map(normalize)
            .unwrap_or_default())
    }

    fn save_playlist_appearances(
        &self,
        items: Vec<PlaylistAppearance>,
    ) -> DomainResult<Vec<PlaylistAppearance>> {
        let normalized = normalize(items);
        let serialized = serde_json::to_string(&normalized).map_err(|e| {
            DomainError::Internal(format!("playlist appearance serialize error: {e}"))
        })?;
        self.store
            .set(LIBRARY_PLAYLIST_APPEARANCE_KEY, &serialized)?;
        Ok(normalized)
    }

    /// Upserts one playlist's appearance; an all-default appearance removes the entry.
    pub fn set_playlist_appearance(
        &self,
        appearance: PlaylistAppearance,
    ) -> DomainResult<Vec<PlaylistAppearance>> {
        let id = appearance.playlist_id.trim().to_string();
        if id.is_empty() {
            return Err(DomainError::InvalidInput("playlist id is empty".into()));
        }
        let mut items = self.playlist_appearances()?;
        items.retain(|i| i.playlist_id != id);
        items.push(appearance);
        self.save_playlist_appearances(items)
    }

    pub fn clear_playlist_appearance(
        &self,
        playlist_id: &str,
    ) -> DomainResult<Vec<PlaylistAppearance>> {
        let mut items = self.playlist_appearances()?;
        items.retain(|i| i.playlist_id != playlist_id);
        self.save_playlist_appearances(items)
    }

    /// Drops appearance entries for playlists that no longer exist.
    pub fn prune_playlist_appearances(
        &self,
        existing_ids: &[String],
    ) -> DomainResult<Vec<PlaylistAppearance>> {
        let items = self.playlist_appearances()?;
        let before = items.len();
        let kept: Vec<PlaylistAppearance> = items
            .into_iter()
            .filter(|i| existing_ids.contains(&i.playlist_id))
            .collect();
        if kept.len() == before {
            return Ok(kept);
        }
        self.save_playlist_appearances(kept)
    }
}

#[cfg(test)]
mod tests {
    use std::sync::Arc;

    use super::*;
    use crate::MemoryStore;

    fn make_service() -> SettingsService {
        SettingsService::new(Arc::new(MemoryStore::default()))
    }

    fn appearance(id: &str) -> PlaylistAppearance {
        PlaylistAppearance {
            playlist_id: id.into(),
            span: PlaylistCardSpan::Normal,
            shape: None,
            style: None,
            custom_cover_file: None,
        }
    }

    #[test]
    fn set_get_and_clear() {
        let svc = make_service();
        let saved = svc
            .set_playlist_appearance(PlaylistAppearance {
                span: PlaylistCardSpan::Wide,
                shape: Some("ROUNDED".into()),
                ..appearance("deezer:1")
            })
            .unwrap();
        assert_eq!(saved.len(), 1);
        let read = svc.playlist_appearances().unwrap();
        assert_eq!(read[0].span, PlaylistCardSpan::Wide);
        assert_eq!(read[0].shape.as_deref(), Some("ROUNDED"));
        assert!(svc
            .clear_playlist_appearance("deezer:1")
            .unwrap()
            .is_empty());
    }

    #[test]
    fn rejects_cover_path_traversal() {
        let svc = make_service();
        for bad in ["../x.png", "/a.png", "a.jpg", ".png", "a b.png"] {
            let saved = svc
                .set_playlist_appearance(PlaylistAppearance {
                    span: PlaylistCardSpan::Full,
                    custom_cover_file: Some(bad.into()),
                    ..appearance("p")
                })
                .unwrap();
            assert_eq!(saved[0].custom_cover_file, None, "{bad}");
        }
        let ok = svc
            .set_playlist_appearance(PlaylistAppearance {
                custom_cover_file: Some("deezer_123.png".into()),
                ..appearance("p")
            })
            .unwrap();
        assert_eq!(ok[0].custom_cover_file.as_deref(), Some("deezer_123.png"));
    }

    #[test]
    fn unknown_shape_style_dropped() {
        let svc = make_service();
        let saved = svc
            .set_playlist_appearance(PlaylistAppearance {
                span: PlaylistCardSpan::Wide,
                shape: Some("BLOB".into()),
                style: Some("NEON".into()),
                ..appearance("p")
            })
            .unwrap();
        assert_eq!(saved[0].shape, None);
        assert_eq!(saved[0].style, None);
        // All-default entries are not stored.
        assert!(svc
            .set_playlist_appearance(appearance("p"))
            .unwrap()
            .is_empty());
    }

    #[test]
    fn prune_removes_missing_ids() {
        let svc = make_service();
        for id in ["a", "b"] {
            svc.set_playlist_appearance(PlaylistAppearance {
                span: PlaylistCardSpan::Full,
                ..appearance(id)
            })
            .unwrap();
        }
        let kept = svc.prune_playlist_appearances(&["a".to_string()]).unwrap();
        assert_eq!(kept.len(), 1);
        assert_eq!(kept[0].playlist_id, "a");
    }
}
