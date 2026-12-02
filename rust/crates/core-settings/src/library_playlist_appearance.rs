//! Per-playlist Library card appearance (form, style, custom cover).
//!
//! Appearance is purely local: Deezer has no equivalent, so nothing here is synced.

use core_domain::{DomainError, DomainResult};
use serde::{Deserialize, Serialize};

use super::SettingsService;

pub const LIBRARY_PLAYLIST_APPEARANCE_KEY: &str = "ui.library_playlist_appearance_v1";

/// Card background styles: plain theme card, accent-tinted, or transparent with an outline.
pub const PLAYLIST_CARD_STYLES: &[&str] = &["CARD", "TINTED", "OUTLINED"];

const MAX_COVER_STEM_LEN: usize = 80;

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "snake_case")]
pub enum PlaylistCardForm {
    /// Follows the global Library card layout.
    #[default]
    #[serde(alias = "normal")]
    Default,
    /// Square cover with the title below.
    Square,
    /// Horizontal card: cover on the left, title on the right.
    #[serde(alias = "wide")]
    Rectangle,
    /// Full-row horizontal banner with a larger cover.
    #[serde(alias = "full")]
    Banner,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct PlaylistAppearance {
    pub playlist_id: String,
    #[serde(default, alias = "span")]
    pub form: PlaylistCardForm,
    #[serde(default)]
    pub style: Option<String>,
    #[serde(default)]
    pub custom_cover_file: Option<String>,
}

impl PlaylistAppearance {
    fn is_default(&self) -> bool {
        self.form == PlaylistCardForm::Default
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
        form: appearance.form,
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
        let _guard = self.write_lock.lock().map_err(crate::poisoned)?;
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
        let _guard = self.write_lock.lock().map_err(crate::poisoned)?;
        let id = playlist_id.trim();
        let mut items = self.playlist_appearances()?;
        items.retain(|i| i.playlist_id != id);
        self.save_playlist_appearances(items)
    }

    /// Drops appearance entries for playlists that no longer exist.
    pub fn prune_playlist_appearances(
        &self,
        existing_ids: &[String],
    ) -> DomainResult<Vec<PlaylistAppearance>> {
        let _guard = self.write_lock.lock().map_err(crate::poisoned)?;
        let items = self.playlist_appearances()?;
        let before = items.len();
        let existing: std::collections::HashSet<&str> =
            existing_ids.iter().map(String::as_str).collect();
        let kept: Vec<PlaylistAppearance> = items
            .into_iter()
            .filter(|i| existing.contains(i.playlist_id.as_str()))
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
    use crate::{KeyValueStore, MemoryStore};

    fn make_service() -> (SettingsService, Arc<MemoryStore>) {
        let store = Arc::new(MemoryStore::default());
        (SettingsService::new(store.clone()), store)
    }

    fn appearance(id: &str) -> PlaylistAppearance {
        PlaylistAppearance {
            playlist_id: id.into(),
            form: PlaylistCardForm::Default,
            style: None,
            custom_cover_file: None,
        }
    }

    #[test]
    fn set_get_and_clear() {
        let (svc, _) = make_service();
        let saved = svc
            .set_playlist_appearance(PlaylistAppearance {
                form: PlaylistCardForm::Rectangle,
                style: Some("TINTED".into()),
                ..appearance("deezer:1")
            })
            .unwrap();
        assert_eq!(saved.len(), 1);
        let read = svc.playlist_appearances().unwrap();
        assert_eq!(read[0].form, PlaylistCardForm::Rectangle);
        assert_eq!(read[0].style.as_deref(), Some("TINTED"));
        assert!(svc
            .clear_playlist_appearance("deezer:1")
            .unwrap()
            .is_empty());
    }

    #[test]
    fn legacy_span_values_map_to_forms() {
        let (svc, store) = make_service();
        store
            .set(
                LIBRARY_PLAYLIST_APPEARANCE_KEY,
                r#"[{"playlist_id":"a","span":"wide","shape":"ROUNDED"},
                    {"playlist_id":"b","span":"full"},
                    {"playlist_id":"c","span":"normal","style":"VIBRANT_GRADIENT"}]"#,
            )
            .unwrap();
        let read = svc.playlist_appearances().unwrap();
        assert_eq!(read.len(), 2);
        assert_eq!(read[0].form, PlaylistCardForm::Rectangle);
        assert_eq!(read[1].form, PlaylistCardForm::Banner);
    }

    #[test]
    fn rejects_cover_path_traversal() {
        let (svc, _) = make_service();
        for bad in ["../x.png", "/a.png", "a.jpg", ".png", "a b.png"] {
            let saved = svc
                .set_playlist_appearance(PlaylistAppearance {
                    form: PlaylistCardForm::Banner,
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
    fn unknown_style_dropped_and_defaults_not_stored() {
        let (svc, _) = make_service();
        let saved = svc
            .set_playlist_appearance(PlaylistAppearance {
                form: PlaylistCardForm::Square,
                style: Some("NEON".into()),
                ..appearance("p")
            })
            .unwrap();
        assert_eq!(saved[0].style, None);
        assert!(svc
            .set_playlist_appearance(appearance("p"))
            .unwrap()
            .is_empty());
    }

    #[test]
    fn prune_removes_missing_ids() {
        let (svc, _) = make_service();
        for id in ["a", "b"] {
            svc.set_playlist_appearance(PlaylistAppearance {
                form: PlaylistCardForm::Square,
                ..appearance(id)
            })
            .unwrap();
        }
        let kept = svc.prune_playlist_appearances(&["a".to_string()]).unwrap();
        assert_eq!(kept.len(), 1);
        assert_eq!(kept[0].playlist_id, "a");
    }
}
