//! Rust-owned Library view preferences: display mode, grid columns, sort order and
//! which sections (quick access, pinned, source chips, subtitles) are shown.

use core_domain::{DomainError, DomainResult};
use serde::{Deserialize, Serialize};

use super::SettingsService;

pub const LIBRARY_VIEW_KEY: &str = "ui.library_view_v1";

pub const MIN_GRID_COLUMNS: u8 = 2;
pub const MAX_GRID_COLUMNS: u8 = 4;
pub const DEFAULT_GRID_COLUMNS: u8 = 3;

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "snake_case")]
pub enum LibraryViewMode {
    /// Full-width rows with cover, title and subtitle.
    List,
    /// Square covers with the title below.
    #[default]
    Grid,
    /// Horizontal cover + title tiles (the original Library look).
    Compact,
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq, Default)]
#[serde(rename_all = "snake_case")]
pub enum LibrarySortOrder {
    #[default]
    Default,
    AddedNewest,
    AddedOldest,
    NameAsc,
    NameDesc,
    MostTracks,
}

impl LibrarySortOrder {
    /// Parses the legacy Android `LibraryPlaylistSort` enum name.
    pub fn from_legacy_name(raw: &str) -> Self {
        match raw.trim() {
            "ADDED_NEWEST" => Self::AddedNewest,
            "ADDED_OLDEST" => Self::AddedOldest,
            "NAME_ASC" => Self::NameAsc,
            "NAME_DESC" => Self::NameDesc,
            "MOST_TRACKS" => Self::MostTracks,
            _ => Self::Default,
        }
    }
}

fn default_true() -> bool {
    true
}

fn default_columns() -> u8 {
    DEFAULT_GRID_COLUMNS
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
pub struct LibraryViewPrefs {
    #[serde(default)]
    pub mode: LibraryViewMode,
    #[serde(default = "default_columns")]
    pub grid_columns: u8,
    #[serde(default)]
    pub sort: LibrarySortOrder,
    #[serde(default = "default_true")]
    pub show_quick_access: bool,
    #[serde(default = "default_true")]
    pub show_pinned_section: bool,
    #[serde(default = "default_true")]
    pub show_source_chips: bool,
    #[serde(default = "default_true")]
    pub show_subtitles: bool,
}

impl Default for LibraryViewPrefs {
    fn default() -> Self {
        Self {
            mode: LibraryViewMode::default(),
            grid_columns: DEFAULT_GRID_COLUMNS,
            sort: LibrarySortOrder::default(),
            show_quick_access: true,
            show_pinned_section: true,
            show_source_chips: true,
            show_subtitles: true,
        }
    }
}

impl LibraryViewPrefs {
    /// First-run preferences seeded from the legacy Android grid/sort values.
    pub fn from_legacy(legacy_grid: bool, legacy_sort: &str) -> Self {
        Self {
            mode: if legacy_grid {
                LibraryViewMode::Grid
            } else {
                LibraryViewMode::List
            },
            sort: LibrarySortOrder::from_legacy_name(legacy_sort),
            ..Self::default()
        }
    }

    fn normalized(self) -> Self {
        Self {
            grid_columns: self.grid_columns.clamp(MIN_GRID_COLUMNS, MAX_GRID_COLUMNS),
            ..self
        }
    }
}

impl SettingsService {
    /// Loads the Library view preferences. The legacy values only seed (and persist)
    /// the very first value; afterwards the stored preferences are authoritative.
    pub fn load_library_view_prefs(
        &self,
        legacy_grid: bool,
        legacy_sort: &str,
    ) -> DomainResult<LibraryViewPrefs> {
        if let Some(raw) = self.store.get(LIBRARY_VIEW_KEY)? {
            if let Ok(parsed) = serde_json::from_str::<LibraryViewPrefs>(&raw) {
                return Ok(parsed.normalized());
            }
        }
        self.save_library_view_prefs(LibraryViewPrefs::from_legacy(legacy_grid, legacy_sort))
    }

    /// Validates and persists the Library view preferences.
    pub fn save_library_view_prefs(
        &self,
        prefs: LibraryViewPrefs,
    ) -> DomainResult<LibraryViewPrefs> {
        let normalized = prefs.normalized();
        let serialized = serde_json::to_string(&normalized)
            .map_err(|e| DomainError::Internal(format!("library view serialize error: {e}")))?;
        self.store.set(LIBRARY_VIEW_KEY, &serialized)?;
        Ok(normalized)
    }

    /// Restores every Library view preference to its default.
    pub fn reset_library_view_prefs(&self) -> DomainResult<LibraryViewPrefs> {
        self.save_library_view_prefs(LibraryViewPrefs::default())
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

    #[test]
    fn first_load_seeds_from_legacy_and_persists() {
        let (svc, store) = make_service();
        let prefs = svc.load_library_view_prefs(false, "NAME_DESC").unwrap();
        assert_eq!(prefs.mode, LibraryViewMode::List);
        assert_eq!(prefs.sort, LibrarySortOrder::NameDesc);
        assert!(store.get(LIBRARY_VIEW_KEY).unwrap().is_some());
        // Stored value wins over later legacy hints.
        let again = svc.load_library_view_prefs(true, "DEFAULT").unwrap();
        assert_eq!(again, prefs);
    }

    #[test]
    fn columns_are_clamped_and_missing_fields_default() {
        let (svc, store) = make_service();
        store
            .set(LIBRARY_VIEW_KEY, r#"{"mode":"compact","grid_columns":9}"#)
            .unwrap();
        let prefs = svc.load_library_view_prefs(true, "").unwrap();
        assert_eq!(prefs.mode, LibraryViewMode::Compact);
        assert_eq!(prefs.grid_columns, MAX_GRID_COLUMNS);
        assert!(prefs.show_quick_access && prefs.show_subtitles);
        let saved = svc
            .save_library_view_prefs(LibraryViewPrefs {
                grid_columns: 0,
                ..prefs
            })
            .unwrap();
        assert_eq!(saved.grid_columns, MIN_GRID_COLUMNS);
    }

    #[test]
    fn corrupt_value_falls_back_and_reset_restores_defaults() {
        let (svc, store) = make_service();
        store.set(LIBRARY_VIEW_KEY, "not json").unwrap();
        let prefs = svc.load_library_view_prefs(true, "MOST_TRACKS").unwrap();
        assert_eq!(prefs.sort, LibrarySortOrder::MostTracks);
        assert_eq!(
            svc.reset_library_view_prefs().unwrap(),
            LibraryViewPrefs::default()
        );
    }
}
