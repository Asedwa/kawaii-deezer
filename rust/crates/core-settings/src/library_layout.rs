//! Rust-owned Library screen layout: widget catalog, validation, and persistence.
//!
//! The Library layout reuses the Home widget item/patch types so both screens share
//! one data contract across the FFI boundary.

use core_domain::{DomainError, DomainResult};

use super::home_layout::{
    allocate_instance_id, apply_layout_patch, insert_layout_widget, move_layout_widget,
    new_item_from_entry, normalize_layout_items, remove_layout_widget, reorder_layout_widgets,
    HomeWidgetCatalogEntry, HomeWidgetItem, HomeWidgetPatch, HomeWidgetSize, HomeWidgetStyle,
};
use super::SettingsService;

pub const LIBRARY_LAYOUT_KEY: &str = "ui.library_layout_v1";
/// Marks that the saved-albums block was offered once to an existing layout.
pub const LIBRARY_SAVED_ALBUMS_INSERTED_KEY: &str = "ui.library_saved_albums_inserted_v1";

pub type LibraryWidgetItem = HomeWidgetItem;
pub type LibraryWidgetCatalogEntry = HomeWidgetCatalogEntry;
pub type LibraryWidgetPatch = HomeWidgetPatch;

/// Maps a raw Library widget identifier to its canonical kind.
pub fn canonical_library_widget_kind(raw: &str) -> Option<&'static str> {
    match raw.trim() {
        "lib_flow" => Some("lib_flow"),
        "lib_downloads" => Some("lib_downloads"),
        "lib_device_music" => Some("lib_device_music"),
        "lib_saved_albums" => Some("lib_saved_albums"),
        "lib_playlists" => Some("lib_playlists"),
        "lib_summary" => Some("lib_summary"),
        "lib_favorites_shuffle" => Some("lib_favorites_shuffle"),
        "lib_lucky_playlist" => Some("lib_lucky_playlist"),
        "lib_most_played" => Some("lib_most_played"),
        "lib_recent_playlists" => Some("lib_recent_playlists"),
        _ => None,
    }
}

#[allow(clippy::too_many_arguments)]
fn entry(
    kind: &str,
    category: &str,
    title: &str,
    description: &str,
    style: HomeWidgetStyle,
    default_max_items: u8,
    min_items: u8,
    max_items_limit: u8,
) -> LibraryWidgetCatalogEntry {
    LibraryWidgetCatalogEntry {
        kind: kind.into(),
        category: category.into(),
        title: title.into(),
        description: description.into(),
        default_size: HomeWidgetSize::Normal,
        default_style: style,
        default_max_items,
        min_items,
        max_items_limit,
        supports_item_count: max_items_limit > 1,
        supports_accent: true,
        allow_multiple: false,
    }
}

/// Returns the complete catalog of Library blocks and widgets.
pub fn library_widget_catalog() -> Vec<LibraryWidgetCatalogEntry> {
    vec![
        entry(
            "lib_flow",
            "block",
            "Deezer Flow",
            "Kişisel sonsuz müzik akışını kitaplıktan başlat",
            HomeWidgetStyle::Tinted,
            1,
            1,
            1,
        ),
        entry(
            "lib_downloads",
            "block",
            "İndirilenler",
            "Cihaza indirilen şarkılar; tek dokunuşla çal veya karıştır",
            HomeWidgetStyle::Card,
            1,
            1,
            1,
        ),
        entry(
            "lib_device_music",
            "block",
            "Cihaz Müziği",
            "Telefondaki yerel müzik dosyaları",
            HomeWidgetStyle::Card,
            1,
            1,
            1,
        ),
        entry(
            "lib_saved_albums",
            "widget",
            "Albümler",
            "Kaydettiğin albümler; Deezer ile senkron",
            HomeWidgetStyle::Minimal,
            1,
            1,
            1,
        ),
        entry(
            "lib_playlists",
            "block",
            "Çalma Listeleri",
            "Tüm çalma listelerin; filtre, arama ve sıralama ile",
            HomeWidgetStyle::Minimal,
            1,
            1,
            1,
        ),
        entry(
            "lib_summary",
            "widget",
            "Kitaplık Özeti",
            "Liste, şarkı ve favori sayıları ile depolama kullanımı",
            HomeWidgetStyle::Card,
            1,
            1,
            1,
        ),
        entry(
            "lib_favorites_shuffle",
            "widget",
            "Favorilerden Karışık",
            "Tüm favorilerini karıştırıp tek dokunuşla çal",
            HomeWidgetStyle::Tinted,
            1,
            1,
            1,
        ),
        entry(
            "lib_lucky_playlist",
            "widget",
            "Şanslı Liste",
            "Kitaplığından rastgele bir çalma listesi aç",
            HomeWidgetStyle::Card,
            1,
            1,
            1,
        ),
        entry(
            "lib_most_played",
            "widget",
            "En Çok Dinlenenler",
            "En çok çaldığın şarkılar",
            HomeWidgetStyle::Card,
            5,
            3,
            20,
        ),
        entry(
            "lib_recent_playlists",
            "widget",
            "Son Açılan Listeler",
            "Son açtığın çalma listelerine hızlı dönüş",
            HomeWidgetStyle::Card,
            6,
            3,
            20,
        ),
    ]
}

fn find_library_catalog(kind: &str) -> Option<LibraryWidgetCatalogEntry> {
    let canonical = canonical_library_widget_kind(kind)?;
    library_widget_catalog()
        .into_iter()
        .find(|entry| entry.kind == canonical)
}

/// Builds the first-run Library layout from the existing pin flags.
pub fn default_library_layout(flow_pinned: bool, downloads_pinned: bool) -> Vec<LibraryWidgetItem> {
    let mut items: Vec<LibraryWidgetItem> = Vec::new();
    let mut used = std::collections::BTreeSet::new();
    for (kind, enabled) in [
        ("lib_flow", flow_pinned),
        ("lib_downloads", downloads_pinned),
        ("lib_device_music", true),
        ("lib_saved_albums", true),
        ("lib_playlists", true),
    ] {
        if let Some(entry) = find_library_catalog(kind) {
            let id = allocate_instance_id(&entry.kind, &used);
            used.insert(id.clone());
            let mut item = new_item_from_entry(&entry, id, items.len() as u32);
            item.enabled = enabled;
            items.push(item);
        }
    }
    items
}

impl SettingsService {
    /// Loads the Library layout. The pin flags only seed (and persist) the very first
    /// layout; afterwards the stored layout is authoritative.
    pub fn load_library_layout(
        &self,
        flow_pinned: bool,
        downloads_pinned: bool,
    ) -> DomainResult<Vec<LibraryWidgetItem>> {
        let _guard = self.write_lock.lock().map_err(crate::poisoned)?;
        self.load_library_layout_locked(flow_pinned, downloads_pinned)
    }

    fn load_library_layout_locked(
        &self,
        flow_pinned: bool,
        downloads_pinned: bool,
    ) -> DomainResult<Vec<LibraryWidgetItem>> {
        if let Some(raw) = self.store.get(LIBRARY_LAYOUT_KEY)? {
            if let Ok(parsed) = serde_json::from_str::<Vec<LibraryWidgetItem>>(&raw) {
                let mut layout = normalize_layout_items(parsed, find_library_catalog);
                if self.store.get(LIBRARY_SAVED_ALBUMS_INSERTED_KEY)?.is_none() {
                    if !layout.iter().any(|i| i.kind == "lib_saved_albums") {
                        if let Some(entry) = find_library_catalog("lib_saved_albums") {
                            let pos = layout
                                .iter()
                                .position(|i| i.kind == "lib_playlists")
                                .unwrap_or(layout.len());
                            insert_layout_widget(&mut layout, &entry, None, pos);
                        }
                        layout = self.save_library_layout_locked(layout)?;
                    }
                    self.store.set(LIBRARY_SAVED_ALBUMS_INSERTED_KEY, "1")?;
                }
                return Ok(layout);
            }
        }
        self.save_library_layout_locked(default_library_layout(flow_pinned, downloads_pinned))
    }

    fn stored_library_layout_locked(&self) -> DomainResult<Vec<LibraryWidgetItem>> {
        self.load_library_layout_locked(true, true)
    }

    /// Validates, normalizes and persists the Library layout.
    pub fn save_library_layout(
        &self,
        items: Vec<LibraryWidgetItem>,
    ) -> DomainResult<Vec<LibraryWidgetItem>> {
        let _guard = self.write_lock.lock().map_err(crate::poisoned)?;
        self.save_library_layout_locked(items)
    }

    fn save_library_layout_locked(
        &self,
        items: Vec<LibraryWidgetItem>,
    ) -> DomainResult<Vec<LibraryWidgetItem>> {
        let normalized = normalize_layout_items(items, find_library_catalog);
        let serialized = serde_json::to_string(&normalized)
            .map_err(|e| DomainError::Internal(format!("library layout serialize error: {e}")))?;
        self.store.set(LIBRARY_LAYOUT_KEY, &serialized)?;
        // Every persisted layout counts as "offered": a later removal must stay removed.
        self.store.set(LIBRARY_SAVED_ALBUMS_INSERTED_KEY, "1")?;
        Ok(normalized)
    }

    pub fn add_library_widget(
        &self,
        kind: &str,
        insert_at: Option<u32>,
    ) -> DomainResult<Vec<LibraryWidgetItem>> {
        let _guard = self.write_lock.lock().map_err(crate::poisoned)?;
        let entry = find_library_catalog(kind)
            .ok_or_else(|| DomainError::InvalidInput(format!("unknown widget kind: {kind}")))?;
        let mut layout = self.stored_library_layout_locked()?;
        let default_pos = layout
            .iter()
            .position(|i| i.kind == "lib_playlists")
            .unwrap_or(layout.len());
        insert_layout_widget(&mut layout, &entry, insert_at, default_pos);
        self.save_library_layout_locked(layout)
    }

    pub fn remove_library_widget(&self, instance_id: &str) -> DomainResult<Vec<LibraryWidgetItem>> {
        let _guard = self.write_lock.lock().map_err(crate::poisoned)?;
        let mut layout = self.stored_library_layout_locked()?;
        remove_layout_widget(&mut layout, instance_id)?;
        self.save_library_layout_locked(layout)
    }

    pub fn move_library_widget(
        &self,
        instance_id: &str,
        to_index: u32,
    ) -> DomainResult<Vec<LibraryWidgetItem>> {
        let _guard = self.write_lock.lock().map_err(crate::poisoned)?;
        let mut layout = self.stored_library_layout_locked()?;
        move_layout_widget(&mut layout, instance_id, to_index)?;
        self.save_library_layout_locked(layout)
    }

    pub fn reorder_library_widgets(
        &self,
        ordered_instance_ids: Vec<String>,
    ) -> DomainResult<Vec<LibraryWidgetItem>> {
        let _guard = self.write_lock.lock().map_err(crate::poisoned)?;
        let layout = self.stored_library_layout_locked()?;
        self.save_library_layout_locked(reorder_layout_widgets(layout, ordered_instance_ids))
    }

    pub fn customize_library_widget(
        &self,
        instance_id: &str,
        patch: LibraryWidgetPatch,
    ) -> DomainResult<Vec<LibraryWidgetItem>> {
        let _guard = self.write_lock.lock().map_err(crate::poisoned)?;
        let mut layout = self.stored_library_layout_locked()?;
        apply_layout_patch(&mut layout, instance_id, patch, find_library_catalog)?;
        self.save_library_layout_locked(layout)
    }

    pub fn reset_library_layout(
        &self,
        flow_pinned: bool,
        downloads_pinned: bool,
    ) -> DomainResult<Vec<LibraryWidgetItem>> {
        let _guard = self.write_lock.lock().map_err(crate::poisoned)?;
        self.save_library_layout_locked(default_library_layout(flow_pinned, downloads_pinned))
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

    fn kinds(items: &[LibraryWidgetItem]) -> Vec<&str> {
        items.iter().map(|i| i.kind.as_str()).collect()
    }

    #[test]
    fn default_layout_respects_pins() {
        let layout = default_library_layout(false, true);
        assert_eq!(
            kinds(&layout),
            [
                "lib_flow",
                "lib_downloads",
                "lib_device_music",
                "lib_saved_albums",
                "lib_playlists"
            ]
        );
        assert!(!layout[0].enabled);
        assert!(layout[1].enabled);
        assert_eq!(library_widget_catalog().len(), 10);
    }

    #[test]
    fn default_layout_contains_saved_albums_before_playlists() {
        let layout = default_library_layout(true, true);
        let albums = layout.iter().position(|i| i.kind == "lib_saved_albums");
        let playlists = layout.iter().position(|i| i.kind == "lib_playlists");
        assert!(albums.is_some());
        assert_eq!(albums.map(|i| i + 1), playlists);
    }

    #[test]
    fn saved_albums_inserted_once_into_existing_layout() {
        let (svc, store) = make_service();
        store
            .set(
                LIBRARY_LAYOUT_KEY,
                r#"[{"instance_id":"d","kind":"lib_device_music","order":0},
                    {"instance_id":"p","kind":"lib_playlists","order":1}]"#,
            )
            .unwrap();
        let layout = svc.load_library_layout(true, true).unwrap();
        assert_eq!(
            kinds(&layout),
            ["lib_device_music", "lib_saved_albums", "lib_playlists"]
        );
        assert_eq!(
            store
                .get(LIBRARY_SAVED_ALBUMS_INSERTED_KEY)
                .unwrap()
                .as_deref(),
            Some("1")
        );

        let album_id = layout[1].instance_id.clone();
        svc.remove_library_widget(&album_id).unwrap();
        let again = svc.load_library_layout(true, true).unwrap();
        assert_eq!(kinds(&again), ["lib_device_music", "lib_playlists"]);
    }

    #[test]
    fn saved_albums_marker_written_when_block_already_present() {
        let (svc, store) = make_service();
        store
            .set(
                LIBRARY_LAYOUT_KEY,
                r#"[{"instance_id":"a","kind":"lib_saved_albums","order":0}]"#,
            )
            .unwrap();
        let layout = svc.load_library_layout(true, true).unwrap();
        assert_eq!(kinds(&layout), ["lib_saved_albums"]);
        assert_eq!(
            store
                .get(LIBRARY_SAVED_ALBUMS_INSERTED_KEY)
                .unwrap()
                .as_deref(),
            Some("1")
        );
    }

    #[test]
    fn saved_albums_appended_when_no_playlists_block() {
        let (svc, store) = make_service();
        store
            .set(
                LIBRARY_LAYOUT_KEY,
                r#"[{"instance_id":"s","kind":"lib_summary","order":0}]"#,
            )
            .unwrap();
        let layout = svc.load_library_layout(true, true).unwrap();
        assert_eq!(kinds(&layout), ["lib_summary", "lib_saved_albums"]);
    }

    #[test]
    fn normalizes_unknown_and_duplicate_kinds() {
        let (svc, store) = make_service();
        store
            .set(
                LIBRARY_LAYOUT_KEY,
                r#"[{"instance_id":"x","kind":"bogus","order":0},
                    {"instance_id":"p1","kind":"lib_playlists","order":1},
                    {"instance_id":"p2","kind":"lib_playlists","order":2},
                    {"instance_id":"s","kind":"lib_summary","order":5}]"#,
            )
            .unwrap();
        let layout = svc.load_library_layout(true, true).unwrap();
        assert_eq!(
            kinds(&layout),
            ["lib_saved_albums", "lib_playlists", "lib_summary"]
        );
        let orders: Vec<u32> = layout.iter().map(|i| i.order).collect();
        assert_eq!(orders, [0, 1, 2]);
    }

    #[test]
    fn add_remove_customize_reset() {
        let (svc, _) = make_service();
        let added = svc.add_library_widget("lib_summary", Some(0)).unwrap();
        assert_eq!(added[0].kind, "lib_summary");
        let again = svc.add_library_widget("lib_summary", None).unwrap();
        assert_eq!(again.iter().filter(|i| i.kind == "lib_summary").count(), 1);

        let with_most = svc.add_library_widget("lib_most_played", None).unwrap();
        let most_id = with_most
            .iter()
            .find(|i| i.kind == "lib_most_played")
            .map(|i| i.instance_id.clone())
            .unwrap();
        let customized = svc
            .customize_library_widget(
                &most_id,
                LibraryWidgetPatch {
                    max_items: Some(99),
                    ..Default::default()
                },
            )
            .unwrap();
        let most = customized
            .iter()
            .find(|i| i.instance_id == most_id)
            .unwrap();
        assert_eq!(most.max_items, 20);

        let removed = svc.remove_library_widget(&most_id).unwrap();
        assert!(removed.iter().all(|i| i.kind != "lib_most_played"));

        let reset = svc.reset_library_layout(true, false).unwrap();
        assert_eq!(
            kinds(&reset),
            [
                "lib_flow",
                "lib_downloads",
                "lib_device_music",
                "lib_saved_albums",
                "lib_playlists"
            ]
        );
        assert!(!reset[1].enabled);
    }

    #[test]
    fn bulk_save_without_block_after_first_run_stays_removed() {
        let (svc, store) = make_service();
        let layout = svc.load_library_layout(true, true).unwrap();
        let without: Vec<LibraryWidgetItem> = layout
            .into_iter()
            .filter(|i| i.kind != "lib_saved_albums")
            .collect();
        svc.save_library_layout(without).unwrap();
        let reloaded = svc.load_library_layout(true, true).unwrap();
        assert!(reloaded.iter().all(|i| i.kind != "lib_saved_albums"));
        assert!(store
            .get(LIBRARY_SAVED_ALBUMS_INSERTED_KEY)
            .unwrap()
            .is_some());
    }

    #[test]
    fn reset_library_layout_then_remove_stays_removed() {
        let (svc, _) = make_service();
        let reset = svc.reset_library_layout(true, true).unwrap();
        let id = reset
            .iter()
            .find(|i| i.kind == "lib_saved_albums")
            .map(|i| i.instance_id.clone())
            .unwrap();
        svc.remove_library_widget(&id).unwrap();
        let again = svc.load_library_layout(true, true).unwrap();
        assert!(again.iter().all(|i| i.kind != "lib_saved_albums"));
    }
}
