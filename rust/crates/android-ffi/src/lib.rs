//! UniFFI exports and typed interfaces for Android integration.

use std::path::PathBuf;
use std::sync::{Arc, Mutex, RwLock};

use core_domain::{
    validate_playlist_name, Capability, DataOrigin, DomainError, DomainResult, PageRequest,
    Playlist, PlaylistId, ProviderId, Track, TrackId,
};
use core_downloads::{
    sanitize_file_name, user_supplied_download, DownloadManager, DownloadRepository, DownloadState,
    DownloadTask, ManagerConfig,
};
use core_library::{LibraryRepository, LibraryService};
use core_mods::{ModManager, ModPermission, ModState};
use core_providers::{AuthorizedDownload, MusicProvider};
use core_queue::{AdvanceReason, PreviousOutcome, Queue, RepeatMode};
use core_settings::{
    home_widget_catalog, library_widget_catalog, HomeWidgetCatalogEntry, HomeWidgetItem,
    HomeWidgetPatch, HomeWidgetSize, HomeWidgetStyle, KeyValueStore, Language, LibrarySortOrder,
    LibraryViewMode, LibraryViewPrefs, PlaylistAppearance, PlaylistCardForm, Settings,
    SettingsService,
};
use core_storage::{
    now_epoch_ms, AlbumStatSummary, ArtistStatSummary, DailyListeningPoint, Database,
    HourlyListeningBucket, ImportBackupReport, ListeningAnalyticsSummary, StoredHistoryEntry,
    StoredPinnedItem, StoredPlaylistRecord, StoredPlaylistTrackEntry, StoredRecentPlaylist,
    StoredResumePlaybackState, StoredTrackListeningStat, StoredTrackRecord,
};
use core_themes::{
    argb_to_oklch, blend_argb, hue_distance, oklch_to_argb, CustomThemeSpec, Oklch,
    ThemeManifest, ThemeRegistry,
};
use provider_deezer::{DeezerAppConfig, DeezerProvider};
use provider_dev::DevProvider;
use provider_local::{
    LocalMediaSource, LocalProvider, LocalSortOrder, LocalSyncStats, LocalTrackInput,
};

uniffi::setup_scaffolding!();

/// Settings-table key holding the Deezer user id the saved-album cache
/// belongs to.
const SAVED_ALBUMS_OWNER_KEY: &str = "deezer.saved_albums_owner";

mod ambient;
mod catalog;
mod download_quality;
mod flow;
mod jam_relay;
pub use jam_relay::{JamRelayChannel, JamRelayCipher};

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum FfiError {
    #[error("{reason}")]
    OperationFailed { reason: String },
    #[error("Deezer oturumu gerekli")]
    NotAuthenticated,
}

impl From<uniffi::UnexpectedUniFFICallbackError> for FfiError {
    fn from(err: uniffi::UnexpectedUniFFICallbackError) -> Self {
        Self::OperationFailed { reason: err.reason }
    }
}

impl From<DomainError> for FfiError {
    fn from(err: DomainError) -> Self {
        Self::OperationFailed {
            reason: err.to_string(),
        }
    }
}

pub type FfiResult<T> = Result<T, FfiError>;

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiTrack {
    pub id: String,
    pub provider: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub duration_ms: u64,
    pub artwork_url: Option<String>,
    pub playback_uri: Option<String>,
    pub is_preview: bool,
    pub origin: String,
}

impl From<Track> for FfiTrack {
    fn from(t: Track) -> Self {
        Self {
            id: t.id.to_string(),
            provider: t.id.provider().to_string(),
            title: t.title,
            artist: t.artist,
            album: t.album,
            duration_ms: t.duration_ms,
            artwork_url: t.artwork_url,
            playback_uri: t.playback_uri,
            is_preview: t.is_preview,
            origin: match t.origin {
                DataOrigin::Real => "real".into(),
                DataOrigin::PublicCatalog => "public_catalog".into(),
                DataOrigin::DevelopmentFixture => "development_fixture".into(),
            },
        }
    }
}

impl TryFrom<FfiTrack> for Track {
    type Error = FfiError;

    fn try_from(f: FfiTrack) -> Result<Self, Self::Error> {
        let id = TrackId::parse(&f.id).map_err(|e| FfiError::OperationFailed {
            reason: e.to_string(),
        })?;
        let origin = match f.origin.as_str() {
            "public_catalog" => DataOrigin::PublicCatalog,
            "development_fixture" => DataOrigin::DevelopmentFixture,
            _ => DataOrigin::Real,
        };
        Ok(Self {
            id,
            title: f.title,
            artist: f.artist,
            album: f.album,
            duration_ms: f.duration_ms,
            artwork_url: f.artwork_url,
            playback_uri: f.playback_uri,
            is_preview: f.is_preview,
            origin,
        })
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiPlaylist {
    pub id: String,
    pub name: String,
    pub description: Option<String>,
    pub is_local: bool,
    pub track_count: u32,
    pub artwork_url: Option<String>,
    pub origin: String,
}

impl From<Playlist> for FfiPlaylist {
    fn from(p: Playlist) -> Self {
        Self {
            id: p.id.to_string(),
            name: p.name,
            description: p.description,
            is_local: p.kind == core_domain::PlaylistKind::Local,
            track_count: p.track_count,
            artwork_url: p.artwork_url,
            origin: match p.origin {
                DataOrigin::Real => "real".into(),
                DataOrigin::PublicCatalog => "public_catalog".into(),
                DataOrigin::DevelopmentFixture => "development_fixture".into(),
            },
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiQueueEntry {
    pub entry_id: u64,
    pub track: FfiTrack,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiRepeatMode {
    Off,
    One,
    All,
}

impl From<RepeatMode> for FfiRepeatMode {
    fn from(m: RepeatMode) -> Self {
        match m {
            RepeatMode::Off => Self::Off,
            RepeatMode::One => Self::One,
            RepeatMode::All => Self::All,
        }
    }
}

impl From<FfiRepeatMode> for RepeatMode {
    fn from(m: FfiRepeatMode) -> Self {
        match m {
            FfiRepeatMode::Off => Self::Off,
            FfiRepeatMode::One => Self::One,
            FfiRepeatMode::All => Self::All,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiQueueSnapshot {
    pub entries: Vec<FfiQueueEntry>,
    pub current_index: Option<u32>,
    pub repeat_mode: FfiRepeatMode,
    pub is_shuffled: bool,
    /// Variety of the running Flow; `None` for any other queue.
    #[uniffi(default = None)]
    pub flow: Option<FfiFlowVariety>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiFlowVarietyKind {
    Mix,
    Mood,
    Genre,
}

#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiFlowVariety {
    pub id: String,
    pub kind: FfiFlowVarietyKind,
    pub title: String,
    pub icon_key: String,
}

/// A refill the platform should fetch now.
#[derive(Debug, Clone, PartialEq, Eq, uniffi::Record)]
pub struct FfiFlowRefill {
    pub session_id: u64,
    pub variety_id: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Record)]
pub struct FfiFlowRefillResult {
    pub appended: u32,
    /// The batch held nothing new; fetch one more for the same refill.
    pub fetch_again: bool,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiProviderInfo {
    pub id: String,
    pub display_name: String,
    pub origin: String,
    pub auth_state: String,
    pub can_search: bool,
    pub can_full_playback: bool,
    pub can_preview_playback: bool,
    pub can_download: bool,
    pub can_user_playlists: bool,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiDownloadTask {
    pub id: i64,
    pub track_id: String,
    pub url: String,
    pub file_name: String,
    pub state: String,
    pub bytes_done: u64,
    pub total_bytes: Option<u64>,
    pub progress_percent: Option<u8>,
    pub error: Option<String>,
}

impl From<DownloadTask> for FfiDownloadTask {
    fn from(t: DownloadTask) -> Self {
        let progress_percent = t.progress_percent();
        Self {
            id: t.id,
            track_id: t.track_id.to_string(),
            url: t.url,
            file_name: t.file_name,
            state: t.state.as_str().into(),
            bytes_done: t.bytes_done,
            total_bytes: t.total_bytes,
            progress_percent,
            error: t.error,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiTheme {
    pub id: String,
    pub name: String,
    pub author: String,
    pub is_dark: bool,
    pub background_color: String,
    pub surface_color: String,
    pub card_color: String,
    pub accent_color: String,
    pub text_color: String,
    pub text_secondary_color: String,
    pub border_color: String,
    pub small_radius: u32,
    pub medium_radius: u32,
    pub large_radius: u32,
    /// Render with the stored colors, skipping calm UI surface normalization.
    pub exact_colors: bool,
}

impl From<ThemeManifest> for FfiTheme {
    fn from(m: ThemeManifest) -> Self {
        let exact_colors = m.uses_exact_colors();
        Self {
            id: m.id,
            name: m.name,
            author: m.author,
            is_dark: m.dark,
            background_color: m.colors.background,
            surface_color: m.colors.surface,
            card_color: m.colors.card,
            accent_color: m.colors.accent,
            text_color: m.colors.text,
            text_secondary_color: m.colors.text_secondary,
            border_color: m.colors.border,
            small_radius: m.shapes.small_radius,
            medium_radius: m.shapes.medium_radius,
            large_radius: m.shapes.large_radius,
            exact_colors,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiModInfo {
    pub id: String,
    pub name: String,
    pub version: String,
    pub author: String,
    pub description: String,
    pub is_enabled: bool,
    pub is_builtin: bool,
    pub has_custom_track_menu: bool,
    pub last_error: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiDeezerUser {
    pub id: String,
    pub name: String,
    pub email: Option<String>,
    pub status_label: String,
    pub is_premium: bool,
    pub link: Option<String>,
    pub picture_medium: Option<String>,
    pub nb_playlists: u32,
    pub is_authenticated: bool,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAlbum {
    pub id: String,
    pub title: String,
    pub artist_name: String,
    pub cover_url: Option<String>,
    pub release_date: Option<String>,
    pub nb_tracks: u32,
    /// Release kind reported by Deezer: "album", "single", "ep", ...
    pub record_type: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiArtist {
    pub id: String,
    pub name: String,
    pub picture_url: Option<String>,
    pub nb_albums: u32,
    pub nb_fans: u32,
}

/// Platform transport for Deezer gw-light calls. The platform owns the
/// session cookies and the CSRF token; Rust only builds bodies and parses
/// results.
#[uniffi::export(callback_interface)]
pub trait DeezerGwTransport: Send + Sync {
    /// `body_json` gw gövdesi; dönüş: açılmış `results` JSON metni.
    fn call(&self, method: String, body_json: String) -> Result<String, FfiError>;
    /// Aktif oturumun Deezer kullanıcı kimliği; oturum yoksa `NotAuthenticated`.
    fn user_id(&self) -> Result<String, FfiError>;
    /// Posts a GraphQL body to `pipe.deezer.com` and returns the raw response text.
    fn graphql(&self, body_json: String) -> Result<String, FfiError>;
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiSearchTopKind {
    Artist,
    Album,
    Track,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiSearchTopResult {
    pub kind: FfiSearchTopKind,
    pub artist: Option<FfiArtist>,
    pub album: Option<FfiAlbum>,
    pub track: Option<FfiTrack>,
}

#[derive(Debug, Clone, Default, uniffi::Record)]
pub struct FfiSearchOverview {
    pub top_result: Option<FfiSearchTopResult>,
    pub tracks: Vec<FfiTrack>,
    pub artists: Vec<FfiArtist>,
    pub albums: Vec<FfiAlbum>,
    pub playlists: Vec<FfiPlaylist>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiArtistProfile {
    pub artist: FfiArtist,
    pub top_tracks: Vec<FfiTrack>,
    pub albums: Vec<FfiAlbum>,
    pub singles: Vec<FfiAlbum>,
    pub related: Vec<FfiArtist>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiSettings {
    pub theme_id: String,
    pub language: String,
    pub show_dev_fixtures: bool,
    pub downloads_wifi_only: bool,
    pub download_storage_limit_mib: u32,
    pub mods_enabled: bool,
    pub deezer_user_id: Option<String>,
    pub deezer_access_token: Option<String>,
    pub custom_accent_color: Option<String>,
    pub high_refresh_rate: bool,
    pub dynamic_color_enabled: bool,
    pub swipe_to_skip: bool,
    pub seekbar_style: String,
    pub nav_bar_style: String,
    pub screen_transition: String,
    pub album_frame: String,
    pub header_logo_style: String,
    pub home_feed_type: String,
    pub flow_hero_card_enabled: bool,
    pub flow_quick_access_pinned: bool,
    pub flow_library_pinned: bool,
    pub flow_picker_style: String,
    pub downloads_quick_access_pinned: bool,
    pub downloads_library_pinned: bool,
    pub resume_playback_enabled: bool,
    pub collect_listening_stats: bool,
    pub collect_listening_history: bool,
    pub save_resume_position: bool,
    pub enabled_home_widgets: Vec<String>,
    pub home_edit_hold_seconds: u8,
    pub local_filter_short_tracks: bool,
    pub ambient_speed: f32,
    pub ambient_intensity: f32,
}

impl From<Settings> for FfiSettings {
    fn from(s: Settings) -> Self {
        Self {
            theme_id: s.theme_id,
            language: s.language.as_key().into(),
            show_dev_fixtures: s.show_dev_fixtures,
            downloads_wifi_only: s.downloads_wifi_only,
            download_storage_limit_mib: s.download_storage_limit_mib,
            mods_enabled: s.mods_enabled,
            deezer_user_id: s.deezer_user_id,
            deezer_access_token: s.deezer_access_token,
            custom_accent_color: s.custom_accent_color,
            high_refresh_rate: s.high_refresh_rate,
            dynamic_color_enabled: s.dynamic_color_enabled,
            swipe_to_skip: s.swipe_to_skip,
            seekbar_style: s.seekbar_style,
            nav_bar_style: s.nav_bar_style,
            screen_transition: s.screen_transition,
            album_frame: s.album_frame,
            header_logo_style: s.header_logo_style,
            home_feed_type: s.home_feed_type,
            flow_hero_card_enabled: s.flow_hero_card_enabled,
            flow_quick_access_pinned: s.flow_quick_access_pinned,
            flow_library_pinned: s.flow_library_pinned,
            flow_picker_style: s.flow_picker_style,
            downloads_quick_access_pinned: s.downloads_quick_access_pinned,
            downloads_library_pinned: s.downloads_library_pinned,
            resume_playback_enabled: s.resume_playback_enabled,
            collect_listening_stats: s.collect_listening_stats,
            collect_listening_history: s.collect_listening_history,
            save_resume_position: s.save_resume_position,
            enabled_home_widgets: s.enabled_home_widgets,
            home_edit_hold_seconds: s.home_edit_hold_seconds,
            local_filter_short_tracks: s.local_filter_short_tracks,
            ambient_speed: f32::from(s.ambient_speed_pct) / 100.0,
            ambient_intensity: f32::from(s.ambient_intensity_pct) / 100.0,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiHomeWidgetSize {
    Compact,
    Normal,
    Expanded,
}

impl From<HomeWidgetSize> for FfiHomeWidgetSize {
    fn from(v: HomeWidgetSize) -> Self {
        match v {
            HomeWidgetSize::Compact => Self::Compact,
            HomeWidgetSize::Normal => Self::Normal,
            HomeWidgetSize::Expanded => Self::Expanded,
        }
    }
}

impl From<FfiHomeWidgetSize> for HomeWidgetSize {
    fn from(v: FfiHomeWidgetSize) -> Self {
        match v {
            FfiHomeWidgetSize::Compact => Self::Compact,
            FfiHomeWidgetSize::Normal => Self::Normal,
            FfiHomeWidgetSize::Expanded => Self::Expanded,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiHomeWidgetStyle {
    Card,
    Tinted,
    Minimal,
}

impl From<HomeWidgetStyle> for FfiHomeWidgetStyle {
    fn from(v: HomeWidgetStyle) -> Self {
        match v {
            HomeWidgetStyle::Card => Self::Card,
            HomeWidgetStyle::Tinted => Self::Tinted,
            HomeWidgetStyle::Minimal => Self::Minimal,
        }
    }
}

impl From<FfiHomeWidgetStyle> for HomeWidgetStyle {
    fn from(v: FfiHomeWidgetStyle) -> Self {
        match v {
            FfiHomeWidgetStyle::Card => Self::Card,
            FfiHomeWidgetStyle::Tinted => Self::Tinted,
            FfiHomeWidgetStyle::Minimal => Self::Minimal,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiHomeWidgetItem {
    pub instance_id: String,
    pub kind: String,
    pub enabled: bool,
    pub order: u32,
    pub size: FfiHomeWidgetSize,
    pub style: FfiHomeWidgetStyle,
    pub max_items: u8,
    pub show_subtitle: bool,
    pub custom_title: Option<String>,
    pub accent_hex: Option<String>,
}

impl From<HomeWidgetItem> for FfiHomeWidgetItem {
    fn from(i: HomeWidgetItem) -> Self {
        Self {
            instance_id: i.instance_id,
            kind: i.kind,
            enabled: i.enabled,
            order: i.order,
            size: i.size.into(),
            style: i.style.into(),
            max_items: i.max_items,
            show_subtitle: i.show_subtitle,
            custom_title: i.custom_title,
            accent_hex: i.accent_hex,
        }
    }
}

impl From<FfiHomeWidgetItem> for HomeWidgetItem {
    fn from(i: FfiHomeWidgetItem) -> Self {
        Self {
            instance_id: i.instance_id,
            kind: i.kind,
            enabled: i.enabled,
            order: i.order,
            size: i.size.into(),
            style: i.style.into(),
            max_items: i.max_items,
            show_subtitle: i.show_subtitle,
            custom_title: i.custom_title,
            accent_hex: i.accent_hex,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiHomeWidgetCatalogEntry {
    pub kind: String,
    pub category: String,
    pub title: String,
    pub description: String,
    pub default_size: FfiHomeWidgetSize,
    pub default_style: FfiHomeWidgetStyle,
    pub default_max_items: u8,
    pub min_items: u8,
    pub max_items_limit: u8,
    pub supports_item_count: bool,
    pub supports_accent: bool,
    pub allow_multiple: bool,
}

impl From<HomeWidgetCatalogEntry> for FfiHomeWidgetCatalogEntry {
    fn from(e: HomeWidgetCatalogEntry) -> Self {
        Self {
            kind: e.kind,
            category: e.category,
            title: e.title,
            description: e.description,
            default_size: e.default_size.into(),
            default_style: e.default_style.into(),
            default_max_items: e.default_max_items,
            min_items: e.min_items,
            max_items_limit: e.max_items_limit,
            supports_item_count: e.supports_item_count,
            supports_accent: e.supports_accent,
            allow_multiple: e.allow_multiple,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiHomeWidgetPatch {
    pub enabled: Option<bool>,
    pub size: Option<FfiHomeWidgetSize>,
    pub style: Option<FfiHomeWidgetStyle>,
    pub max_items: Option<u8>,
    pub show_subtitle: Option<bool>,
    pub clear_custom_title: bool,
    pub custom_title: Option<String>,
    pub clear_accent_hex: bool,
    pub accent_hex: Option<String>,
}

impl From<FfiHomeWidgetPatch> for HomeWidgetPatch {
    fn from(p: FfiHomeWidgetPatch) -> Self {
        Self {
            enabled: p.enabled,
            size: p.size.map(Into::into),
            style: p.style.map(Into::into),
            max_items: p.max_items,
            show_subtitle: p.show_subtitle,
            clear_custom_title: p.clear_custom_title,
            custom_title: p.custom_title,
            clear_accent_hex: p.clear_accent_hex,
            accent_hex: p.accent_hex,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiPlaylistCardForm {
    Default,
    Square,
    Rectangle,
    Banner,
}

impl From<PlaylistCardForm> for FfiPlaylistCardForm {
    fn from(v: PlaylistCardForm) -> Self {
        match v {
            PlaylistCardForm::Default => Self::Default,
            PlaylistCardForm::Square => Self::Square,
            PlaylistCardForm::Rectangle => Self::Rectangle,
            PlaylistCardForm::Banner => Self::Banner,
        }
    }
}

impl From<FfiPlaylistCardForm> for PlaylistCardForm {
    fn from(v: FfiPlaylistCardForm) -> Self {
        match v {
            FfiPlaylistCardForm::Default => Self::Default,
            FfiPlaylistCardForm::Square => Self::Square,
            FfiPlaylistCardForm::Rectangle => Self::Rectangle,
            FfiPlaylistCardForm::Banner => Self::Banner,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiPlaylistAppearance {
    pub playlist_id: String,
    pub form: FfiPlaylistCardForm,
    pub style: Option<String>,
    pub custom_cover_file: Option<String>,
}

impl From<PlaylistAppearance> for FfiPlaylistAppearance {
    fn from(a: PlaylistAppearance) -> Self {
        Self {
            playlist_id: a.playlist_id,
            form: a.form.into(),
            style: a.style,
            custom_cover_file: a.custom_cover_file,
        }
    }
}

impl From<FfiPlaylistAppearance> for PlaylistAppearance {
    fn from(a: FfiPlaylistAppearance) -> Self {
        Self {
            playlist_id: a.playlist_id,
            form: a.form.into(),
            style: a.style,
            custom_cover_file: a.custom_cover_file,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiLibraryViewMode {
    List,
    Grid,
    Compact,
}

impl From<LibraryViewMode> for FfiLibraryViewMode {
    fn from(v: LibraryViewMode) -> Self {
        match v {
            LibraryViewMode::List => Self::List,
            LibraryViewMode::Grid => Self::Grid,
            LibraryViewMode::Compact => Self::Compact,
        }
    }
}

impl From<FfiLibraryViewMode> for LibraryViewMode {
    fn from(v: FfiLibraryViewMode) -> Self {
        match v {
            FfiLibraryViewMode::List => Self::List,
            FfiLibraryViewMode::Grid => Self::Grid,
            FfiLibraryViewMode::Compact => Self::Compact,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiLibrarySortOrder {
    Default,
    AddedNewest,
    AddedOldest,
    NameAsc,
    NameDesc,
    MostTracks,
}

impl From<LibrarySortOrder> for FfiLibrarySortOrder {
    fn from(v: LibrarySortOrder) -> Self {
        match v {
            LibrarySortOrder::Default => Self::Default,
            LibrarySortOrder::AddedNewest => Self::AddedNewest,
            LibrarySortOrder::AddedOldest => Self::AddedOldest,
            LibrarySortOrder::NameAsc => Self::NameAsc,
            LibrarySortOrder::NameDesc => Self::NameDesc,
            LibrarySortOrder::MostTracks => Self::MostTracks,
        }
    }
}

impl From<FfiLibrarySortOrder> for LibrarySortOrder {
    fn from(v: FfiLibrarySortOrder) -> Self {
        match v {
            FfiLibrarySortOrder::Default => Self::Default,
            FfiLibrarySortOrder::AddedNewest => Self::AddedNewest,
            FfiLibrarySortOrder::AddedOldest => Self::AddedOldest,
            FfiLibrarySortOrder::NameAsc => Self::NameAsc,
            FfiLibrarySortOrder::NameDesc => Self::NameDesc,
            FfiLibrarySortOrder::MostTracks => Self::MostTracks,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiLibraryViewPrefs {
    pub mode: FfiLibraryViewMode,
    pub grid_columns: u8,
    pub sort: FfiLibrarySortOrder,
    pub show_quick_access: bool,
    pub show_pinned_section: bool,
    pub show_source_chips: bool,
    pub show_subtitles: bool,
}

impl From<LibraryViewPrefs> for FfiLibraryViewPrefs {
    fn from(p: LibraryViewPrefs) -> Self {
        Self {
            mode: p.mode.into(),
            grid_columns: p.grid_columns,
            sort: p.sort.into(),
            show_quick_access: p.show_quick_access,
            show_pinned_section: p.show_pinned_section,
            show_source_chips: p.show_source_chips,
            show_subtitles: p.show_subtitles,
        }
    }
}

impl From<FfiLibraryViewPrefs> for LibraryViewPrefs {
    fn from(p: FfiLibraryViewPrefs) -> Self {
        Self {
            mode: p.mode.into(),
            grid_columns: p.grid_columns,
            sort: p.sort.into(),
            show_quick_access: p.show_quick_access,
            show_pinned_section: p.show_pinned_section,
            show_source_chips: p.show_source_chips,
            show_subtitles: p.show_subtitles,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiRecentPlaylist {
    pub playlist_id: String,
    pub name: String,
    pub artwork_url: Option<String>,
    pub opened_at: i64,
}

impl From<StoredRecentPlaylist> for FfiRecentPlaylist {
    fn from(r: StoredRecentPlaylist) -> Self {
        Self {
            playlist_id: r.playlist_id,
            name: r.name,
            artwork_url: r.artwork_url,
            opened_at: r.opened_at,
        }
    }
}

fn to_ffi_layout(items: Vec<HomeWidgetItem>) -> Vec<FfiHomeWidgetItem> {
    items.into_iter().map(FfiHomeWidgetItem::from).collect()
}

fn to_ffi_appearances(items: Vec<PlaylistAppearance>) -> Vec<FfiPlaylistAppearance> {
    items.into_iter().map(FfiPlaylistAppearance::from).collect()
}

impl From<FfiTrack> for StoredTrackRecord {
    fn from(f: FfiTrack) -> Self {
        Self {
            id: f.id,
            provider: f.provider,
            title: f.title,
            artist: f.artist,
            album: f.album,
            duration_ms: f.duration_ms,
            artwork_url: f.artwork_url,
            playback_uri: f.playback_uri,
            is_preview: f.is_preview,
            origin: f.origin,
        }
    }
}

impl From<StoredTrackRecord> for FfiTrack {
    fn from(s: StoredTrackRecord) -> Self {
        Self {
            id: s.id,
            provider: s.provider,
            title: s.title,
            artist: s.artist,
            album: s.album,
            duration_ms: s.duration_ms,
            artwork_url: s.artwork_url,
            playback_uri: s.playback_uri,
            is_preview: s.is_preview,
            origin: s.origin,
        }
    }
}

impl From<FfiPlaylist> for StoredPlaylistRecord {
    fn from(f: FfiPlaylist) -> Self {
        Self {
            id: f.id,
            name: f.name,
            description: f.description,
            is_local: f.is_local,
            track_count: f.track_count,
            artwork_url: f.artwork_url,
            origin: f.origin,
        }
    }
}

impl From<StoredPlaylistRecord> for FfiPlaylist {
    fn from(s: StoredPlaylistRecord) -> Self {
        Self {
            id: s.id,
            name: s.name,
            description: s.description,
            is_local: s.is_local,
            track_count: s.track_count,
            artwork_url: s.artwork_url,
            origin: s.origin,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiCustomThemeSpec {
    pub id: String,
    pub name: String,
    pub background_hex: String,
    pub card_hex: String,
    pub accent_hex: String,
    pub text_hex: String,
}

impl From<CustomThemeSpec> for FfiCustomThemeSpec {
    fn from(s: CustomThemeSpec) -> Self {
        Self {
            id: s.id,
            name: s.name,
            background_hex: s.background_hex,
            card_hex: s.card_hex,
            accent_hex: s.accent_hex,
            text_hex: s.text_hex,
        }
    }
}

impl From<FfiCustomThemeSpec> for CustomThemeSpec {
    fn from(f: FfiCustomThemeSpec) -> Self {
        Self {
            id: f.id,
            name: f.name,
            background_hex: f.background_hex,
            card_hex: f.card_hex,
            accent_hex: f.accent_hex,
            text_hex: f.text_hex,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiTrackListeningStat {
    pub track: FfiTrack,
    pub play_count: u32,
    pub total_listened_ms: u64,
    pub last_played_at_ms: u64,
}

impl From<StoredTrackListeningStat> for FfiTrackListeningStat {
    fn from(r: StoredTrackListeningStat) -> Self {
        Self {
            track: FfiTrack::from(r.track),
            play_count: r.play_count,
            total_listened_ms: r.total_listened_ms,
            last_played_at_ms: r.last_played_at_ms,
        }
    }
}

impl From<FfiTrackListeningStat> for StoredTrackListeningStat {
    fn from(f: FfiTrackListeningStat) -> Self {
        Self {
            track: StoredTrackRecord::from(f.track),
            play_count: f.play_count,
            total_listened_ms: f.total_listened_ms,
            last_played_at_ms: f.last_played_at_ms,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiResumePlaybackState {
    pub track: FfiTrack,
    pub position_ms: u64,
    pub duration_ms: u64,
    pub updated_at_ms: u64,
    pub queue_tracks: Vec<FfiTrack>,
    pub queue_index: u32,
}

impl From<StoredResumePlaybackState> for FfiResumePlaybackState {
    fn from(r: StoredResumePlaybackState) -> Self {
        Self {
            track: FfiTrack::from(r.track),
            position_ms: r.position_ms,
            duration_ms: r.duration_ms,
            updated_at_ms: r.updated_at_ms,
            queue_tracks: r.queue_tracks.into_iter().map(FfiTrack::from).collect(),
            queue_index: r.queue_index,
        }
    }
}

impl From<FfiResumePlaybackState> for StoredResumePlaybackState {
    fn from(f: FfiResumePlaybackState) -> Self {
        Self {
            track: StoredTrackRecord::from(f.track),
            position_ms: f.position_ms,
            duration_ms: f.duration_ms,
            updated_at_ms: f.updated_at_ms,
            queue_tracks: f
                .queue_tracks
                .into_iter()
                .map(StoredTrackRecord::from)
                .collect(),
            queue_index: f.queue_index,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiPinnedItem {
    pub pin_id: String,
    pub pin_type: String,
    pub track: Option<FfiTrack>,
    pub playlist: Option<FfiPlaylist>,
}

impl From<StoredPinnedItem> for FfiPinnedItem {
    fn from(p: StoredPinnedItem) -> Self {
        Self {
            pin_id: p.pin_id,
            pin_type: p.pin_type,
            track: p.track.map(FfiTrack::from),
            playlist: p.playlist.map(FfiPlaylist::from),
        }
    }
}

impl From<FfiPinnedItem> for StoredPinnedItem {
    fn from(f: FfiPinnedItem) -> Self {
        Self {
            pin_id: f.pin_id,
            pin_type: f.pin_type,
            track: f.track.map(StoredTrackRecord::from),
            playlist: f.playlist.map(StoredPlaylistRecord::from),
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiPlaylistTrackEntry {
    pub track: FfiTrack,
    pub added_at: Option<i64>,
    pub original_index: u32,
}

impl From<StoredPlaylistTrackEntry> for FfiPlaylistTrackEntry {
    fn from(e: StoredPlaylistTrackEntry) -> Self {
        Self {
            track: FfiTrack::from(e.track),
            added_at: e.added_at,
            original_index: e.original_index,
        }
    }
}

impl From<FfiPlaylistTrackEntry> for StoredPlaylistTrackEntry {
    fn from(f: FfiPlaylistTrackEntry) -> Self {
        Self {
            track: StoredTrackRecord::from(f.track),
            added_at: f.added_at,
            original_index: f.original_index,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiPlaylistTrackSort {
    Default,
    NewestFirst,
    OldestFirst,
    TitleAz,
    ArtistAz,
    AlbumAz,
    DurationAsc,
    DurationDesc,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiLibraryPlaylistEntry {
    pub playlist: FfiPlaylist,
    pub is_pinned: bool,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiPlaylistPickerItem {
    pub playlist: FfiPlaylist,
    pub is_member: bool,
    pub is_compatible: bool,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAppUpdateRelease {
    pub version: String,
    pub tag_name: String,
    pub title: String,
    pub notes: String,
    pub apk_url: String,
    pub apk_size_bytes: u64,
    pub html_url: String,
}

impl From<core_updater::AppUpdateRelease> for FfiAppUpdateRelease {
    fn from(r: core_updater::AppUpdateRelease) -> Self {
        Self {
            version: r.version,
            tag_name: r.tag_name,
            title: r.title,
            notes: r.notes,
            apk_url: r.apk_url,
            apk_size_bytes: r.apk_size_bytes,
            html_url: r.html_url,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiLyricLine {
    pub time_ms: u64,
    pub text: String,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiLyricsStatus {
    Synced,
    Plain,
    Instrumental,
    NotFound,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiLyricsResult {
    pub status: FfiLyricsStatus,
    pub lines: Vec<FfiLyricLine>,
    pub plain_text: Option<String>,
}

impl From<core_lyrics::LyricsResult> for FfiLyricsResult {
    fn from(r: core_lyrics::LyricsResult) -> Self {
        match r {
            core_lyrics::LyricsResult::Synced { lines } => Self {
                status: FfiLyricsStatus::Synced,
                lines: lines
                    .into_iter()
                    .map(|l| FfiLyricLine {
                        time_ms: l.time_ms,
                        text: l.text,
                    })
                    .collect(),
                plain_text: None,
            },
            core_lyrics::LyricsResult::Plain { text } => Self {
                status: FfiLyricsStatus::Plain,
                lines: Vec::new(),
                plain_text: Some(text),
            },
            core_lyrics::LyricsResult::Instrumental => Self {
                status: FfiLyricsStatus::Instrumental,
                lines: Vec::new(),
                plain_text: None,
            },
            core_lyrics::LyricsResult::NotFound => Self {
                status: FfiLyricsStatus::NotFound,
                lines: Vec::new(),
                plain_text: None,
            },
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiLibraryPlaylistSort {
    Default,
    TitleAz,
    TitleZa,
    TrackCountDesc,
    TrackCountAsc,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiQuickArtistItem {
    pub artist: String,
    pub play_count: u32,
    pub sample_track: FfiTrack,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiLocalTrackInput {
    pub uri: String,
    pub title: Option<String>,
    pub artist: Option<String>,
    pub album: Option<String>,
    pub duration_ms: u64,
    pub artwork_uri: Option<String>,
    pub file_name: Option<String>,
    /// MediaStore `RELATIVE_PATH` (API 29+) or absolute `DATA` path (API 26-28).
    pub relative_path: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiLocalSyncStats {
    pub added: u32,
    pub updated: u32,
    pub removed: u32,
    pub skipped_short: u32,
    pub skipped_downloads: u32,
    pub total: u32,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiLocalMediaSource {
    Device,
    AppDownload,
}

impl From<LocalMediaSource> for FfiLocalMediaSource {
    fn from(s: LocalMediaSource) -> Self {
        match s {
            LocalMediaSource::Device => Self::Device,
            LocalMediaSource::AppDownload => Self::AppDownload,
        }
    }
}

/// Tells a file downloaded by this app apart from device music. Shared by the
/// device-music scan and the downloads list so both use one rule.
#[uniffi::export]
pub fn classify_local_media(
    relative_path: Option<String>,
    file_name: Option<String>,
) -> FfiLocalMediaSource {
    provider_local::classify_local_media(relative_path.as_deref(), file_name.as_deref()).into()
}

impl From<LocalSyncStats> for FfiLocalSyncStats {
    fn from(s: LocalSyncStats) -> Self {
        Self {
            added: s.added,
            updated: s.updated,
            removed: s.removed,
            skipped_short: s.skipped_short,
            skipped_downloads: s.skipped_downloads,
            total: s.total,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiLocalSortOrder {
    ArtistAlbumTitle,
    Title,
    DurationDesc,
}

impl From<FfiLocalSortOrder> for LocalSortOrder {
    fn from(v: FfiLocalSortOrder) -> Self {
        match v {
            FfiLocalSortOrder::ArtistAlbumTitle => Self::ArtistAlbumTitle,
            FfiLocalSortOrder::Title => Self::Title,
            FfiLocalSortOrder::DurationDesc => Self::DurationDesc,
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiAdvanceReason {
    TrackEnded,
    UserSkip,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiPreviousResult {
    pub should_restart_current: bool,
    pub moved_entry: Option<FfiQueueEntry>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiCapabilityStatus {
    pub is_available: bool,
    pub requires_auth: bool,
    pub unavailable_reason: Option<String>,
}

// Global Core instance
#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiDailyListeningPoint {
    pub day_key: String,
    pub day_epoch: i64,
    pub play_count: u32,
    pub completed_count: u32,
    pub skip_count: u32,
    pub listened_ms: u64,
}

impl From<DailyListeningPoint> for FfiDailyListeningPoint {
    fn from(v: DailyListeningPoint) -> Self {
        Self {
            day_key: v.day_key,
            day_epoch: v.day_epoch,
            play_count: v.play_count,
            completed_count: v.completed_count,
            skip_count: v.skip_count,
            listened_ms: v.listened_ms,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiHourlyListeningBucket {
    pub hour: u32,
    pub play_count: u32,
    pub listened_ms: u64,
}

impl From<HourlyListeningBucket> for FfiHourlyListeningBucket {
    fn from(v: HourlyListeningBucket) -> Self {
        Self {
            hour: v.hour,
            play_count: v.play_count,
            listened_ms: v.listened_ms,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiArtistStatSummary {
    pub artist: String,
    pub play_count: u32,
    pub total_listened_ms: u64,
    pub unique_tracks: u32,
    pub artwork_url: Option<String>,
}

impl From<ArtistStatSummary> for FfiArtistStatSummary {
    fn from(v: ArtistStatSummary) -> Self {
        Self {
            artist: v.artist,
            play_count: v.play_count,
            total_listened_ms: v.total_listened_ms,
            unique_tracks: v.unique_tracks,
            artwork_url: v.artwork_url,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAlbumStatSummary {
    pub album: String,
    pub artist: String,
    pub play_count: u32,
    pub total_listened_ms: u64,
    pub unique_tracks: u32,
    pub artwork_url: Option<String>,
}

impl From<AlbumStatSummary> for FfiAlbumStatSummary {
    fn from(v: AlbumStatSummary) -> Self {
        Self {
            album: v.album,
            artist: v.artist,
            play_count: v.play_count,
            total_listened_ms: v.total_listened_ms,
            unique_tracks: v.unique_tracks,
            artwork_url: v.artwork_url,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiListeningAnalytics {
    pub period_id: String,
    pub total_listened_ms: u64,
    pub total_plays: u32,
    pub unique_tracks: u32,
    pub unique_artists: u32,
    pub unique_albums: u32,
    pub current_streak_days: u32,
    pub longest_streak_days: u32,
    pub daily_average_ms: u64,
    pub peak_day_key: Option<String>,
    pub peak_day_ms: u64,
    pub completed_plays: u32,
    pub skipped_plays: u32,
    pub completion_rate_pct: u32,
    pub listening_persona: String,
    pub peak_hour: u32,
    pub top_track_title: Option<String>,
    pub top_track_artist: Option<String>,
    pub top_track_plays: u32,
    pub top_artist_name: Option<String>,
    pub top_artist_plays: u32,
    pub top_album_name: Option<String>,
    pub top_album_plays: u32,
    pub daily_points: Vec<FfiDailyListeningPoint>,
    pub hourly_buckets: Vec<FfiHourlyListeningBucket>,
    pub top_tracks: Vec<FfiTrackListeningStat>,
    pub top_artists: Vec<FfiArtistStatSummary>,
    pub top_albums: Vec<FfiAlbumStatSummary>,
    pub forgotten_favorites: Vec<FfiTrackListeningStat>,
}

impl From<ListeningAnalyticsSummary> for FfiListeningAnalytics {
    fn from(v: ListeningAnalyticsSummary) -> Self {
        Self {
            period_id: v.period_id,
            total_listened_ms: v.total_listened_ms,
            total_plays: v.total_plays,
            unique_tracks: v.unique_tracks,
            unique_artists: v.unique_artists,
            unique_albums: v.unique_albums,
            current_streak_days: v.current_streak_days,
            longest_streak_days: v.longest_streak_days,
            daily_average_ms: v.daily_average_ms,
            peak_day_key: v.peak_day_key,
            peak_day_ms: v.peak_day_ms,
            completed_plays: v.completed_plays,
            skipped_plays: v.skipped_plays,
            completion_rate_pct: v.completion_rate_pct,
            listening_persona: v.listening_persona,
            peak_hour: v.peak_hour,
            top_track_title: v.top_track_title,
            top_track_artist: v.top_track_artist,
            top_track_plays: v.top_track_plays,
            top_artist_name: v.top_artist_name,
            top_artist_plays: v.top_artist_plays,
            top_album_name: v.top_album_name,
            top_album_plays: v.top_album_plays,
            daily_points: v.daily_points.into_iter().map(Into::into).collect(),
            hourly_buckets: v.hourly_buckets.into_iter().map(Into::into).collect(),
            top_tracks: v.top_tracks.into_iter().map(Into::into).collect(),
            top_artists: v.top_artists.into_iter().map(Into::into).collect(),
            top_albums: v.top_albums.into_iter().map(Into::into).collect(),
            forgotten_favorites: v.forgotten_favorites.into_iter().map(Into::into).collect(),
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiImportBackupReport {
    pub imported_tracks: u32,
    pub imported_history: u32,
    pub imported_days: u32,
    pub imported_themes: u32,
}

impl From<ImportBackupReport> for FfiImportBackupReport {
    fn from(v: ImportBackupReport) -> Self {
        Self {
            imported_tracks: v.imported_tracks,
            imported_history: v.imported_history,
            imported_days: v.imported_days,
            imported_themes: v.imported_themes,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiPrivateSessionStatus {
    pub active: bool,
    pub until_epoch_ms: u64, // 0 = indefinite while active
}

#[derive(uniffi::Object)]
pub struct PlasmaWaveCore {
    queue: Mutex<Queue>,
    /// Always locked after `queue`.
    flow: Mutex<flow::FlowState>,
    /// Serializes refresh and sign-out clear of the Flow variety list, so a
    /// clear never loses to a refresh that was already running.
    flow_list_lock: Mutex<()>,
    database: Arc<Database>,
    library_service: LibraryService,
    settings_service: SettingsService,
    theme_registry: ThemeRegistry,
    mod_manager: ModManager,
    local_provider: LocalProvider,
    deezer_provider: DeezerProvider,
    dev_provider: DevProvider,
    download_manager: Arc<DownloadManager>,
    lyrics_client: core_lyrics::LyricsClient,
    artwork_client: provider_deezer::artwork::ArtworkClient,
    updater_client: core_updater::UpdaterClient,
    active_theme_id: RwLock<String>,
    tokio_runtime: tokio::runtime::Runtime,
    private_session_until_ms: Mutex<Option<u64>>,
    local_tz_offset_ms: Mutex<i64>,
    local_tracks_loaded: std::sync::Once,
    /// Serializes every saved-album cache mutation (save, sync, clear) so a
    /// logout clear always runs after, never interleaved with, an in-flight
    /// gw operation.
    saved_albums_lock: Mutex<()>,
}

impl PlasmaWaveCore {
    fn show_dev_fixtures(&self) -> bool {
        self.settings_service
            .load()
            .map(|s| s.show_dev_fixtures)
            .unwrap_or(false)
    }

    /// Track search across local files, dev fixtures (when enabled) and the
    /// Deezer public catalog. Only the local branch can fail the call.
    async fn search_tracks_merged(&self, q: &str, include_dev: bool) -> DomainResult<Vec<Track>> {
        // 1. Local tracks
        let mut results = self
            .local_provider
            .search_tracks(q, PageRequest::first(25))
            .await?
            .items;

        // 2. Dev fixtures (if enabled in settings)
        if include_dev {
            if let Ok(dev_matches) = self
                .dev_provider
                .search_tracks(q, PageRequest::first(25))
                .await
            {
                results.extend(dev_matches.items);
            }
        }

        // 3. Deezer public search
        if !q.is_empty() {
            if let Ok(dz_matches) = self
                .deezer_provider
                .search_tracks(q, PageRequest::first(25))
                .await
            {
                results.extend(dz_matches.items);
            }
        }

        Ok(results)
    }

    /// Replaces the saved-album cache with a freshly fetched remote list,
    /// keeping the server order.
    fn replace_saved_album_cache(
        &self,
        albums: &[provider_deezer::gw_albums::GwAlbum],
    ) -> FfiResult<()> {
        let rows = catalog::stored_from_synced(albums, now_epoch_ms());
        Ok(self.database.replace_saved_albums(&rows)?)
    }

    /// Deezer user id of the transport's active session, or `NotAuthenticated`.
    fn transport_user_id(transport: &dyn DeezerGwTransport) -> FfiResult<String> {
        let id = transport.user_id()?;
        let id = id.trim();
        if id.is_empty() {
            return Err(FfiError::NotAuthenticated);
        }
        Ok(id.to_owned())
    }

    fn lock_saved_albums(&self) -> FfiResult<std::sync::MutexGuard<'_, ()>> {
        self.saved_albums_lock
            .lock()
            .map_err(|_| FfiError::OperationFailed {
                reason: "saved album lock poisoned".into(),
            })
    }

    /// Ensures the saved-album cache belongs to `user_id`; a cache written
    /// for another account is dropped before anything new is written.
    /// Caller must hold `saved_albums_lock`.
    fn claim_saved_album_cache(&self, user_id: &str) -> FfiResult<()> {
        let owner = KeyValueStore::get(self.database.as_ref(), SAVED_ALBUMS_OWNER_KEY)?;
        if owner.as_deref() != Some(user_id) {
            self.database.clear_saved_albums()?;
            KeyValueStore::set(self.database.as_ref(), SAVED_ALBUMS_OWNER_KEY, user_id)?;
        }
        Ok(())
    }

    fn ensure_local_tracks_loaded(&self) {
        self.local_tracks_loaded.call_once(|| {
            if let Ok(tracks) = self.database.tracks_by_provider(&ProviderId::local()) {
                self.local_provider.load(tracks);
            }
        });
    }
}

#[uniffi::export]
impl PlasmaWaveCore {
    #[uniffi::constructor]
    pub fn new(storage_dir: String) -> FfiResult<Arc<Self>> {
        let path = PathBuf::from(&storage_dir);
        let _ = std::fs::create_dir_all(&path);
        let db_path = path.join("kawaiideezer.db");
        let dl_dir = path.join("downloads");

        let database = Arc::new(Database::open(&db_path)?);
        let library_service = LibraryService::new(database.clone());
        let settings_service = SettingsService::new(database.clone());
        let theme_registry = ThemeRegistry::new();
        if let Ok(custom_themes) = database.list_user_custom_themes() {
            for spec in custom_themes {
                if let Ok(manifest) = spec.to_manifest() {
                    let _ = theme_registry.register(manifest);
                }
            }
        }
        let mod_manager = ModManager::new();
        let local_provider = LocalProvider::new();
        let deezer_provider = DeezerProvider::new(DeezerAppConfig::default())?;
        let dev_provider = DevProvider::new();

        let dl_cfg = ManagerConfig::new(dl_dir);
        let download_manager = Arc::new(DownloadManager::new(database.clone(), dl_cfg)?);

        let initial_settings = settings_service.load()?;
        let active_theme_id = RwLock::new(initial_settings.theme_id);

        let tokio_runtime = tokio::runtime::Builder::new_multi_thread()
            .worker_threads(2)
            .enable_all()
            .build()
            .map_err(|e| FfiError::OperationFailed {
                reason: format!("tokio init error: {e}"),
            })?;

        Ok(Arc::new(Self {
            queue: Mutex::new(Queue::default()),
            flow: Mutex::new(flow::FlowState::default()),
            flow_list_lock: Mutex::new(()),
            database,
            library_service,
            settings_service,
            theme_registry,
            mod_manager,
            local_provider,
            deezer_provider,
            dev_provider,
            download_manager,
            lyrics_client: core_lyrics::LyricsClient::new(),
            artwork_client: provider_deezer::artwork::ArtworkClient::new(),
            updater_client: core_updater::UpdaterClient::new(),
            active_theme_id,
            tokio_runtime,
            private_session_until_ms: Mutex::new(None),
            local_tz_offset_ms: Mutex::new(3 * 3_600_000),
            local_tracks_loaded: std::sync::Once::new(),
            saved_albums_lock: Mutex::new(()),
        }))
    }

    pub fn get_version(&self) -> String {
        "Kawaii Deezer (Rust Core)".into()
    }

    // ------------------------------------------------------------------------
    // Lyrics (LRCLIB + SQLite Cache)
    // ------------------------------------------------------------------------
    pub fn fetch_lyrics(
        &self,
        title: String,
        artist: String,
        album: Option<String>,
        duration_ms: u64,
        force_refresh: bool,
    ) -> FfiResult<FfiLyricsResult> {
        let cache_key = core_lyrics::LyricsClient::cache_key(&title, &artist);
        if !force_refresh {
            if let Ok(Some(cached_json)) = self.database.get_cached_lyrics(&cache_key) {
                if let Ok(parsed) = serde_json::from_str::<core_lyrics::LyricsResult>(&cached_json)
                {
                    return Ok(FfiLyricsResult::from(parsed));
                }
            }
        }

        let result = self
            .tokio_runtime
            .block_on(self.lyrics_client.fetch_lyrics(
                &title,
                &artist,
                album.as_deref(),
                duration_ms,
            ))
            .map_err(|e| FfiError::OperationFailed {
                reason: e.to_string(),
            })?;

        if let Ok(json) = serde_json::to_string(&result) {
            let _ = self
                .database
                .set_cached_lyrics(&cache_key, &json, now_epoch_ms());
        }

        Ok(FfiLyricsResult::from(result))
    }

    pub fn parse_lrc(&self, raw: String) -> Vec<FfiLyricLine> {
        core_lyrics::parse_lrc(&raw)
            .into_iter()
            .map(|l| FfiLyricLine {
                time_ms: l.time_ms,
                text: l.text,
            })
            .collect()
    }

    // ------------------------------------------------------------------------
    // Artwork Resolution (Deezer + iTunes + Bounded SQLite Cache)
    // ------------------------------------------------------------------------
    pub fn resolve_artwork(
        &self,
        title: String,
        artist: Option<String>,
    ) -> FfiResult<Option<String>> {
        let Some(key) = provider_deezer::artwork::cache_key(&title, artist.as_deref()) else {
            return Ok(None);
        };
        if let Ok(Some(cached)) = self.database.get_cached_artwork(&key) {
            return Ok(Some(cached));
        }

        let resolved = self
            .tokio_runtime
            .block_on(self.artwork_client.resolve(&title, artist.as_deref()));

        if let Some(ref url) = resolved {
            let _ = self
                .database
                .set_cached_artwork(&key, url, now_epoch_ms());
        }
        Ok(resolved)
    }

    pub fn list_cached_artwork(
        &self,
        limit: u32,
    ) -> FfiResult<std::collections::HashMap<String, String>> {
        let pairs = self.database.list_cached_artwork(limit)?;
        Ok(pairs.into_iter().collect())
    }

    // ------------------------------------------------------------------------
    // App Updater (GitHub Releases + Semver + Trusted URL Validation)
    // ------------------------------------------------------------------------
    pub fn check_app_update(
        &self,
        current_version: String,
    ) -> FfiResult<Option<FfiAppUpdateRelease>> {
        let release = self
            .tokio_runtime
            .block_on(self.updater_client.fetch_latest_release(&current_version))
            .map_err(|e| FfiError::OperationFailed {
                reason: e.to_string(),
            })?;
        Ok(release.map(FfiAppUpdateRelease::from))
    }

    pub fn is_trusted_update_url(&self, url: String) -> bool {
        core_updater::is_trusted_download_url(&url)
    }

    // ------------------------------------------------------------------------
    // Provider & Capabilities
    // ------------------------------------------------------------------------
    pub fn get_providers(&self) -> Vec<FfiProviderInfo> {
        vec![
            self.provider_info(&self.local_provider),
            self.provider_info(&self.deezer_provider),
            self.provider_info(&self.dev_provider),
        ]
    }

    pub fn get_track_download_capability(&self, track_id_str: String) -> FfiCapabilityStatus {
        if let Ok(tid) = TrackId::parse(&track_id_str) {
            if let Ok(Some(path)) = self.download_manager.offline_path(&tid) {
                let name = path.file_name().and_then(|n| n.to_str()).unwrap_or("saved");
                return FfiCapabilityStatus {
                    is_available: false,
                    requires_auth: false,
                    unavailable_reason: Some(format!("Downloaded: {name}")),
                };
            }
            if tid.provider().as_str() == ProviderId::LOCAL {
                return FfiCapabilityStatus {
                    is_available: false,
                    requires_auth: false,
                    unavailable_reason: Some("Already on this device".into()),
                };
            }
            FfiCapabilityStatus {
                is_available: true,
                requires_auth: false,
                unavailable_reason: None,
            }
        } else {
            FfiCapabilityStatus {
                is_available: false,
                requires_auth: false,
                unavailable_reason: Some("Invalid track ID".into()),
            }
        }
    }

    // ------------------------------------------------------------------------
    // Search & Catalog
    // ------------------------------------------------------------------------
    pub fn search_all(&self, query: String) -> FfiResult<Vec<FfiTrack>> {
        self.ensure_local_tracks_loaded();
        let include_dev = self.show_dev_fixtures();
        let tracks = self
            .tokio_runtime
            .block_on(self.search_tracks_merged(query.trim(), include_dev))?;
        Ok(tracks.into_iter().map(FfiTrack::from).collect())
    }

    pub fn get_deezer_chart(&self) -> FfiResult<Vec<FfiTrack>> {
        let page = self
            .tokio_runtime
            .block_on(async { self.deezer_provider.chart(PageRequest::first(30)).await })?;
        Ok(page.items.into_iter().map(FfiTrack::from).collect())
    }

    pub fn ingest_local_tracks(&self, inputs: Vec<FfiLocalTrackInput>) -> FfiResult<u32> {
        self.ensure_local_tracks_loaded();
        let core_inputs: Vec<LocalTrackInput> = inputs
            .into_iter()
            .map(|i| LocalTrackInput {
                uri: i.uri,
                title: i.title,
                artist: i.artist,
                album: i.album,
                duration_ms: i.duration_ms,
                artwork_uri: i.artwork_uri,
                file_name: i.file_name,
                relative_path: i.relative_path,
            })
            .collect();

        let (added, _) = self.local_provider.upsert(core_inputs);
        if !added.is_empty() {
            self.database.upsert_tracks(&added)?;
        }
        Ok(added.len() as u32)
    }

    pub fn get_local_tracks(&self) -> Vec<FfiTrack> {
        self.ensure_local_tracks_loaded();
        self.local_provider
            .all()
            .into_iter()
            .filter(|t| t.id.key().starts_with("content://"))
            .map(FfiTrack::from)
            .collect()
    }

    pub fn sync_local_tracks(
        &self,
        inputs: Vec<FfiLocalTrackInput>,
        min_duration_ms: u64,
    ) -> FfiResult<FfiLocalSyncStats> {
        self.ensure_local_tracks_loaded();
        let core_inputs: Vec<LocalTrackInput> = inputs
            .into_iter()
            .map(|i| LocalTrackInput {
                uri: i.uri,
                title: i.title,
                artist: i.artist,
                album: i.album,
                duration_ms: i.duration_ms,
                artwork_uri: i.artwork_uri,
                file_name: i.file_name,
                relative_path: i.relative_path,
            })
            .collect();

        let (changed, removed_ids, dropped_downloads, mut stats) =
            self.local_provider.sync(core_inputs, min_duration_ms);
        if !changed.is_empty() {
            self.database.upsert_tracks(&changed)?;
        }
        if !removed_ids.is_empty() {
            self.database.delete_tracks_batch(&removed_ids)?;
        }
        // Downloads indexed as device music by older builds: deleting a row that
        // a favorite or playlist points at would cascade into user data, so those
        // stay listed; unreferenced ones are deleted.
        let mut unreferenced = Vec::with_capacity(dropped_downloads.len());
        let mut kept = Vec::new();
        for id in dropped_downloads {
            if self.database.is_track_referenced(&id)? {
                if let Some(track) = self.database.track(&id)? {
                    kept.push(track);
                }
            } else {
                unreferenced.push(id);
            }
        }
        if !unreferenced.is_empty() {
            self.database.delete_tracks_batch(&unreferenced)?;
        }
        if !kept.is_empty() {
            self.local_provider.load(kept);
            stats.total = self.local_provider.len() as u32;
        }
        Ok(FfiLocalSyncStats::from(stats))
    }

    pub fn get_local_tracks_filtered(
        &self,
        sort: FfiLocalSortOrder,
        query: Option<String>,
    ) -> Vec<FfiTrack> {
        self.ensure_local_tracks_loaded();
        self.local_provider
            .query(sort.into(), query.as_deref())
            .into_iter()
            .filter(|t| t.id.key().starts_with("content://"))
            .map(FfiTrack::from)
            .collect()
    }

    // ------------------------------------------------------------------------
    // Queue Management
    // ------------------------------------------------------------------------
    pub fn queue_replace(
        &self,
        tracks: Vec<FfiTrack>,
        start_index: u32,
    ) -> FfiResult<Option<FfiQueueEntry>> {
        let core_tracks: Result<Vec<Track>, FfiError> =
            tracks.into_iter().map(Track::try_from).collect();
        let mut q = self.queue.lock().unwrap_or_else(|e| e.into_inner());
        let cur = q.replace(core_tracks?, start_index as usize);
        self.flow.lock().unwrap_or_else(|e| e.into_inner()).end();
        Ok(cur.map(|e| FfiQueueEntry {
            entry_id: e.entry_id,
            track: FfiTrack::from(e.track.clone()),
        }))
    }

    /// Replaces the queue with the first batch of a Flow variety and remembers
    /// the variety. An empty batch or unknown variety leaves the queue alone.
    pub fn queue_replace_with_flow(
        &self,
        variety_id: String,
        tracks: Vec<FfiTrack>,
    ) -> FfiResult<FfiQueueEntry> {
        let variety = flow::cached_varieties(&self.database)?
            .into_iter()
            .find(|v| v.id == variety_id)
            .ok_or_else(|| FfiError::OperationFailed {
                reason: "unknown Flow variety".into(),
            })?;
        let core_tracks = tracks
            .into_iter()
            .map(Track::try_from)
            .collect::<Result<Vec<_>, _>>()?;
        let entry = {
            let mut q = self.queue.lock().unwrap_or_else(|e| e.into_inner());
            let mut flow = self.flow.lock().unwrap_or_else(|e| e.into_inner());
            if !flow.start(&mut q, variety, core_tracks) {
                return Err(FfiError::OperationFailed {
                    reason: "Flow returned no tracks".into(),
                });
            }
            q.current().cloned()
        };
        if let Err(e) = self
            .settings_service
            .update(|s| s.flow_last_variety = variety_id)
        {
            log::warn!("last Flow variety not saved: {e}");
        }
        entry
            .map(|e| FfiQueueEntry {
                entry_id: e.entry_id,
                track: FfiTrack::from(e.track),
            })
            .ok_or_else(|| FfiError::OperationFailed {
                reason: "Flow queue has no current track".into(),
            })
    }

    /// Claims a Flow refill if one is due. Every claim must be answered with
    /// `finish_flow_refill` or `cancel_flow_refill`.
    pub fn begin_flow_refill(&self) -> Option<FfiFlowRefill> {
        let q = self.queue.lock().unwrap_or_else(|e| e.into_inner());
        let mut flow = self.flow.lock().unwrap_or_else(|e| e.into_inner());
        flow.begin_refill(&q)
            .map(|(session_id, variety_id)| FfiFlowRefill {
                session_id,
                variety_id,
            })
    }

    pub fn finish_flow_refill(
        &self,
        session_id: u64,
        tracks: Vec<FfiTrack>,
    ) -> FfiFlowRefillResult {
        // One malformed track must not cost the whole batch.
        let batch = tracks
            .into_iter()
            .filter_map(|t| Track::try_from(t).ok())
            .collect();
        let mut q = self.queue.lock().unwrap_or_else(|e| e.into_inner());
        let mut flow = self.flow.lock().unwrap_or_else(|e| e.into_inner());
        flow.finish_refill(&mut q, session_id, batch)
    }

    pub fn cancel_flow_refill(&self, session_id: u64) {
        let q = self.queue.lock().unwrap_or_else(|e| e.into_inner());
        let mut flow = self.flow.lock().unwrap_or_else(|e| e.into_inner());
        flow.cancel_refill(&q, session_id);
    }

    // ------------------------------------------------------------------------
    // Flow varieties
    // ------------------------------------------------------------------------

    /// Cached varieties. The first entry is always the plain Flow, so a list
    /// of one means nothing has been loaded yet.
    pub fn get_flow_varieties(&self) -> FfiResult<Vec<FfiFlowVariety>> {
        let list = flow::cached_varieties(&self.database)?;
        Ok(list.into_iter().map(FfiFlowVariety::from).collect())
    }

    pub fn refresh_flow_varieties(
        &self,
        transport: Box<dyn DeezerGwTransport>,
    ) -> FfiResult<Vec<FfiFlowVariety>> {
        let _guard = self
            .flow_list_lock
            .lock()
            .unwrap_or_else(|e| e.into_inner());
        let user_id = Self::transport_user_id(transport.as_ref())?;
        let list = flow::refresh_varieties(&self.database, &user_id, transport.as_ref())?;
        Ok(list.into_iter().map(FfiFlowVariety::from).collect())
    }

    /// Drops the cached list and ends a running Flow (Deezer sign-out). Waits
    /// for a refresh in progress, so the cache always ends empty.
    pub fn clear_flow_varieties(&self) -> FfiResult<()> {
        self.flow.lock().unwrap_or_else(|e| e.into_inner()).end();
        let _guard = self
            .flow_list_lock
            .lock()
            .unwrap_or_else(|e| e.into_inner());
        flow::clear_varieties(&self.database)
    }

    /// The variety started last, or the plain Flow when it is no longer offered.
    pub fn get_last_flow_variety(&self) -> FfiResult<FfiFlowVariety> {
        let last = self.settings_service.load()?.flow_last_variety;
        let variety = flow::cached_varieties(&self.database)?
            .into_iter()
            .find(|v| v.id == last)
            .unwrap_or_else(provider_deezer::flow::FlowVariety::mix);
        Ok(variety.into())
    }

    /// One fresh batch of a mood or genre. The plain Flow is fetched by the platform.
    pub fn fetch_flow_tracks(
        &self,
        variety_id: String,
        transport: Box<dyn DeezerGwTransport>,
    ) -> FfiResult<Vec<FfiTrack>> {
        flow::fetch_tracks(&variety_id, transport.as_ref())
    }

    // ------------------------------------------------------------------------
    // Queue edits
    // ------------------------------------------------------------------------

    pub fn queue_play_next(&self, tracks: Vec<FfiTrack>) -> FfiResult<Vec<u64>> {
        let core_tracks: Result<Vec<Track>, FfiError> =
            tracks.into_iter().map(Track::try_from).collect();
        let mut q = self.queue.lock().unwrap_or_else(|e| e.into_inner());
        Ok(q.play_next(core_tracks?))
    }

    pub fn queue_add(&self, tracks: Vec<FfiTrack>) -> FfiResult<Vec<u64>> {
        let core_tracks: Result<Vec<Track>, FfiError> =
            tracks.into_iter().map(Track::try_from).collect();
        let mut q = self.queue.lock().unwrap_or_else(|e| e.into_inner());
        Ok(q.add_to_queue(core_tracks?))
    }

    pub fn queue_remove(&self, entry_id: u64) -> Option<bool> {
        let mut q = self.queue.lock().unwrap_or_else(|e| e.into_inner());
        q.remove(entry_id)
    }

    pub fn queue_move(&self, from_idx: u32, to_idx: u32) -> bool {
        let mut q = self.queue.lock().unwrap_or_else(|e| e.into_inner());
        q.move_entry(from_idx as usize, to_idx as usize)
    }

    pub fn queue_jump(&self, entry_id: u64) -> Option<FfiQueueEntry> {
        let mut q = self.queue.lock().unwrap_or_else(|e| e.into_inner());
        q.jump_to(entry_id).map(|e| FfiQueueEntry {
            entry_id: e.entry_id,
            track: FfiTrack::from(e.track.clone()),
        })
    }

    pub fn queue_advance(&self, reason: FfiAdvanceReason) -> Option<FfiQueueEntry> {
        let core_reason = match reason {
            FfiAdvanceReason::TrackEnded => AdvanceReason::TrackEnded,
            FfiAdvanceReason::UserSkip => AdvanceReason::UserSkip,
        };
        let mut q = self.queue.lock().unwrap_or_else(|e| e.into_inner());
        q.advance(core_reason).map(|e| FfiQueueEntry {
            entry_id: e.entry_id,
            track: FfiTrack::from(e.track.clone()),
        })
    }

    pub fn queue_previous(&self, position_ms: u64) -> FfiPreviousResult {
        let mut q = self.queue.lock().unwrap_or_else(|e| e.into_inner());
        match q.previous(position_ms) {
            PreviousOutcome::RestartCurrent => FfiPreviousResult {
                should_restart_current: true,
                moved_entry: None,
            },
            PreviousOutcome::Moved(e) => FfiPreviousResult {
                should_restart_current: false,
                moved_entry: Some(FfiQueueEntry {
                    entry_id: e.entry_id,
                    track: FfiTrack::from(e.track),
                }),
            },
            PreviousOutcome::Nothing => FfiPreviousResult {
                should_restart_current: false,
                moved_entry: None,
            },
        }
    }

    pub fn queue_set_repeat(&self, mode: FfiRepeatMode) {
        let mut q = self.queue.lock().unwrap_or_else(|e| e.into_inner());
        q.set_repeat(mode.into());
    }

    pub fn queue_set_shuffle(&self, enabled: bool) {
        let mut q = self.queue.lock().unwrap_or_else(|e| e.into_inner());
        q.set_shuffle(enabled);
    }

    pub fn get_queue_snapshot(&self) -> FfiQueueSnapshot {
        let q = self.queue.lock().unwrap_or_else(|e| e.into_inner());
        let snap = q.snapshot();
        FfiQueueSnapshot {
            entries: snap
                .entries
                .into_iter()
                .map(|e| FfiQueueEntry {
                    entry_id: e.entry_id,
                    track: FfiTrack::from(e.track),
                })
                .collect(),
            current_index: snap.current_index.map(|i| i as u32),
            repeat_mode: snap.repeat.into(),
            is_shuffled: snap.shuffle,
            flow: self
                .flow
                .lock()
                .unwrap_or_else(|e| e.into_inner())
                .variety()
                .cloned()
                .map(FfiFlowVariety::from),
        }
    }

    // ------------------------------------------------------------------------
    // Favorites & Playlists
    // ------------------------------------------------------------------------
    pub fn toggle_favorite(&self, track: FfiTrack) -> FfiResult<bool> {
        let t = Track::try_from(track)?;
        Ok(self.library_service.toggle_favorite(&t)?)
    }

    pub fn is_favorite(&self, track_id_str: String) -> FfiResult<bool> {
        let tid = TrackId::parse(&track_id_str)?;
        Ok(self.library_service.is_favorite(&tid)?)
    }

    pub fn get_favorites(&self) -> FfiResult<Vec<FfiTrack>> {
        let tracks = self.library_service.favorites()?;
        Ok(tracks.into_iter().map(FfiTrack::from).collect())
    }

    pub fn create_playlist(&self, name: String) -> FfiResult<FfiPlaylist> {
        let pl = self.library_service.create_playlist(&name)?;
        Ok(FfiPlaylist::from(pl))
    }

    pub fn rename_playlist(&self, playlist_id: String, new_name: String) -> FfiResult<()> {
        let pid = PlaylistId::new(playlist_id)?;
        Ok(self.library_service.rename_playlist(&pid, &new_name)?)
    }

    pub fn delete_playlist(&self, playlist_id: String) -> FfiResult<()> {
        let pid = PlaylistId::new(playlist_id)?;
        Ok(self.library_service.delete_playlist(&pid)?)
    }

    pub fn get_playlists(&self) -> FfiResult<Vec<FfiPlaylist>> {
        let mut list: Vec<FfiPlaylist> = self
            .library_service
            .playlists()?
            .into_iter()
            .map(FfiPlaylist::from)
            .collect();

        // Include dev fixture playlists if enabled
        if let Ok(settings) = self.settings_service.load() {
            if settings.show_dev_fixtures {
                if let Ok(dev_pls) = self.tokio_runtime.block_on(async {
                    self.dev_provider
                        .user_playlists(PageRequest::first(10))
                        .await
                }) {
                    list.extend(dev_pls.items.into_iter().map(FfiPlaylist::from));
                }
            }
        }
        Ok(list)
    }

    pub fn get_playlist_tracks(&self, playlist_id: String) -> FfiResult<Vec<FfiTrack>> {
        let pid = PlaylistId::new(&playlist_id)?;
        let tracks = if playlist_id.starts_with("dev:") {
            let page = self.tokio_runtime.block_on(async {
                self.dev_provider
                    .playlist_tracks(&pid, PageRequest::first(50))
                    .await
            })?;
            page.items
        } else if playlist_id.starts_with("deezer:") {
            let page = self.tokio_runtime.block_on(async {
                self.deezer_provider
                    .playlist_tracks(&pid, PageRequest::first(50))
                    .await
            })?;
            page.items
        } else {
            self.library_service.playlist_tracks(&pid)?
        };
        Ok(tracks.into_iter().map(FfiTrack::from).collect())
    }

    pub fn add_tracks_to_playlist(
        &self,
        playlist_id: String,
        tracks: Vec<FfiTrack>,
    ) -> FfiResult<()> {
        let pid = PlaylistId::new(playlist_id)?;
        let core_tracks: Result<Vec<Track>, FfiError> =
            tracks.into_iter().map(Track::try_from).collect();
        Ok(self.library_service.add_to_playlist(&pid, &core_tracks?)?)
    }

    pub fn remove_track_from_playlist(&self, playlist_id: String, position: u32) -> FfiResult<()> {
        let pid = PlaylistId::new(playlist_id)?;
        Ok(self.library_service.remove_from_playlist(&pid, position)?)
    }

    pub fn remove_track_by_id_from_playlist(
        &self,
        playlist_id: String,
        track_id: String,
    ) -> FfiResult<bool> {
        let pid = PlaylistId::new(playlist_id)?;
        let tid = TrackId::parse(&track_id)?;
        Ok(self
            .library_service
            .remove_track_by_id_from_playlist(&pid, &tid)?)
    }

    pub fn update_playlist_membership_cache(
        &self,
        playlist_id: String,
        track_id: String,
        is_member: bool,
    ) -> FfiResult<()> {
        self.database
            .update_playlist_membership_cache(&playlist_id, &track_id, is_member)?;
        Ok(())
    }

    pub fn clear_playlist_membership_cache(&self, playlist_id: String) -> FfiResult<()> {
        self.database.clear_playlist_membership_cache(&playlist_id)?;
        Ok(())
    }

    pub fn replace_playlist_membership_cache(
        &self,
        playlist_id: String,
        track_ids: Vec<String>,
    ) -> FfiResult<()> {
        self.database
            .replace_playlist_membership_cache(&playlist_id, &track_ids)?;
        Ok(())
    }

    pub fn get_playlists_needing_membership_sync(
        &self,
        playlists: Vec<FfiPlaylist>,
    ) -> FfiResult<Vec<String>> {
        let pairs: Vec<(String, u32)> = playlists
            .into_iter()
            .map(|p| (p.id, p.track_count))
            .collect();
        Ok(self.database.get_playlists_needing_membership_sync(&pairs)?)
    }

    pub fn get_playlists_containing_track(&self, track_id: String) -> FfiResult<Vec<String>> {
        Ok(self.database.get_playlists_containing_track(&track_id)?)
    }

    pub fn get_uncached_playlist_ids(&self, playlist_ids: Vec<String>) -> FfiResult<Vec<String>> {
        Ok(self.database.get_uncached_playlist_ids(&playlist_ids)?)
    }

    pub fn get_playlist_picker_items(
        &self,
        playlists: Vec<FfiPlaylist>,
        track_id: String,
        track_provider: String,
        query: String,
    ) -> FfiResult<Vec<FfiPlaylistPickerItem>> {
        let member_ids: std::collections::HashSet<String> = self
            .database
            .get_playlists_containing_track(&track_id)?
            .into_iter()
            .collect();
        let trimmed_query = query.trim().to_lowercase();
        let mut seen = std::collections::HashSet::with_capacity(playlists.len());
        let mut items = Vec::with_capacity(playlists.len());

        for playlist in playlists {
            if !seen.insert(playlist.id.clone()) {
                continue;
            }
            if !trimmed_query.is_empty() && !playlist.name.to_lowercase().contains(&trimmed_query) {
                continue;
            }
            let is_member = member_ids.contains(&playlist.id);
            let is_compatible = playlist.is_local || track_provider == "deezer";
            items.push(FfiPlaylistPickerItem {
                playlist,
                is_member,
                is_compatible,
            });
        }

        items.sort_by(|a, b| b.is_compatible.cmp(&a.is_compatible));
        Ok(items)
    }

    // ------------------------------------------------------------------------
    // Downloads
    // ------------------------------------------------------------------------
    pub fn download_track(&self, track: FfiTrack) -> FfiResult<FfiDownloadTask> {
        let tid = TrackId::parse(&track.id)?;

        // If already downloaded and valid, return existing completed task
        if let Ok(Some(_)) = self.download_manager.offline_path(&tid) {
            if let Ok(Some(task)) = self.database.find_by_track(&tid) {
                return Ok(FfiDownloadTask::from(task));
            }
        }

        // Determine download URL (check playback_uri, or fetch preview URL from Deezer)
        let mut download_url = track.playback_uri.clone();
        if download_url.is_none() && tid.provider().as_str() == ProviderId::DEEZER {
            if let Ok(num_id) = tid.key().parse::<u64>() {
                if let Ok(dz_track) = self
                    .tokio_runtime
                    .block_on(async { self.deezer_provider.client().track(num_id).await })
                {
                    download_url = dz_track.playback_uri;
                }
            }
        }

        let url = download_url.ok_or_else(|| FfiError::OperationFailed {
            reason: "No stream available to download for this track".into(),
        })?;

        let safe_name = sanitize_file_name(&format!("{} - {}.mp3", track.artist, track.title))?;
        let auth = AuthorizedDownload {
            track_id: tid.clone(),
            url,
            file_name: safe_name,
            expected_size: None,
            expected_sha256: None,
            supports_resume: true,
        };

        let task = self.download_manager.enqueue(auth)?;
        let task_id = task.id;

        // Spawn background worker to download and register
        let dm = self.download_manager.clone();
        let db = self.database.clone();
        let lp = self.local_provider.clone();
        let tid_clone = tid.clone();
        let track_clone = track.clone();

        self.tokio_runtime.spawn(async move {
            if let Ok(finished) = dm.run(task_id).await {
                if finished.state == DownloadState::Completed {
                    let file_path = dm.completed_path(&finished);
                    let local_track = Track {
                        id: tid_clone,
                        title: track_clone.title,
                        artist: track_clone.artist,
                        album: track_clone.album,
                        duration_ms: track_clone.duration_ms,
                        artwork_url: track_clone.artwork_url,
                        playback_uri: Some(format!("file://{}", file_path.to_string_lossy())),
                        is_preview: track_clone.is_preview,
                        origin: DataOrigin::Real,
                    };
                    let _ = db.upsert_tracks(&[local_track.clone()]);
                    lp.load(vec![local_track]);
                }
            }
        });

        Ok(FfiDownloadTask::from(task))
    }

    pub fn enqueue_authorized_download(
        &self,
        url: String,
        sha256: Option<String>,
    ) -> FfiResult<FfiDownloadTask> {
        let auth = user_supplied_download(&url, sha256)?;
        let task = self.download_manager.enqueue(auth)?;
        let dm = self.download_manager.clone();
        let task_id = task.id;
        self.tokio_runtime.spawn(async move {
            let _ = dm.run(task_id).await;
        });
        Ok(FfiDownloadTask::from(task))
    }

    pub fn list_downloads(&self) -> FfiResult<Vec<FfiDownloadTask>> {
        let tasks = self.download_manager.list()?;
        Ok(tasks.into_iter().map(FfiDownloadTask::from).collect())
    }

    pub fn get_downloaded_tracks(&self) -> FfiResult<Vec<FfiTrack>> {
        let tasks = self.download_manager.list()?;
        let mut results = Vec::new();
        for t in tasks {
            if t.state == DownloadState::Completed {
                if let Ok(Some(path)) = self.download_manager.offline_path(&t.track_id) {
                    if let Ok(Some(track)) = self.database.track(&t.track_id) {
                        let mut ffi = FfiTrack::from(track);
                        ffi.playback_uri = Some(format!("file://{}", path.to_string_lossy()));
                        results.push(ffi);
                    }
                }
            }
        }
        Ok(results)
    }

    pub fn pause_download(&self, id: i64) -> FfiResult<FfiDownloadTask> {
        let t = self.download_manager.pause(id)?;
        Ok(FfiDownloadTask::from(t))
    }

    pub fn resume_download(&self, id: i64) -> FfiResult<FfiDownloadTask> {
        let t = self.download_manager.resume(id)?;
        let dm = self.download_manager.clone();
        let db = self.database.clone();
        let lp = self.local_provider.clone();
        self.tokio_runtime.spawn(async move {
            if let Ok(finished) = dm.run(id).await {
                if finished.state == DownloadState::Completed {
                    let file_path = dm.completed_path(&finished);
                    if let Ok(Some(existing_track)) = db.track(&finished.track_id) {
                        let mut local_track = existing_track;
                        local_track.playback_uri =
                            Some(format!("file://{}", file_path.to_string_lossy()));
                        let _ = db.upsert_tracks(&[local_track.clone()]);
                        lp.load(vec![local_track]);
                    }
                }
            }
        });
        Ok(FfiDownloadTask::from(t))
    }

    pub fn cancel_download(&self, id: i64) -> FfiResult<FfiDownloadTask> {
        let t = self.download_manager.cancel(id)?;
        Ok(FfiDownloadTask::from(t))
    }

    pub fn retry_download(&self, id: i64) -> FfiResult<FfiDownloadTask> {
        let t = self.download_manager.retry(id)?;
        let dm = self.download_manager.clone();
        let db = self.database.clone();
        let lp = self.local_provider.clone();
        self.tokio_runtime.spawn(async move {
            if let Ok(finished) = dm.run(id).await {
                if finished.state == DownloadState::Completed {
                    let file_path = dm.completed_path(&finished);
                    if let Ok(Some(existing_track)) = db.track(&finished.track_id) {
                        let mut local_track = existing_track;
                        local_track.playback_uri =
                            Some(format!("file://{}", file_path.to_string_lossy()));
                        let _ = db.upsert_tracks(&[local_track.clone()]);
                        lp.load(vec![local_track]);
                    }
                }
            }
        });
        Ok(FfiDownloadTask::from(t))
    }

    pub fn remove_download(&self, id: i64) -> FfiResult<()> {
        Ok(self.download_manager.remove(id)?)
    }

    pub fn get_offline_path(&self, track_id_str: String) -> FfiResult<Option<String>> {
        let tid = TrackId::parse(&track_id_str)?;
        let path = self.download_manager.offline_path(&tid)?;
        Ok(path.map(|p| p.to_string_lossy().into_owned()))
    }

    // ------------------------------------------------------------------------
    // Themes
    // ------------------------------------------------------------------------
    pub fn get_current_theme(&self) -> FfiTheme {
        let id = self.active_theme_id.read().unwrap_or_else(|e| e.into_inner());
        let mut theme = FfiTheme::from(self.theme_registry.resolve_or_default(&id));
        if let Ok(settings) = self.settings_service.load() {
            if let Some(custom_accent) = settings.custom_accent_color {
                theme.accent_color = custom_accent;
            }
        }
        theme
    }

    pub fn list_themes(&self) -> Vec<FfiTheme> {
        self.theme_registry
            .list()
            .into_iter()
            .map(FfiTheme::from)
            .collect()
    }

    pub fn set_theme(&self, theme_id: String) -> FfiResult<FfiTheme> {
        let theme = self.theme_registry.resolve_or_default(&theme_id);
        *self
            .active_theme_id
            .write()
            .unwrap_or_else(|e| e.into_inner()) = theme.id.clone();
        self.settings_service
            .update(|s| s.theme_id = theme.id.clone())?;
        Ok(self.get_current_theme())
    }

    pub fn set_custom_accent_color(&self, hex_color: Option<String>) -> FfiResult<FfiTheme> {
        let normalized = match hex_color {
            Some(raw) => {
                let trimmed = raw.trim();
                if trimmed.is_empty() {
                    None
                } else {
                    let with_hash = if trimmed.starts_with('#') {
                        trimmed.to_uppercase()
                    } else {
                        format!("#{}", trimmed.to_uppercase())
                    };
                    if !core_settings::is_valid_hex_color(&with_hash) {
                        return Err(FfiError::OperationFailed {
                            reason: "Invalid hex color. Expected #RRGGBB (e.g. #FF4081)".into(),
                        });
                    }
                    Some(with_hash)
                }
            }
            None => None,
        };

        self.settings_service
            .update(|s| s.custom_accent_color = normalized.clone())?;
        Ok(self.get_current_theme())
    }

    pub fn import_theme_json(&self, json_str: String) -> FfiResult<FfiTheme> {
        let manifest = self.theme_registry.import_json(&json_str)?;
        Ok(FfiTheme::from(manifest))
    }

    // ------------------------------------------------------------------------
    // Mods (WebAssembly sandboxed)
    // ------------------------------------------------------------------------
    pub fn list_mods(&self) -> Vec<FfiModInfo> {
        self.mod_manager
            .list()
            .into_iter()
            .map(|m| FfiModInfo {
                id: m.manifest.id,
                name: m.manifest.name,
                version: m.manifest.version,
                author: m.manifest.author,
                description: m.manifest.description,
                is_enabled: m.state == ModState::Enabled,
                is_builtin: m.is_builtin,
                has_custom_track_menu: m
                    .manifest
                    .permissions
                    .contains(&ModPermission::CustomTrackMenu),
                last_error: m.last_error,
            })
            .collect()
    }

    pub fn set_mod_enabled(&self, mod_id: String, enabled: bool) -> FfiResult<()> {
        Ok(self.mod_manager.set_enabled(&mod_id, enabled)?)
    }

    pub fn get_custom_track_actions(&self) -> Vec<FfiModInfo> {
        self.mod_manager
            .get_track_menu_actions()
            .into_iter()
            .map(|m| FfiModInfo {
                id: m.manifest.id,
                name: m.manifest.name,
                version: m.manifest.version,
                author: m.manifest.author,
                description: m.manifest.description,
                is_enabled: m.state == ModState::Enabled,
                is_builtin: m.is_builtin,
                has_custom_track_menu: true,
                last_error: m.last_error,
            })
            .collect()
    }

    pub fn execute_track_mod_action(
        &self,
        mod_id: String,
        track_id_str: String,
    ) -> FfiResult<String> {
        let input = format!(r#"{{"trackId":"{track_id_str}"}}"#);
        let res =
            self.mod_manager
                .execute_action(&mod_id, ModPermission::CustomTrackMenu, &input)?;

        if res.success {
            Ok(res
                .output_message
                .unwrap_or_else(|| "Mod executed successfully".into()))
        } else {
            Err(FfiError::OperationFailed {
                reason: res.error.unwrap_or_else(|| "Mod trapped or failed".into()),
            })
        }
    }

    // ------------------------------------------------------------------------
    // Deezer Account & Extended Catalog (Refreezer-Style Features & Direct Auth)
    // ------------------------------------------------------------------------
    pub fn get_deezer_auth_url(&self, app_id: Option<String>) -> String {
        let aid = app_id.unwrap_or_else(|| "524482".into());
        format!(
            "https://connect.deezer.com/oauth/auth.php?app_id={aid}&redirect_uri=kawaiideezer://auth/deezer&response_type=token&perms=basic_access,email,offline_access,manage_library,listening_history"
        )
    }

    pub fn set_deezer_access_token(&self, token_input: String) -> FfiResult<FfiDeezerUser> {
        let mut token = token_input.trim();
        if let Some(idx) = token.find("access_token=") {
            let after = &token[idx + "access_token=".len()..];
            token = after.split('&').next().unwrap_or(after);
        }

        if token.is_empty() {
            return Err(FfiError::OperationFailed {
                reason: "Empty Deezer access token provided".into(),
            });
        }

        let user = self.tokio_runtime.block_on(async {
            self.deezer_provider.client().get_current_user(token).await
        })?;

        let is_prem = user.is_premium();
        let status_lbl = user.status_label();

        self.settings_service.update(|s| {
            s.deezer_access_token = Some(token.to_string());
            s.deezer_user_id = Some(user.id.to_string());
        })?;

        Ok(FfiDeezerUser {
            id: user.id.to_string(),
            name: user.name,
            email: user.email,
            status_label: status_lbl,
            is_premium: is_prem,
            link: user.link,
            picture_medium: user.picture_medium,
            nb_playlists: user.nb_playlists.unwrap_or(0),
            is_authenticated: true,
        })
    }

    pub fn set_deezer_user_id(&self, user_input: String) -> FfiResult<FfiDeezerUser> {
        let id_str = extract_numeric_id(&user_input).ok_or_else(|| FfiError::OperationFailed {
            reason: "Invalid Deezer User ID or URL. Please provide a numeric ID or deezer.com/profile URL.".into(),
        })?;

        let user = self.tokio_runtime.block_on(async {
            self.deezer_provider.client().get_user(&id_str).await
        })?;

        let is_prem = user.is_premium();
        let status_lbl = if is_prem { user.status_label() } else { "Public Profile".to_string() };

        self.settings_service.update(|s| {
            s.deezer_user_id = Some(id_str.clone());
            s.deezer_access_token = None;
        })?;

        Ok(FfiDeezerUser {
            id: user.id.to_string(),
            name: user.name,
            email: user.email,
            status_label: status_lbl,
            is_premium: is_prem,
            link: user.link,
            picture_medium: user.picture_medium,
            nb_playlists: user.nb_playlists.unwrap_or(0),
            is_authenticated: false,
        })
    }

    pub fn simulate_deezer_premium_login(&self) -> FfiResult<FfiDeezerUser> {
        self.settings_service.update(|s| {
            s.deezer_access_token = Some("demo_premium_token".into());
            s.deezer_user_id = Some("5".into());
        })?;

        Ok(FfiDeezerUser {
            id: "5".into(),
            name: "Kawaii Deezer Premium".into(),
            email: Some("premium@kawaiideezer.app".into()),
            status_label: "Deezer Premium (HiFi)".into(),
            is_premium: true,
            link: Some("https://www.deezer.com/profile/5".into()),
            picture_medium: Some("https://e-cdns-images.dzcdn.net/images/user/250x250-000000-80-0-0.jpg".into()),
            nb_playlists: 14,
            is_authenticated: true,
        })
    }

    pub fn get_deezer_user(&self) -> FfiResult<Option<FfiDeezerUser>> {
        let settings = self.settings_service.load()?;

        if let Some(token) = &settings.deezer_access_token {
            if token == "demo_premium_token" {
                return Ok(Some(FfiDeezerUser {
                    id: "5".into(),
                    name: "PlasmaWave Premium".into(),
                    email: Some("premium@deezer.plasmawave".into()),
                    status_label: "Deezer Premium (HiFi)".into(),
                    is_premium: true,
                    link: Some("https://www.deezer.com/profile/5".into()),
                    picture_medium: Some("https://e-cdns-images.dzcdn.net/images/user/250x250-000000-80-0-0.jpg".into()),
                    nb_playlists: 14,
                    is_authenticated: true,
                }));
            }
            if let Ok(user) = self.tokio_runtime.block_on(async {
                self.deezer_provider.client().get_current_user(token).await
            }) {
                let is_prem = user.is_premium();
                let status_lbl = user.status_label();
                return Ok(Some(FfiDeezerUser {
                    id: user.id.to_string(),
                    name: user.name,
                    email: user.email,
                    status_label: status_lbl,
                    is_premium: is_prem,
                    link: user.link,
                    picture_medium: user.picture_medium,
                    nb_playlists: user.nb_playlists.unwrap_or(0),
                    is_authenticated: true,
                }));
            }
        }

        let Some(uid) = settings.deezer_user_id else {
            return Ok(None);
        };

        let user = self.tokio_runtime.block_on(async {
            self.deezer_provider.client().get_user(&uid).await
        })?;

        let is_prem = user.is_premium();
        let status_lbl = if is_prem { user.status_label() } else { "Public Profile".to_string() };

        Ok(Some(FfiDeezerUser {
            id: user.id.to_string(),
            name: user.name,
            email: user.email,
            status_label: status_lbl,
            is_premium: is_prem,
            link: user.link,
            picture_medium: user.picture_medium,
            nb_playlists: user.nb_playlists.unwrap_or(0),
            is_authenticated: false,
        }))
    }

    pub fn clear_deezer_user(&self) -> FfiResult<()> {
        self.settings_service.update(|s| {
            s.deezer_user_id = None;
            s.deezer_access_token = None;
        })?;
        Ok(())
    }

    pub fn get_deezer_user_playlists(&self, page: u32) -> FfiResult<Vec<FfiPlaylist>> {
        let settings = self.settings_service.load()?;
        let req = PageRequest::new(page.saturating_mul(25), 25);

        if let Some(token) = &settings.deezer_access_token {
            if token == "demo_premium_token" {
                return Ok(vec![
                    FfiPlaylist {
                        id: "deezer:loved_tracks".into(),
                        name: "Sevdiğim Şarkılar (Loved Tracks)".into(),
                        description: Some("Tüm favori şarkılarınız".into()),
                        is_local: false,
                        track_count: 50,
                        artwork_url: Some("https://e-cdns-images.dzcdn.net/images/cover/d41d8cd98f00b204e9800998ecf8427e/250x250-000000-80-0-0.jpg".into()),
                        origin: "public_catalog".into(),
                    },
                    FfiPlaylist {
                        id: "deezer:flow".into(),
                        name: "Deezer Flow (Kişisel Akış)".into(),
                        description: Some("Zevkinize özel sonsuz müzik akışı".into()),
                        is_local: false,
                        track_count: 40,
                        artwork_url: Some("https://e-cdns-images.dzcdn.net/images/cover/250x250-000000-80-0-0.jpg".into()),
                        origin: "public_catalog".into(),
                    },
                ]);
            }
            if let Ok(p) = self.tokio_runtime.block_on(async {
                self.deezer_provider.client().get_my_playlists(token, req).await
            }) {
                return Ok(p.items.into_iter().map(FfiPlaylist::from).collect());
            }
        }

        let Some(uid) = settings.deezer_user_id else {
            return Ok(Vec::new());
        };
        let p = self.tokio_runtime.block_on(async {
            self.deezer_provider
                .client()
                .get_user_playlists(&uid, req)
                .await
        })?;
        Ok(p.items.into_iter().map(FfiPlaylist::from).collect())
    }

    pub fn get_deezer_user_favorites(&self, page: u32) -> FfiResult<Vec<FfiTrack>> {
        let settings = self.settings_service.load()?;
        let req = PageRequest::new(page.saturating_mul(25), 25);

        if let Some(token) = &settings.deezer_access_token {
            if token == "demo_premium_token" {
                let chart = self.tokio_runtime.block_on(async {
                    self.deezer_provider.client().chart_tracks(req).await
                })?;
                return Ok(chart.items.into_iter().map(FfiTrack::from).collect());
            }
            if let Ok(p) = self.tokio_runtime.block_on(async {
                self.deezer_provider.client().get_my_favorites(token, req).await
            }) {
                return Ok(p.items.into_iter().map(FfiTrack::from).collect());
            }
        }

        let Some(uid) = settings.deezer_user_id else {
            return Ok(Vec::new());
        };
        let p = self.tokio_runtime.block_on(async {
            self.deezer_provider
                .client()
                .get_user_favorites(&uid, req)
                .await
        })?;
        Ok(p.items.into_iter().map(FfiTrack::from).collect())
    }

    pub fn get_deezer_flow(&self) -> FfiResult<Vec<FfiTrack>> {
        let settings = self.settings_service.load()?;

        if let Some(token) = &settings.deezer_access_token {
            if token == "demo_premium_token" {
                let chart = self.tokio_runtime.block_on(async {
                    self.deezer_provider.client().chart_tracks(PageRequest::new(0, 30)).await
                })?;
                return Ok(chart.items.into_iter().map(FfiTrack::from).collect());
            }
            if let Ok(tracks) = self.tokio_runtime.block_on(async {
                self.deezer_provider.client().get_my_flow(token).await
            }) {
                return Ok(tracks.into_iter().map(FfiTrack::from).collect());
            }
        }

        Ok(Vec::new())
    }

    pub fn get_deezer_album(&self, album_id: String) -> FfiResult<FfiAlbum> {
        let clean_id = album_id.strip_prefix("deezer:").unwrap_or(&album_id);
        let num: u64 = clean_id.parse().map_err(|_| FfiError::OperationFailed {
            reason: format!("Invalid album id `{album_id}`"),
        })?;
        let a = self.tokio_runtime.block_on(async {
            self.deezer_provider.client().get_album(num).await
        })?;
        Ok(FfiAlbum {
            id: format!("deezer:{}", a.id),
            title: a.title,
            artist_name: a.artist.map(|ar| ar.name).unwrap_or_default(),
            cover_url: a.cover_medium,
            release_date: a.release_date,
            nb_tracks: a.nb_tracks.unwrap_or(0),
            record_type: a.record_type,
        })
    }

    pub fn get_deezer_album_tracks(&self, album_id: String) -> FfiResult<Vec<FfiTrack>> {
        let clean_id = album_id.strip_prefix("deezer:").unwrap_or(&album_id);
        let num: u64 = clean_id.parse().map_err(|_| FfiError::OperationFailed {
            reason: format!("Invalid album id `{album_id}`"),
        })?;
        let p = self.tokio_runtime.block_on(async {
            self.deezer_provider
                .client()
                .get_album_tracks(num, PageRequest::first(100))
                .await
        })?;
        Ok(p.items.into_iter().map(FfiTrack::from).collect())
    }

    pub fn get_deezer_artist(&self, artist_id: String) -> FfiResult<FfiArtist> {
        let clean_id = artist_id.strip_prefix("deezer:").unwrap_or(&artist_id);
        let num: u64 = clean_id.parse().map_err(|_| FfiError::OperationFailed {
            reason: format!("Invalid artist id `{artist_id}`"),
        })?;
        let a = self.tokio_runtime.block_on(async {
            self.deezer_provider.client().get_artist(num).await
        })?;
        Ok(FfiArtist::from(a))
    }

    pub fn get_deezer_artist_top_tracks(&self, artist_id: String) -> FfiResult<Vec<FfiTrack>> {
        let clean_id = artist_id.strip_prefix("deezer:").unwrap_or(&artist_id);
        let num: u64 = clean_id.parse().map_err(|_| FfiError::OperationFailed {
            reason: format!("Invalid artist id `{artist_id}`"),
        })?;
        let p = self.tokio_runtime.block_on(async {
            self.deezer_provider
                .client()
                .get_artist_top_tracks(num, PageRequest::first(50))
                .await
        })?;
        Ok(p.items.into_iter().map(FfiTrack::from).collect())
    }

    pub fn get_deezer_artist_albums(&self, artist_id: String) -> FfiResult<Vec<FfiAlbum>> {
        let clean_id = artist_id.strip_prefix("deezer:").unwrap_or(&artist_id);
        let num: u64 = clean_id.parse().map_err(|_| FfiError::OperationFailed {
            reason: format!("Invalid artist id `{artist_id}`"),
        })?;
        let p = self.tokio_runtime.block_on(async {
            self.deezer_provider
                .client()
                .get_artist_albums(num, PageRequest::first(50))
                .await
        })?;
        Ok(p.items.into_iter().map(FfiAlbum::from).collect())
    }

    pub fn get_deezer_playlist_tracks(&self, playlist_id: String) -> FfiResult<Vec<FfiTrack>> {
        let clean_id = playlist_id.strip_prefix("deezer:").unwrap_or(&playlist_id);
        let num: u64 = clean_id.parse().map_err(|_| FfiError::OperationFailed {
            reason: format!("Invalid playlist id `{playlist_id}`"),
        })?;
        let p = self.tokio_runtime.block_on(async {
            self.deezer_provider
                .client()
                .public_playlist_tracks(num, PageRequest::first(100))
                .await
        })?;
        Ok(p.items.into_iter().map(FfiTrack::from).collect())
    }

    pub fn search_deezer_tracks(&self, query: String) -> FfiResult<Vec<FfiTrack>> {
        let p = self.tokio_runtime.block_on(async {
            self.deezer_provider
                .search_tracks(&query, PageRequest::first(30))
                .await
        })?;
        Ok(p.items.into_iter().map(FfiTrack::from).collect())
    }

    pub fn search_deezer_albums(&self, query: String) -> FfiResult<Vec<FfiAlbum>> {
        let p = self.tokio_runtime.block_on(async {
            self.deezer_provider
                .client()
                .search_albums(&query, PageRequest::first(30))
                .await
        })?;
        Ok(p.items.into_iter().map(FfiAlbum::from).collect())
    }

    pub fn search_deezer_artists(&self, query: String) -> FfiResult<Vec<FfiArtist>> {
        let p = self.tokio_runtime.block_on(async {
            self.deezer_provider
                .client()
                .search_artists(&query, PageRequest::first(30))
                .await
        })?;
        Ok(p.items.into_iter().map(FfiArtist::from).collect())
    }

    pub fn search_deezer_playlists(&self, query: String) -> FfiResult<Vec<FfiPlaylist>> {
        let p = self.tokio_runtime.block_on(async {
            self.deezer_provider
                .client()
                .search_playlists(&query, PageRequest::first(30))
                .await
        })?;
        Ok(p.items.into_iter().map(FfiPlaylist::from).collect())
    }

    // ------------------------------------------------------------------------
    // Search overview, artist profile, saved albums, recent searches
    // ------------------------------------------------------------------------
    pub fn search_deezer_overview(&self, query: String) -> FfiResult<FfiSearchOverview> {
        let q = query.trim();
        if q.is_empty() {
            return Ok(FfiSearchOverview::default());
        }
        self.ensure_local_tracks_loaded();
        let include_dev = self.show_dev_fixtures();
        let client = self.deezer_provider.client();
        let page = PageRequest::first(OVERVIEW_SECTION_LIMIT);
        let (tracks, artists, albums, playlists) = self.tokio_runtime.block_on(async {
            tokio::join!(
                self.search_tracks_merged(q, include_dev),
                client.search_artists(q, page),
                client.search_albums(q, page),
                client.search_playlists(q, page),
            )
        });
        let mut tracks = tracks_or_empty(tracks, "tracks");
        tracks.truncate(OVERVIEW_TRACK_LIMIT);
        let artists = page_or_empty(artists, "artists");
        let albums = page_or_empty(albums, "albums");
        let playlists = page_or_empty(playlists, "playlists");

        let top_result = core_library::search::pick_top_result(q, &artists, &albums, &tracks)
            .map(FfiSearchTopResult::from);
        Ok(FfiSearchOverview {
            top_result,
            tracks: tracks.into_iter().map(FfiTrack::from).collect(),
            artists: artists.into_iter().map(FfiArtist::from).collect(),
            albums: albums.into_iter().map(FfiAlbum::from).collect(),
            playlists: playlists.into_iter().map(FfiPlaylist::from).collect(),
        })
    }

    pub fn get_deezer_artist_profile(&self, artist_id: String) -> FfiResult<FfiArtistProfile> {
        let num =
            catalog::parse_deezer_num_id(&artist_id).ok_or_else(|| FfiError::OperationFailed {
                reason: format!("Invalid artist id `{artist_id}`"),
            })?;
        let client = self.deezer_provider.client();
        let (detail, top, albums, related) = self.tokio_runtime.block_on(async {
            tokio::join!(
                client.get_artist(num),
                client.get_artist_top_tracks(num, PageRequest::first(10)),
                client.get_artist_albums(num, PageRequest::first(100)),
                client.get_artist_related(num, PageRequest::first(10)),
            )
        });
        let artist = FfiArtist::from(detail?);
        let top_tracks = page_or_empty(top, "artist top tracks");
        let (albums, singles) =
            core_library::search::split_discography(page_or_empty(albums, "artist albums"));
        let related = page_or_empty(related, "related artists");
        Ok(FfiArtistProfile {
            artist,
            top_tracks: top_tracks.into_iter().map(FfiTrack::from).collect(),
            albums: albums.into_iter().map(FfiAlbum::from).collect(),
            singles: singles.into_iter().map(FfiAlbum::from).collect(),
            related: related.into_iter().map(FfiArtist::from).collect(),
        })
    }

    pub fn resolve_deezer_artist_by_name(&self, name: String) -> FfiResult<Option<FfiArtist>> {
        let p = self.tokio_runtime.block_on(async {
            self.deezer_provider
                .client()
                .search_artists(&name, PageRequest::first(OVERVIEW_SECTION_LIMIT))
                .await
        })?;
        Ok(
            core_library::search::best_name_match(&name, &p.items, |a| a.name.as_str())
                .cloned()
                .map(FfiArtist::from),
        )
    }

    pub fn resolve_deezer_album_by_name(
        &self,
        album: String,
        artist: String,
    ) -> FfiResult<Option<FfiAlbum>> {
        let album = album.trim();
        if album.is_empty() {
            return Ok(None);
        }
        let query = format!("{} {album}", artist.trim());
        let p = self.tokio_runtime.block_on(async {
            self.deezer_provider
                .client()
                .search_albums(&query, PageRequest::first(OVERVIEW_SECTION_LIMIT))
                .await
        })?;
        Ok(
            core_library::search::best_name_match(album, &p.items, |a| a.title.as_str())
                .cloned()
                .map(FfiAlbum::from),
        )
    }

    pub fn get_recent_searches(&self) -> FfiResult<Vec<String>> {
        Ok(self.database.recent_searches()?)
    }

    pub fn add_recent_search(&self, query: String) -> FfiResult<()> {
        Ok(self.database.add_recent_search(&query)?)
    }

    pub fn remove_recent_search(&self, query: String) -> FfiResult<()> {
        Ok(self.database.remove_recent_search(&query)?)
    }

    pub fn clear_recent_searches(&self) -> FfiResult<()> {
        Ok(self.database.clear_recent_searches()?)
    }

    pub fn get_saved_albums(&self) -> FfiResult<Vec<FfiAlbum>> {
        Ok(self
            .database
            .list_saved_albums()?
            .into_iter()
            .map(FfiAlbum::from)
            .collect())
    }

    pub fn is_album_saved(&self, album_id: String) -> FfiResult<bool> {
        let key = match catalog::parse_deezer_num_id(&album_id) {
            Some(num) => format!("deezer:{num}"),
            None => album_id,
        };
        Ok(self.database.is_album_saved(&key)?)
    }

    /// Saves or unsaves `album` on Deezer. The local cache is written
    /// optimistically and restored when the gw call fails.
    pub fn set_album_saved(
        &self,
        album: FfiAlbum,
        saved: bool,
        transport: Box<dyn DeezerGwTransport>,
    ) -> FfiResult<bool> {
        let _guard = self.lock_saved_albums()?;
        let user_id = Self::transport_user_id(transport.as_ref())?;
        let num =
            catalog::parse_deezer_num_id(&album.id).ok_or_else(|| FfiError::OperationFailed {
                reason: format!("Invalid album id `{}`", album.id),
            })?;
        let key = format!("deezer:{num}");
        self.claim_saved_album_cache(&user_id)?;

        let previous = if self.database.is_album_saved(&key)? {
            self.database
                .list_saved_albums()?
                .into_iter()
                .find(|a| a.album_id == key)
        } else {
            None
        };

        if saved {
            // Re-saving keeps the original position in the saved list.
            let saved_at = previous.as_ref().map_or_else(now_epoch_ms, |p| p.saved_at);
            self.database
                .upsert_saved_album(&catalog::stored_saved_album(&album, num, saved_at))?;
        } else {
            self.database.delete_saved_album(&key)?;
        }

        let call = if saved {
            provider_deezer::gw_albums::add_favorite_album(num)
        } else {
            provider_deezer::gw_albums::remove_favorite_album(num)
        };
        let method = call.method;
        let outcome = catalog::call_gw(transport.as_ref(), call).and_then(|results| {
            if provider_deezer::gw_albums::is_success(&results) {
                Ok(())
            } else {
                Err(catalog::gw_rejected(method))
            }
        });

        if let Err(err) = outcome {
            // The call may fail because the album already is in the requested
            // state on Deezer (stale cache). Verify against the remote list.
            if let Ok(remote) = catalog::fetch_all_favorite_albums(transport.as_ref(), &user_id) {
                if remote.iter().any(|a| a.id == key) == saved {
                    if let Err(e) = self.replace_saved_album_cache(&remote) {
                        log::warn!("set_album_saved: cache refresh after verify failed: {e}");
                    }
                    return Ok(saved);
                }
            }
            let restored = match &previous {
                Some(row) => self.database.upsert_saved_album(row),
                None => self.database.delete_saved_album(&key),
            };
            if let Err(e) = restored {
                log::warn!("set_album_saved: rollback failed: {e}");
            }
            return Err(err);
        }
        Ok(saved)
    }

    /// Replaces the saved-album cache with the user's Deezer favorites.
    /// On failure the cache is left untouched (unless it belonged to another
    /// account, in which case it is dropped first). An empty remote list does
    /// not wipe a non-empty cache: gw has been seen to answer an albums
    /// request successfully but with no rows, which used to erase albums the
    /// user had saved. The cached list is returned instead.
    pub fn sync_saved_albums(
        &self,
        transport: Box<dyn DeezerGwTransport>,
    ) -> FfiResult<Vec<FfiAlbum>> {
        let _guard = self.lock_saved_albums()?;
        let user_id = Self::transport_user_id(transport.as_ref())?;
        self.claim_saved_album_cache(&user_id)?;
        let albums = catalog::fetch_all_favorite_albums(transport.as_ref(), &user_id)?;
        if albums.is_empty() {
            let cached = self.database.list_saved_albums()?;
            if !cached.is_empty() {
                log::warn!(
                    "sync_saved_albums: empty remote list, keeping {} cached albums",
                    cached.len()
                );
                return Ok(cached.into_iter().map(FfiAlbum::from).collect());
            }
        }
        self.replace_saved_album_cache(&albums)?;
        Ok(albums.into_iter().map(FfiAlbum::from).collect())
    }

    /// Drops the saved-album cache and its owner tag (Deezer logout).
    /// Waits for any in-flight save/sync, so the cache always ends empty.
    pub fn clear_saved_albums(&self) -> FfiResult<()> {
        let _guard = self.lock_saved_albums()?;
        self.database.clear_saved_albums()?;
        KeyValueStore::remove(self.database.as_ref(), SAVED_ALBUMS_OWNER_KEY)?;
        Ok(())
    }

    // ------------------------------------------------------------------------
    // Settings
    // ------------------------------------------------------------------------
    pub fn get_settings(&self) -> FfiResult<FfiSettings> {
        let s = self.settings_service.load()?;
        Ok(FfiSettings::from(s))
    }

    pub fn update_settings(&self, settings: FfiSettings) -> FfiResult<FfiSettings> {
        let updated = self.settings_service.update(|s| {
            s.theme_id = settings.theme_id.clone();
            s.language = Language::from_key(&settings.language).unwrap_or(Language::System);
            s.show_dev_fixtures = settings.show_dev_fixtures;
            s.downloads_wifi_only = settings.downloads_wifi_only;
            s.download_storage_limit_mib = settings.download_storage_limit_mib;
            s.mods_enabled = settings.mods_enabled;
            s.deezer_user_id = settings.deezer_user_id.clone();
            s.deezer_access_token = settings.deezer_access_token.clone();
            s.custom_accent_color = settings.custom_accent_color.clone();
            s.high_refresh_rate = settings.high_refresh_rate;
            s.dynamic_color_enabled = settings.dynamic_color_enabled;
            s.swipe_to_skip = settings.swipe_to_skip;
            s.seekbar_style = settings.seekbar_style.clone();
            s.nav_bar_style =
                core_settings::normalize_nav_bar_style(&settings.nav_bar_style).to_owned();
            s.screen_transition =
                core_settings::normalize_screen_transition(Some(&settings.screen_transition))
                    .to_owned();
            s.album_frame = settings.album_frame.clone();
            s.header_logo_style = settings.header_logo_style.clone();
            s.home_feed_type = settings.home_feed_type.clone();
            s.flow_hero_card_enabled = settings.flow_hero_card_enabled;
            s.flow_quick_access_pinned = settings.flow_quick_access_pinned;
            s.flow_library_pinned = settings.flow_library_pinned;
            s.flow_picker_style =
                core_settings::normalize_flow_picker_style(&settings.flow_picker_style).to_owned();
            s.downloads_quick_access_pinned = settings.downloads_quick_access_pinned;
            s.downloads_library_pinned = settings.downloads_library_pinned;
            s.resume_playback_enabled = settings.resume_playback_enabled;
            s.collect_listening_stats = settings.collect_listening_stats;
            s.collect_listening_history = settings.collect_listening_history;
            s.save_resume_position = settings.save_resume_position;
            s.enabled_home_widgets = settings.enabled_home_widgets.clone();
            s.home_edit_hold_seconds = settings.home_edit_hold_seconds.clamp(3, 10);
            s.local_filter_short_tracks = settings.local_filter_short_tracks;
            s.ambient_speed_pct =
                core_settings::ambient_speed_pct_from_multiplier(settings.ambient_speed);
            s.ambient_intensity_pct =
                core_settings::ambient_intensity_pct_from_multiplier(settings.ambient_intensity);
        })?;
        *self
            .active_theme_id
            .write()
            .unwrap_or_else(|e| e.into_inner()) = updated.theme_id.clone();
        Ok(FfiSettings::from(updated))
    }

    // ------------------------------------------------------------------------
    // Home Screen Layout & Widget Customization (Rust Single Source of Truth)
    // ------------------------------------------------------------------------
    pub fn get_home_layout(&self) -> FfiResult<Vec<FfiHomeWidgetItem>> {
        let items = self.settings_service.load_home_layout()?;
        Ok(items.into_iter().map(FfiHomeWidgetItem::from).collect())
    }

    pub fn get_home_widget_catalog(&self) -> Vec<FfiHomeWidgetCatalogEntry> {
        home_widget_catalog()
            .into_iter()
            .map(FfiHomeWidgetCatalogEntry::from)
            .collect()
    }

    pub fn add_home_widget(
        &self,
        kind: String,
        insert_at: Option<u32>,
    ) -> FfiResult<Vec<FfiHomeWidgetItem>> {
        let items = self.settings_service.add_home_widget(&kind, insert_at)?;
        Ok(items.into_iter().map(FfiHomeWidgetItem::from).collect())
    }

    pub fn remove_home_widget(&self, instance_id: String) -> FfiResult<Vec<FfiHomeWidgetItem>> {
        let items = self.settings_service.remove_home_widget(&instance_id)?;
        Ok(items.into_iter().map(FfiHomeWidgetItem::from).collect())
    }

    pub fn move_home_widget(
        &self,
        instance_id: String,
        to_index: u32,
    ) -> FfiResult<Vec<FfiHomeWidgetItem>> {
        let items = self.settings_service.move_home_widget(&instance_id, to_index)?;
        Ok(items.into_iter().map(FfiHomeWidgetItem::from).collect())
    }

    pub fn reorder_home_widgets(
        &self,
        ordered_instance_ids: Vec<String>,
    ) -> FfiResult<Vec<FfiHomeWidgetItem>> {
        let items = self
            .settings_service
            .reorder_home_widgets(ordered_instance_ids)?;
        Ok(items.into_iter().map(FfiHomeWidgetItem::from).collect())
    }

    pub fn customize_home_widget(
        &self,
        instance_id: String,
        patch: FfiHomeWidgetPatch,
    ) -> FfiResult<Vec<FfiHomeWidgetItem>> {
        let items = self
            .settings_service
            .customize_home_widget(&instance_id, patch.into())?;
        Ok(items.into_iter().map(FfiHomeWidgetItem::from).collect())
    }

    pub fn set_home_widget_kind_enabled(
        &self,
        kind: String,
        enabled: bool,
    ) -> FfiResult<Vec<FfiHomeWidgetItem>> {
        let items = self
            .settings_service
            .set_home_widget_kind_enabled(&kind, enabled)?;
        Ok(items.into_iter().map(FfiHomeWidgetItem::from).collect())
    }

    pub fn restore_home_layout(
        &self,
        items: Vec<FfiHomeWidgetItem>,
    ) -> FfiResult<Vec<FfiHomeWidgetItem>> {
        let restored = self
            .settings_service
            .save_home_layout(items.into_iter().map(HomeWidgetItem::from).collect())?;
        Ok(restored.into_iter().map(FfiHomeWidgetItem::from).collect())
    }

    pub fn reset_home_layout(&self) -> FfiResult<Vec<FfiHomeWidgetItem>> {
        let items = self.settings_service.reset_home_layout()?;
        Ok(items.into_iter().map(FfiHomeWidgetItem::from).collect())
    }

    // ------------------------------------------------------------------------
    // Library Layout, Playlist Appearance & Recent Playlists (Rust Source of Truth)
    // ------------------------------------------------------------------------
    pub fn get_library_layout(
        &self,
        flow_pinned: bool,
        downloads_pinned: bool,
    ) -> FfiResult<Vec<FfiHomeWidgetItem>> {
        Ok(to_ffi_layout(
            self.settings_service
                .load_library_layout(flow_pinned, downloads_pinned)?,
        ))
    }

    pub fn get_library_widget_catalog(&self) -> Vec<FfiHomeWidgetCatalogEntry> {
        library_widget_catalog()
            .into_iter()
            .map(FfiHomeWidgetCatalogEntry::from)
            .collect()
    }

    pub fn add_library_widget(
        &self,
        kind: String,
        insert_at: Option<u32>,
    ) -> FfiResult<Vec<FfiHomeWidgetItem>> {
        Ok(to_ffi_layout(
            self.settings_service.add_library_widget(&kind, insert_at)?,
        ))
    }

    pub fn remove_library_widget(&self, instance_id: String) -> FfiResult<Vec<FfiHomeWidgetItem>> {
        Ok(to_ffi_layout(
            self.settings_service.remove_library_widget(&instance_id)?,
        ))
    }

    pub fn move_library_widget(
        &self,
        instance_id: String,
        to_index: u32,
    ) -> FfiResult<Vec<FfiHomeWidgetItem>> {
        Ok(to_ffi_layout(
            self.settings_service
                .move_library_widget(&instance_id, to_index)?,
        ))
    }

    pub fn reorder_library_widgets(
        &self,
        ordered_instance_ids: Vec<String>,
    ) -> FfiResult<Vec<FfiHomeWidgetItem>> {
        Ok(to_ffi_layout(
            self.settings_service
                .reorder_library_widgets(ordered_instance_ids)?,
        ))
    }

    pub fn customize_library_widget(
        &self,
        instance_id: String,
        patch: FfiHomeWidgetPatch,
    ) -> FfiResult<Vec<FfiHomeWidgetItem>> {
        Ok(to_ffi_layout(
            self.settings_service
                .customize_library_widget(&instance_id, patch.into())?,
        ))
    }

    pub fn restore_library_layout(
        &self,
        items: Vec<FfiHomeWidgetItem>,
    ) -> FfiResult<Vec<FfiHomeWidgetItem>> {
        Ok(to_ffi_layout(self.settings_service.save_library_layout(
            items.into_iter().map(HomeWidgetItem::from).collect(),
        )?))
    }

    pub fn reset_library_layout(
        &self,
        flow_pinned: bool,
        downloads_pinned: bool,
    ) -> FfiResult<Vec<FfiHomeWidgetItem>> {
        Ok(to_ffi_layout(
            self.settings_service
                .reset_library_layout(flow_pinned, downloads_pinned)?,
        ))
    }

    pub fn get_library_view_prefs(
        &self,
        legacy_grid: bool,
        legacy_sort: String,
    ) -> FfiResult<FfiLibraryViewPrefs> {
        Ok(self
            .settings_service
            .load_library_view_prefs(legacy_grid, &legacy_sort)?
            .into())
    }

    pub fn set_library_view_prefs(
        &self,
        prefs: FfiLibraryViewPrefs,
    ) -> FfiResult<FfiLibraryViewPrefs> {
        Ok(self
            .settings_service
            .save_library_view_prefs(prefs.into())?
            .into())
    }

    pub fn reset_library_view_prefs(&self) -> FfiResult<FfiLibraryViewPrefs> {
        Ok(self.settings_service.reset_library_view_prefs()?.into())
    }

    pub fn get_playlist_appearances(&self) -> FfiResult<Vec<FfiPlaylistAppearance>> {
        Ok(to_ffi_appearances(
            self.settings_service.playlist_appearances()?,
        ))
    }

    pub fn set_playlist_appearance(
        &self,
        appearance: FfiPlaylistAppearance,
    ) -> FfiResult<Vec<FfiPlaylistAppearance>> {
        Ok(to_ffi_appearances(
            self.settings_service
                .set_playlist_appearance(appearance.into())?,
        ))
    }

    pub fn clear_playlist_appearance(
        &self,
        playlist_id: String,
    ) -> FfiResult<Vec<FfiPlaylistAppearance>> {
        Ok(to_ffi_appearances(
            self.settings_service
                .clear_playlist_appearance(&playlist_id)?,
        ))
    }

    pub fn prune_playlist_appearances(
        &self,
        existing_ids: Vec<String>,
    ) -> FfiResult<Vec<FfiPlaylistAppearance>> {
        Ok(to_ffi_appearances(
            self.settings_service
                .prune_playlist_appearances(&existing_ids)?,
        ))
    }

    /// Validates a playlist title (trim, non-empty, length, no control chars).
    pub fn normalize_playlist_title(&self, raw: String) -> FfiResult<String> {
        Ok(validate_playlist_name(&raw)?)
    }

    pub fn record_playlist_open(
        &self,
        playlist_id: String,
        name: String,
        artwork_url: Option<String>,
    ) -> FfiResult<()> {
        let opened_at = i64::try_from(now_epoch_ms()).unwrap_or(i64::MAX);
        self.database.record_playlist_open(
            &playlist_id,
            &name,
            artwork_url.as_deref(),
            opened_at,
        )?;
        Ok(())
    }

    pub fn get_recent_playlists(&self, limit: u32) -> FfiResult<Vec<FfiRecentPlaylist>> {
        let rows = self.database.recent_playlists(limit.max(1))?;
        Ok(rows.into_iter().map(FfiRecentPlaylist::from).collect())
    }

    pub fn forget_playlist_open(&self, playlist_id: String) -> FfiResult<()> {
        self.database.forget_playlist_open(&playlist_id)?;
        Ok(())
    }

    // ------------------------------------------------------------------------
    // User Custom Themes (Rust Color Luminance/Contrast & SQLite Persistence)
    // ------------------------------------------------------------------------
    pub fn list_user_custom_themes(&self) -> FfiResult<Vec<FfiCustomThemeSpec>> {
        let list = self.database.list_user_custom_themes()?;
        Ok(list.into_iter().map(FfiCustomThemeSpec::from).collect())
    }

    pub fn save_user_custom_theme(&self, spec: FfiCustomThemeSpec) -> FfiResult<FfiTheme> {
        let core_spec = CustomThemeSpec::from(spec).normalized();
        let manifest = core_spec.to_manifest()?;
        if !core_settings::is_valid_theme_id(&manifest.id) {
            return Err(FfiError::OperationFailed {
                reason: format!("invalid theme id '{}'", manifest.id),
            });
        }
        self.database
            .save_user_custom_theme(&core_spec, now_epoch_ms())?;
        self.theme_registry.register(manifest.clone())?;
        *self
            .active_theme_id
            .write()
            .unwrap_or_else(|e| e.into_inner()) = manifest.id.clone();
        self.settings_service.update(|s| {
            s.theme_id = manifest.id.clone();
            s.custom_accent_color = Some(core_spec.accent_hex.clone());
        })?;
        Ok(self.get_current_theme())
    }

    pub fn delete_user_custom_theme(&self, theme_id: String) -> FfiResult<FfiTheme> {
        self.database.delete_user_custom_theme(&theme_id)?;
        let _ = self.theme_registry.remove(&theme_id);
        let current_id = self
            .active_theme_id
            .read()
            .unwrap_or_else(|e| e.into_inner())
            .clone();
        if current_id == theme_id {
            let fallback_id = "org.kde.breeze-dark".to_string();
            *self
            .active_theme_id
            .write()
            .unwrap_or_else(|e| e.into_inner()) = fallback_id.clone();
            let _ = self.settings_service.update(|s| {
                s.theme_id = fallback_id.clone();
                s.custom_accent_color = None;
            });
        }
        Ok(self.get_current_theme())
    }

    // ------------------------------------------------------------------------
    // Listening Statistics, History, Privacy & User Data Export
    // ------------------------------------------------------------------------
    pub fn set_local_tz_offset_ms(&self, offset_ms: i64) {
        if let Ok(mut guard) = self.local_tz_offset_ms.lock() {
            *guard = offset_ms.clamp(-14 * 3_600_000, 14 * 3_600_000);
        }
    }

    pub fn set_private_session(&self, enabled: bool, duration_ms: u64, now_ms: u64) -> FfiPrivateSessionStatus {
        let ts = if now_ms > 0 { now_ms } else { now_epoch_ms() };
        let next = if !enabled {
            None
        } else if duration_ms == 0 {
            Some(0)
        } else {
            Some(ts.saturating_add(duration_ms))
        };
        if let Ok(mut guard) = self.private_session_until_ms.lock() {
            *guard = next;
        }
        FfiPrivateSessionStatus {
            active: next.is_some(),
            until_epoch_ms: next.unwrap_or(0),
        }
    }

    pub fn get_private_session_status(&self, now_ms: u64) -> FfiPrivateSessionStatus {
        let ts = if now_ms > 0 { now_ms } else { now_epoch_ms() };
        let mut guard = match self.private_session_until_ms.lock() {
            Ok(g) => g,
            Err(_) => return FfiPrivateSessionStatus { active: false, until_epoch_ms: 0 },
        };
        match *guard {
            None => FfiPrivateSessionStatus { active: false, until_epoch_ms: 0 },
            Some(0) => FfiPrivateSessionStatus { active: true, until_epoch_ms: 0 },
            Some(until) if until > ts => FfiPrivateSessionStatus { active: true, until_epoch_ms: until },
            Some(_) => {
                *guard = None;
                FfiPrivateSessionStatus { active: false, until_epoch_ms: 0 }
            }
        }
    }

    pub fn record_track_play(
        &self,
        track: FfiTrack,
        collect_stats: bool,
        collect_history: bool,
        timestamp_ms: u64,
    ) -> FfiResult<()> {
        let ts = if timestamp_ms > 0 {
            timestamp_ms
        } else {
            now_epoch_ms()
        };
        if self.get_private_session_status(ts).active {
            return Ok(());
        }
        let stored = StoredTrackRecord::from(track);
        let tz = self.local_tz_offset_ms.lock().map(|g| *g).unwrap_or(0);
        if collect_stats {
            self.database.record_track_play_stat(&stored, ts)?;
            let _ = self.database.record_analytics_play(&stored, ts, tz);
        }
        if collect_history {
            self.database.record_history_entry(&stored, ts)?;
        }
        Ok(())
    }

    pub fn record_listening_tick(
        &self,
        track: FfiTrack,
        delta_ms: u64,
        collect_stats: bool,
        timestamp_ms: u64,
    ) -> FfiResult<u64> {
        let ts = if timestamp_ms > 0 {
            timestamp_ms
        } else {
            now_epoch_ms()
        };
        if !collect_stats || self.get_private_session_status(ts).active {
            return Ok(self.database.get_total_listening_time_ms()?);
        }
        let stored = StoredTrackRecord::from(track);
        let tz = self.local_tz_offset_ms.lock().map(|g| *g).unwrap_or(0);
        let total = self.database.record_listening_tick(&stored, delta_ms, ts)?;
        let _ = self.database.record_analytics_tick(&stored, delta_ms, ts, tz);
        Ok(total)
    }

    pub fn record_track_outcome(
        &self,
        completed: bool,
        collect_stats: bool,
        timestamp_ms: u64,
    ) -> FfiResult<()> {
        let ts = if timestamp_ms > 0 {
            timestamp_ms
        } else {
            now_epoch_ms()
        };
        if !collect_stats || self.get_private_session_status(ts).active {
            return Ok(());
        }
        let tz = self.local_tz_offset_ms.lock().map(|g| *g).unwrap_or(0);
        self.database.record_track_outcome(completed, ts, tz)?;
        Ok(())
    }

    pub fn get_listening_analytics(
        &self,
        period_id: String,
        sort_by: String,
        now_ms: u64,
    ) -> FfiResult<FfiListeningAnalytics> {
        let ts = if now_ms > 0 { now_ms } else { now_epoch_ms() };
        let tz = self.local_tz_offset_ms.lock().map(|g| *g).unwrap_or(0);
        let summary = self
            .database
            .get_listening_analytics(&period_id, &sort_by, ts, tz)?;
        Ok(summary.into())
    }

    pub fn build_listening_stats_csv(&self) -> FfiResult<String> {
        Ok(self.database.build_listening_stats_csv()?)
    }

    pub fn import_user_data_json(
        &self,
        raw_json: String,
        merge: bool,
    ) -> FfiResult<FfiImportBackupReport> {
        let report = self.database.import_user_data_json(&raw_json, merge)?;
        // Refresh custom themes in ThemeRegistry if any were imported
        if let Ok(custom_themes) = self.database.list_user_custom_themes() {
            for spec in custom_themes {
                if let Ok(manifest) = spec.to_manifest() {
                    let _ = self.theme_registry.register(manifest);
                }
            }
        }
        Ok(report.into())
    }

    pub fn clear_listening_history_only(&self) -> FfiResult<()> {
        self.database.clear_listening_history_only()?;
        Ok(())
    }

    pub fn clear_listening_stats_only(&self) -> FfiResult<()> {
        self.database.clear_listening_stats_only()?;
        Ok(())
    }

    pub fn clear_last_24h_data(&self, now_ms: u64) -> FfiResult<()> {
        let ts = if now_ms > 0 { now_ms } else { now_epoch_ms() };
        let tz = self.local_tz_offset_ms.lock().map(|g| *g).unwrap_or(0);
        self.database.clear_last_24h_data(ts, tz)?;
        Ok(())
    }

    pub fn delete_single_track_stat(&self, track_id: String) -> FfiResult<()> {
        self.database.delete_single_track_stat(&track_id)?;
        Ok(())
    }

    pub fn get_listening_stats(&self, limit: u32) -> FfiResult<Vec<FfiTrackListeningStat>> {
        let stats = self.database.get_listening_stats(limit.max(1))?;
        Ok(stats
            .into_iter()
            .map(FfiTrackListeningStat::from)
            .collect())
    }

    pub fn upsert_listening_stats_batch(&self, stats: Vec<FfiTrackListeningStat>) -> FfiResult<()> {
        let core_stats: Vec<StoredTrackListeningStat> = stats
            .into_iter()
            .map(StoredTrackListeningStat::from)
            .collect();
        self.database.upsert_listening_stats_batch(&core_stats)?;
        Ok(())
    }

    pub fn get_recent_tracks(&self, limit: u32) -> FfiResult<Vec<FfiTrack>> {
        let tracks = self.database.get_recent_tracks(limit.max(1))?;
        Ok(tracks.into_iter().map(FfiTrack::from).collect())
    }

    pub fn set_recent_tracks(&self, tracks: Vec<FfiTrack>) -> FfiResult<()> {
        let base_ts = now_epoch_ms();
        let total = tracks.len() as u64;
        let entries: Vec<StoredHistoryEntry> = tracks
            .into_iter()
            .enumerate()
            .map(|(idx, t)| StoredHistoryEntry {
                track: StoredTrackRecord::from(t),
                play_count: 1,
                played_at_ms: base_ts.saturating_sub((total - idx as u64) * 1000),
            })
            .collect();
        self.database.upsert_history_batch(&entries)?;
        Ok(())
    }

    pub fn get_most_played_tracks(&self, limit: u32) -> FfiResult<Vec<FfiTrack>> {
        let tracks = self.database.get_most_played_tracks(limit.max(1))?;
        Ok(tracks.into_iter().map(FfiTrack::from).collect())
    }

    pub fn get_total_listening_time_ms(&self) -> FfiResult<u64> {
        Ok(self.database.get_total_listening_time_ms()?)
    }

    pub fn set_total_listening_time_ms(&self, total_ms: u64) -> FfiResult<()> {
        self.database.set_total_listening_time_ms(total_ms)?;
        Ok(())
    }

    pub fn format_duration_tr(&self, ms: u64) -> String {
        let total_seconds = ms / 1000;
        let hours = total_seconds / 3600;
        let minutes = (total_seconds % 3600) / 60;
        let seconds = total_seconds % 60;
        if hours > 0 {
            format!("{hours} sa {minutes} dk")
        } else if minutes > 0 {
            format!("{minutes} dk {seconds} sn")
        } else {
            format!("{seconds} sn")
        }
    }

    pub fn build_user_data_export_json(&self, exported_at_epoch_ms: u64) -> FfiResult<String> {
        let settings = self.settings_service.load().unwrap_or_default();
        let total_ms = self.database.get_total_listening_time_ms()?;
        let stats = self.database.get_listening_stats(500)?;
        let recent = self.database.get_recent_tracks(200)?;
        let resume = self.database.get_resume_state()?;
        let custom_themes = self.database.list_user_custom_themes()?;
        let daily_stats = self.database.load_daily_points(None).unwrap_or_default();
        let hourly_stats = self.database.load_hourly_buckets().unwrap_or_default();

        let stats_json: Vec<serde_json::Value> = stats
            .iter()
            .map(|s| {
                serde_json::json!({
                    "trackId": s.track.id,
                    "provider": s.track.provider,
                    "title": s.track.title,
                    "artist": s.track.artist,
                    "album": s.track.album,
                    "durationMs": s.track.duration_ms,
                    "artworkUrl": s.track.artwork_url,
                    "playCount": s.play_count,
                    "totalListenedMs": s.total_listened_ms,
                    "totalListenedFormatted": self.format_duration_tr(s.total_listened_ms),
                    "lastPlayedAtMs": s.last_played_at_ms,
                })
            })
            .collect();

        let recent_json: Vec<serde_json::Value> = recent
            .iter()
            .map(|t| {
                serde_json::json!({
                    "id": t.id,
                    "provider": t.provider,
                    "title": t.title,
                    "artist": t.artist,
                    "album": t.album,
                    "durationMs": t.duration_ms,
                    "artworkUrl": t.artwork_url,
                })
            })
            .collect();

        let resume_json = resume.map(|r| {
            serde_json::json!({
                "trackId": r.track.id,
                "title": r.track.title,
                "artist": r.track.artist,
                "positionMs": r.position_ms,
                "durationMs": r.duration_ms,
                "updatedAtMs": r.updated_at_ms,
            })
        });

        let root = serde_json::json!({
            "app": "kawaii-deezer",
            "engine": "Kawaii Deezer Rust Core (SQLite v3)",
            "exportedAtEpochMs": exported_at_epoch_ms,
            "totalListeningTimeMs": total_ms,
            "totalListeningTimeFormatted": self.format_duration_tr(total_ms),
            "privacySettings": {
                "collectListeningStats": settings.collect_listening_stats,
                "collectListeningHistory": settings.collect_listening_history,
                "saveResumePosition": settings.save_resume_position,
                "resumePlaybackEnabled": settings.resume_playback_enabled,
            },
            "listeningStats": stats_json,
            "dailyStats": daily_stats,
            "hourlyStats": hourly_stats,
            "recentHistory": recent_json,
            "resumeState": resume_json,
            "customThemes": custom_themes,
            "customThemesCount": custom_themes.len(),
        });

        serde_json::to_string_pretty(&root).map_err(|e| FfiError::OperationFailed {
            reason: format!("JSON export serialization failed: {e}"),
        })
    }

    pub fn clear_all_collected_user_data(&self) -> FfiResult<()> {
        self.database.clear_all_collected_user_data()?;
        Ok(())
    }

    // ------------------------------------------------------------------------
    // Resume Playback State
    // ------------------------------------------------------------------------
    pub fn save_resume_playback_state(&self, state: FfiResumePlaybackState) -> FfiResult<()> {
        let mut core_state = StoredResumePlaybackState::from(state);
        if core_state.updated_at_ms == 0 {
            core_state.updated_at_ms = now_epoch_ms();
        }
        self.database.save_resume_state(&core_state)?;
        Ok(())
    }

    pub fn get_resume_playback_state(&self) -> FfiResult<Option<FfiResumePlaybackState>> {
        let state = self.database.get_resume_state()?;
        Ok(state.map(FfiResumePlaybackState::from))
    }

    pub fn clear_resume_playback_state(&self) -> FfiResult<()> {
        self.database.clear_resume_state()?;
        Ok(())
    }

    // ------------------------------------------------------------------------
    // Pinned Items & Fast Playlist Entries Cache
    // ------------------------------------------------------------------------
    pub fn get_pinned_items(&self) -> FfiResult<Vec<FfiPinnedItem>> {
        let items = self.database.get_pinned_items()?;
        Ok(items.into_iter().map(FfiPinnedItem::from).collect())
    }

    pub fn set_pinned_items(&self, items: Vec<FfiPinnedItem>) -> FfiResult<()> {
        let core_items: Vec<StoredPinnedItem> =
            items.into_iter().map(StoredPinnedItem::from).collect();
        self.database.set_pinned_items(&core_items)?;
        Ok(())
    }

    pub fn toggle_pinned_item(&self, item: FfiPinnedItem) -> FfiResult<Vec<FfiPinnedItem>> {
        let updated = self
            .database
            .toggle_pinned_item(StoredPinnedItem::from(item))?;
        Ok(updated.into_iter().map(FfiPinnedItem::from).collect())
    }

    pub fn remove_pinned_item(&self, pin_id: String) -> FfiResult<Vec<FfiPinnedItem>> {
        let updated = self.database.remove_pinned_item(&pin_id)?;
        Ok(updated.into_iter().map(FfiPinnedItem::from).collect())
    }

    pub fn get_cached_playlist_entries(
        &self,
        playlist_id: String,
    ) -> FfiResult<Option<Vec<FfiPlaylistTrackEntry>>> {
        let entries = self.database.get_cached_playlist_entries(&playlist_id)?;
        Ok(entries.map(|list| {
            list.into_iter()
                .map(FfiPlaylistTrackEntry::from)
                .collect()
        }))
    }

    pub fn set_cached_playlist_entries(
        &self,
        playlist_id: String,
        entries: Vec<FfiPlaylistTrackEntry>,
    ) -> FfiResult<()> {
        let core_entries: Vec<StoredPlaylistTrackEntry> = entries
            .into_iter()
            .map(StoredPlaylistTrackEntry::from)
            .collect();
        self.database
            .set_cached_playlist_entries(&playlist_id, &core_entries, now_epoch_ms())?;
        Ok(())
    }

    pub fn get_all_cached_playlist_entries(
        &self,
    ) -> FfiResult<std::collections::HashMap<String, Vec<FfiPlaylistTrackEntry>>> {
        let pairs = self.database.get_all_cached_playlist_entries()?;
        let mut out = std::collections::HashMap::with_capacity(pairs.len());
        for (pid, list) in pairs {
            out.insert(
                pid,
                list.into_iter()
                    .map(FfiPlaylistTrackEntry::from)
                    .collect(),
            );
        }
        Ok(out)
    }

    pub fn delete_cached_playlist_entries(&self, playlist_id: String) -> FfiResult<()> {
        self.database.delete_cached_playlist_entries(&playlist_id)?;
        Ok(())
    }

    // ------------------------------------------------------------------------
    // Rust Sorting & Home Widget Algorithms
    // ------------------------------------------------------------------------
    pub fn sort_playlist_tracks(
        &self,
        mut entries: Vec<FfiPlaylistTrackEntry>,
        sort: FfiPlaylistTrackSort,
    ) -> Vec<FfiPlaylistTrackEntry> {
        match sort {
            FfiPlaylistTrackSort::Default => {
                entries.sort_by(|a, b| a.original_index.cmp(&b.original_index));
                entries
            }
            FfiPlaylistTrackSort::NewestFirst => {
                entries.sort_by(|a, b| {
                    b.added_at
                        .is_some()
                        .cmp(&a.added_at.is_some())
                        .then_with(|| b.added_at.cmp(&a.added_at))
                        .then_with(|| a.original_index.cmp(&b.original_index))
                });
                entries
            }
            FfiPlaylistTrackSort::OldestFirst => {
                entries.sort_by(|a, b| {
                    b.added_at
                        .is_some()
                        .cmp(&a.added_at.is_some())
                        .then_with(|| a.added_at.cmp(&b.added_at))
                        .then_with(|| a.original_index.cmp(&b.original_index))
                });
                entries
            }
            FfiPlaylistTrackSort::TitleAz => {
                entries.sort_by(|a, b| {
                    a.track
                        .title
                        .to_lowercase()
                        .cmp(&b.track.title.to_lowercase())
                        .then_with(|| a.original_index.cmp(&b.original_index))
                });
                entries
            }
            FfiPlaylistTrackSort::ArtistAz => {
                entries.sort_by(|a, b| {
                    a.track
                        .artist
                        .to_lowercase()
                        .cmp(&b.track.artist.to_lowercase())
                        .then_with(|| {
                            a.track
                                .title
                                .to_lowercase()
                                .cmp(&b.track.title.to_lowercase())
                        })
                });
                entries
            }
            FfiPlaylistTrackSort::AlbumAz => {
                entries.sort_by(|a, b| {
                    a.track
                        .album
                        .to_lowercase()
                        .cmp(&b.track.album.to_lowercase())
                        .then_with(|| {
                            a.track
                                .title
                                .to_lowercase()
                                .cmp(&b.track.title.to_lowercase())
                        })
                });
                entries
            }
            FfiPlaylistTrackSort::DurationAsc => {
                entries.sort_by(|a, b| {
                    a.track
                        .duration_ms
                        .cmp(&b.track.duration_ms)
                        .then_with(|| a.original_index.cmp(&b.original_index))
                });
                entries
            }
            FfiPlaylistTrackSort::DurationDesc => {
                entries.sort_by(|a, b| {
                    b.track
                        .duration_ms
                        .cmp(&a.track.duration_ms)
                        .then_with(|| a.original_index.cmp(&b.original_index))
                });
                entries
            }
        }
    }

    pub fn sort_library_playlists(
        &self,
        mut playlists: Vec<FfiLibraryPlaylistEntry>,
        sort: FfiLibraryPlaylistSort,
    ) -> Vec<FfiPlaylist> {
        match sort {
            FfiLibraryPlaylistSort::Default => {
                playlists.sort_by(|a, b| b.is_pinned.cmp(&a.is_pinned));
            }
            FfiLibraryPlaylistSort::TitleAz => {
                playlists.sort_by(|a, b| {
                    b.is_pinned.cmp(&a.is_pinned).then_with(|| {
                        a.playlist
                            .name
                            .to_lowercase()
                            .cmp(&b.playlist.name.to_lowercase())
                    })
                });
            }
            FfiLibraryPlaylistSort::TitleZa => {
                playlists.sort_by(|a, b| {
                    b.is_pinned.cmp(&a.is_pinned).then_with(|| {
                        b.playlist
                            .name
                            .to_lowercase()
                            .cmp(&a.playlist.name.to_lowercase())
                    })
                });
            }
            FfiLibraryPlaylistSort::TrackCountDesc => {
                playlists.sort_by(|a, b| {
                    b.is_pinned
                        .cmp(&a.is_pinned)
                        .then_with(|| b.playlist.track_count.cmp(&a.playlist.track_count))
                        .then_with(|| {
                            a.playlist
                                .name
                                .to_lowercase()
                                .cmp(&b.playlist.name.to_lowercase())
                        })
                });
            }
            FfiLibraryPlaylistSort::TrackCountAsc => {
                playlists.sort_by(|a, b| {
                    b.is_pinned
                        .cmp(&a.is_pinned)
                        .then_with(|| a.playlist.track_count.cmp(&b.playlist.track_count))
                        .then_with(|| {
                            a.playlist
                                .name
                                .to_lowercase()
                                .cmp(&b.playlist.name.to_lowercase())
                        })
                });
            }
        }
        playlists.into_iter().map(|e| e.playlist).collect()
    }

    pub fn get_quick_artists(
        &self,
        limit: u32,
        fallback_tracks: Vec<FfiTrack>,
    ) -> FfiResult<Vec<FfiQuickArtistItem>> {
        let stats = self.database.get_listening_stats(200)?;
        let recent = self.database.get_recent_tracks(100)?;

        struct Acc {
            display_name: String,
            play_count: u32,
            sample_track: FfiTrack,
            order: usize,
        }

        let mut map: std::collections::HashMap<String, Acc> = std::collections::HashMap::new();
        let mut seq = 0usize;

        for s in stats {
            let trimmed = s.track.artist.trim().to_string();
            if trimmed.is_empty() {
                continue;
            }
            let key = trimmed.to_lowercase();
            let ffi_track = FfiTrack::from(s.track);
            match map.get_mut(&key) {
                Some(acc) => {
                    acc.play_count = acc.play_count.saturating_add(s.play_count);
                    if acc.sample_track.artwork_url.is_none() && ffi_track.artwork_url.is_some() {
                        acc.sample_track = ffi_track;
                    }
                }
                None => {
                    map.insert(
                        key,
                        Acc {
                            display_name: trimmed,
                            play_count: s.play_count,
                            sample_track: ffi_track,
                            order: seq,
                        },
                    );
                    seq += 1;
                }
            }
        }

        for r in recent.into_iter().map(FfiTrack::from).chain(fallback_tracks) {
            let trimmed = r.artist.trim().to_string();
            if trimmed.is_empty() {
                continue;
            }
            let key = trimmed.to_lowercase();
            match map.get_mut(&key) {
                Some(acc) => {
                    if acc.sample_track.artwork_url.is_none() && r.artwork_url.is_some() {
                        acc.sample_track = r;
                    }
                }
                None => {
                    map.insert(
                        key,
                        Acc {
                            display_name: trimmed,
                            play_count: 0,
                            sample_track: r,
                            order: seq,
                        },
                    );
                    seq += 1;
                }
            }
        }

        let mut items: Vec<Acc> = map.into_values().collect();
        items.sort_by(|a, b| {
            b.play_count
                .cmp(&a.play_count)
                .then_with(|| a.order.cmp(&b.order))
        });

        Ok(items
            .into_iter()
            .take(limit as usize)
            .map(|a| FfiQuickArtistItem {
                artist: a.display_name,
                play_count: a.play_count,
                sample_track: a.sample_track,
            })
            .collect())
    }

    pub fn generate_mood_mix(
        &self,
        mood: String,
        limit: u32,
        candidate_tracks: Vec<FfiTrack>,
    ) -> Vec<FfiTrack> {
        let mut seen = std::collections::HashSet::new();
        let mut pool = Vec::new();

        // Include recent & stats tracks alongside candidates
        let stats = self.database.get_listening_stats(200).unwrap_or_default();
        let mut play_counts: std::collections::HashMap<String, u32> =
            std::collections::HashMap::new();
        for s in &stats {
            play_counts.insert(s.track.id.clone(), s.play_count);
        }

        for t in candidate_tracks
            .into_iter()
            .chain(stats.into_iter().map(|s| FfiTrack::from(s.track)))
        {
            if seen.insert(t.id.clone()) {
                pool.push(t);
            }
        }

        if pool.is_empty() {
            return Vec::new();
        }

        let seed = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map(|d| d.subsec_nanos() as u64 ^ d.as_secs())
            .unwrap_or(0x9E37_79B9_7F4A_7C15);

        let mood_key = mood.trim().to_lowercase();

        let mut scored: Vec<(i64, u64, FfiTrack)> = pool
            .into_iter()
            .enumerate()
            .map(|(idx, track)| {
                let text = format!(
                    "{} {} {}",
                    track.title.to_lowercase(),
                    track.artist.to_lowercase(),
                    track.album.to_lowercase()
                );
                let mut score: i64 = 0;
                match mood_key.as_str() {
                    "enerjik" => {
                        if (110_000..=235_000).contains(&track.duration_ms) {
                            score += 35;
                        }
                        for kw in [
                            "remix", "dance", "club", "rock", "rap", "pop", "beat", "fast",
                            "fire", "party", "phonk", "hyper", "power", "action",
                        ] {
                            if text.contains(kw) {
                                score += 45;
                            }
                        }
                    }
                    "chill" => {
                        if track.duration_ms >= 200_000 {
                            score += 35;
                        }
                        for kw in [
                            "chill", "acoustic", "lofi", "ambient", "piano", "slow", "soft",
                            "dream", "instrumental", "rain", "calm", "jazz",
                        ] {
                            if text.contains(kw) {
                                score += 45;
                            }
                        }
                    }
                    "gece" => {
                        if track.duration_ms >= 185_000 {
                            score += 30;
                        }
                        for kw in [
                            "night", "dark", "moon", "gece", "noir", "ost", "soundtrack",
                            "synth", "wave", "after", "midnight", "shadow", "senfoni",
                        ] {
                            if text.contains(kw) {
                                score += 45;
                            }
                        }
                    }
                    "kesif" | "keşif" => {
                        let count = play_counts.get(&track.id).copied().unwrap_or(0);
                        if count == 0 {
                            score += 60;
                        } else if count <= 2 {
                            score += 30;
                        }
                    }
                    _ => {}
                }

                // Deterministic pseudo-random jitter mixed with time seed so repeated clicks vary
                let mut h = seed ^ ((idx as u64).wrapping_mul(0x517C_C1B7_2722_0A95));
                for b in track.id.bytes() {
                    h = h.wrapping_mul(1099511628211).wrapping_add(b as u64);
                }
                let jitter = (h % 50) as i64;
                (score + jitter, h, track)
            })
            .collect();

        scored.sort_by(|a, b| b.0.cmp(&a.0).then_with(|| a.1.cmp(&b.1)));
        scored
            .into_iter()
            .take(limit as usize)
            .map(|(_, _, t)| t)
            .collect()
    }
}

impl PlasmaWaveCore {
    fn provider_info(&self, p: &dyn MusicProvider) -> FfiProviderInfo {
        let caps = p.capabilities();
        let auth = p.auth_state();
        let auth_str = match auth {
            core_providers::AuthState::NotRequired => "not_required",
            core_providers::AuthState::SignedOut => "signed_out",
            core_providers::AuthState::SignedIn { .. } => "signed_in",
            core_providers::AuthState::Unsupported { .. } => "unsupported",
        };
        FfiProviderInfo {
            id: p.id().to_string(),
            display_name: p.display_name(),
            origin: match p.origin() {
                DataOrigin::Real => "real".into(),
                DataOrigin::PublicCatalog => "public_catalog".into(),
                DataOrigin::DevelopmentFixture => "development_fixture".into(),
            },
            auth_state: auth_str.into(),
            can_search: caps.is_available(Capability::CatalogSearch),
            can_full_playback: caps.is_available(Capability::FullPlayback),
            can_preview_playback: caps.is_available(Capability::PreviewPlayback),
            can_download: caps.is_available(Capability::AuthorizedOfflineDownloads),
            can_user_playlists: caps.is_available(Capability::UserPlaylists),
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAmbientOrb {
    pub cx: f32,
    pub cy: f32,
    pub radius: f32,
    pub color_argb: u32,
    pub alpha: f32,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAmbientRibbon {
    pub x0: f32,
    pub y0: f32,
    pub cx1: f32,
    pub cy1: f32,
    pub cx2: f32,
    pub cy2: f32,
    pub x1: f32,
    pub y1: f32,
    pub thickness: f32,
    pub color_argb: u32,
    pub alpha: f32,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAmbientRing {
    pub cx: f32,
    pub cy: f32,
    pub radius: f32,
    pub stroke_width: f32,
    pub color_argb: u32,
    pub alpha: f32,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAmbientBackdropFrame {
    pub orbs: Vec<FfiAmbientOrb>,
    pub ribbons: Vec<FfiAmbientRibbon>,
    pub rings: Vec<FfiAmbientRing>,
}

/// Pure-Rust, zero-texture ambient aurora & silk-ribbon motion engine.
#[uniffi::export]
pub fn compute_ambient_backdrop_frame(
    phase: f32,
    primary_argb: u32,
    secondary_argb: u32,
    background_argb: u32,
) -> FfiAmbientBackdropFrame {
    compute_ambient_backdrop_styled(
        "silk_aurora".into(),
        phase,
        primary_argb,
        secondary_argb,
        background_argb,
    )
}

/// Pure-Rust multi-style ambient backdrop engine supporting 6 distinct visual modes:
/// - "silk_aurora" (İpek Aurora)
/// - "nebula_orbs" (Nebula Küreleri)
/// - "ocean_waves" (Okyanus Dalgaları)
/// - "cyber_pulse" (Siber Halkalar)
/// - "starlight_drift" (Yıldız Tozu)
/// - "prism_beams" (Prizma Hüzmeleri)
#[uniffi::export]
pub fn compute_ambient_backdrop_styled(
    style: String,
    phase: f32,
    primary_argb: u32,
    secondary_argb: u32,
    background_argb: u32,
) -> FfiAmbientBackdropFrame {
    let wrapped = phase.rem_euclid(1.0);
    let tau = wrapped * std::f32::consts::TAU;
    let s1 = tau.sin();
    let c1 = tau.cos();
    let s2 = (tau * 2.0 + 0.85).sin();
    let c2 = (tau * 2.0 + 0.85).cos();
    let s3 = (tau * 3.0 + 1.7).sin();

    // Harmonious theme-derived tints
    let soft_primary = blend_argb(primary_argb, 0xFFFF_FFFF, 0.16);
    let deep_primary = blend_argb(primary_argb, background_argb, 0.35);
    let mid_accent = blend_argb(primary_argb, secondary_argb, 0.48);
    let bright_accent = blend_argb(secondary_argb, 0xFFFF_FFFF, 0.22);

    match style.as_str() {
        "nebula_orbs" => {
            let orbs = vec![
                FfiAmbientOrb {
                    cx: 0.75 + 0.14 * c1,
                    cy: 0.12 + 0.07 * s1,
                    radius: 0.82 + 0.06 * s2,
                    color_argb: soft_primary,
                    alpha: 0.26 + 0.04 * s1,
                },
                FfiAmbientOrb {
                    cx: 0.22 - 0.12 * s1,
                    cy: 0.26 + 0.08 * c2,
                    radius: 0.70 + 0.05 * c1,
                    color_argb: mid_accent,
                    alpha: 0.20 + 0.03 * c1,
                },
                FfiAmbientOrb {
                    cx: 0.80 - 0.15 * c2,
                    cy: 0.62 + 0.09 * s1,
                    radius: 0.75 + 0.07 * s1,
                    color_argb: deep_primary,
                    alpha: 0.22 + 0.03 * s2,
                },
                FfiAmbientOrb {
                    cx: 0.24 + 0.14 * s2,
                    cy: 0.88 - 0.06 * c1,
                    radius: 0.78 + 0.05 * c2,
                    color_argb: bright_accent,
                    alpha: 0.18 + 0.03 * c2,
                },
            ];
            FfiAmbientBackdropFrame {
                orbs,
                ribbons: Vec::new(),
                rings: Vec::new(),
            }
        }
        "ocean_waves" => {
            let orbs = vec![
                FfiAmbientOrb {
                    cx: 0.50 + 0.10 * s1,
                    cy: 0.04,
                    radius: 0.88,
                    color_argb: soft_primary,
                    alpha: 0.18,
                },
                FfiAmbientOrb {
                    cx: 0.50 - 0.10 * c1,
                    cy: 0.96,
                    radius: 0.82,
                    color_argb: mid_accent,
                    alpha: 0.16,
                },
            ];
            let ribbons = vec![
                // Top rolling wave 1
                FfiAmbientRibbon {
                    x0: -0.08,
                    y0: 0.07 + 0.025 * s1,
                    cx1: 0.30 + 0.05 * c1,
                    cy1: 0.01 - 0.03 * c1,
                    cx2: 0.68 - 0.05 * s1,
                    cy2: 0.14 + 0.03 * s2,
                    x1: 1.08,
                    y1: 0.06 - 0.02 * c1,
                    thickness: 0.10 + 0.015 * s1,
                    color_argb: soft_primary,
                    alpha: 0.20 + 0.03 * c1,
                },
                // Top rolling wave 2
                FfiAmbientRibbon {
                    x0: -0.08,
                    y0: 0.13 - 0.02 * c1,
                    cx1: 0.35 - 0.04 * s2,
                    cy1: 0.20 + 0.025 * s1,
                    cx2: 0.72 + 0.04 * c1,
                    cy2: 0.07 - 0.025 * c2,
                    x1: 1.08,
                    y1: 0.15 + 0.02 * s1,
                    thickness: 0.085 + 0.01 * c2,
                    color_argb: mid_accent,
                    alpha: 0.15 + 0.025 * s1,
                },
                // Bottom gentle undertow wave
                FfiAmbientRibbon {
                    x0: -0.08,
                    y0: 0.86 + 0.02 * c2,
                    cx1: 0.34 + 0.05 * s1,
                    cy1: 0.80 - 0.025 * c1,
                    cx2: 0.70 - 0.05 * c1,
                    cy2: 0.92 + 0.025 * s1,
                    x1: 1.08,
                    y1: 0.85 - 0.02 * s2,
                    thickness: 0.095,
                    color_argb: deep_primary,
                    alpha: 0.16,
                },
            ];
            FfiAmbientBackdropFrame {
                orbs,
                ribbons,
                rings: Vec::new(),
            }
        }
        "cyber_pulse" => {
            let center_x = 0.50 + 0.03 * s1;
            let center_y = 0.13 + 0.02 * c1;
            let orbs = vec![
                FfiAmbientOrb {
                    cx: center_x,
                    cy: center_y,
                    radius: 0.68 + 0.06 * s1,
                    color_argb: soft_primary,
                    alpha: 0.22 + 0.03 * s1,
                },
                FfiAmbientOrb {
                    cx: 0.78 - 0.08 * c1,
                    cy: 0.90 + 0.03 * s1,
                    radius: 0.65,
                    color_argb: mid_accent,
                    alpha: 0.16,
                },
            ];
            let mut rings = Vec::with_capacity(4);
            for i in 0..4 {
                let p = (wrapped + (i as f32) * 0.25).rem_euclid(1.0);
                let radius = 0.12 + p * 0.58;
                let fade = (1.0 - p) * (0.20 + 0.80 * (p * std::f32::consts::PI).sin());
                rings.push(FfiAmbientRing {
                    cx: center_x,
                    cy: center_y,
                    radius,
                    stroke_width: 0.005 + (1.0 - p) * 0.004,
                    color_argb: if i % 2 == 0 { soft_primary } else { bright_accent },
                    alpha: (0.24 * fade).clamp(0.01, 0.26),
                });
            }
            FfiAmbientBackdropFrame {
                orbs,
                ribbons: Vec::new(),
                rings,
            }
        }
        "starlight_drift" => {
            let orbs = vec![
                FfiAmbientOrb {
                    cx: 0.68 + 0.08 * c1,
                    cy: 0.10 + 0.04 * s1,
                    radius: 0.74,
                    color_argb: soft_primary,
                    alpha: 0.19,
                },
                FfiAmbientOrb {
                    cx: 0.25 - 0.06 * s1,
                    cy: 0.82 + 0.05 * c1,
                    radius: 0.68,
                    color_argb: mid_accent,
                    alpha: 0.15,
                },
            ];
            let ribbons = vec![FfiAmbientRibbon {
                x0: 0.15 + 0.04 * s1,
                y0: -0.03,
                cx1: 0.42 - 0.05 * c1,
                cy1: 0.14 + 0.03 * s2,
                cx2: 0.74 + 0.04 * s1,
                cy2: 0.03 - 0.03 * c1,
                x1: 1.06,
                y1: 0.16 + 0.02 * c2,
                thickness: 0.09,
                color_argb: soft_primary,
                alpha: 0.15,
            }];
            let seeds: [(f32, f32, f32, f32); 10] = [
                (0.16, 0.08, 0.018, 0.0),
                (0.84, 0.07, 0.024, 0.7),
                (0.62, 0.16, 0.015, 1.4),
                (0.28, 0.22, 0.021, 2.1),
                (0.88, 0.27, 0.016, 2.8),
                (0.12, 0.44, 0.022, 3.5),
                (0.76, 0.54, 0.019, 4.2),
                (0.34, 0.68, 0.016, 4.9),
                (0.84, 0.80, 0.023, 5.5),
                (0.20, 0.86, 0.018, 6.0),
            ];
            let rings = seeds
                .iter()
                .enumerate()
                .map(|(idx, &(bx, by, rad, offset))| {
                    let twinkle = 0.5 + 0.5 * (tau * 2.0 + offset).sin();
                    let dx = 0.03 * (tau + offset).cos();
                    let dy = 0.025 * (tau + offset * 1.3).sin();
                    FfiAmbientRing {
                        cx: bx + dx,
                        cy: by + dy,
                        radius: rad * (0.85 + 0.30 * twinkle),
                        stroke_width: 0.0, // Filled glowing starlight bokeh particle
                        color_argb: if idx % 2 == 0 { bright_accent } else { soft_primary },
                        alpha: 0.12 + 0.22 * twinkle,
                    }
                })
                .collect();
            FfiAmbientBackdropFrame {
                orbs,
                ribbons,
                rings,
            }
        }
        "prism_beams" => {
            let orbs = vec![
                FfiAmbientOrb {
                    cx: 0.82 + 0.06 * c1,
                    cy: 0.04,
                    radius: 0.76,
                    color_argb: soft_primary,
                    alpha: 0.21,
                },
                FfiAmbientOrb {
                    cx: 0.18 - 0.06 * s1,
                    cy: 0.06,
                    radius: 0.68,
                    color_argb: mid_accent,
                    alpha: 0.17,
                },
            ];
            let ribbons = vec![
                // Diagonal prism shaft 1 from top-right
                FfiAmbientRibbon {
                    x0: 0.96,
                    y0: -0.05,
                    cx1: 0.72 + 0.05 * s1,
                    cy1: 0.12,
                    cx2: 0.45 + 0.06 * c1,
                    cy2: 0.24,
                    x1: 0.08 + 0.05 * s2,
                    y1: 0.38,
                    thickness: 0.12 + 0.02 * s1,
                    color_argb: soft_primary,
                    alpha: 0.17 + 0.03 * c1,
                },
                // Diagonal prism shaft 2 from top-center
                FfiAmbientRibbon {
                    x0: 0.64 + 0.04 * c1,
                    y0: -0.05,
                    cx1: 0.52 - 0.04 * s1,
                    cy1: 0.10,
                    cx2: 0.36 + 0.05 * c2,
                    cy2: 0.20,
                    x1: -0.04,
                    y1: 0.28 + 0.03 * s1,
                    thickness: 0.085 + 0.015 * c2,
                    color_argb: bright_accent,
                    alpha: 0.13 + 0.02 * s3,
                },
                // Counter beam from top-left
                FfiAmbientRibbon {
                    x0: 0.04,
                    y0: -0.04,
                    cx1: 0.32 + 0.04 * c1,
                    cy1: 0.09,
                    cx2: 0.64 - 0.04 * s1,
                    cy2: 0.18,
                    x1: 1.04,
                    y1: 0.27 + 0.02 * c1,
                    thickness: 0.075,
                    color_argb: mid_accent,
                    alpha: 0.12,
                },
            ];
            FfiAmbientBackdropFrame {
                orbs,
                ribbons,
                rings: Vec::new(),
            }
        }
        _ => {
            // Default: "silk_aurora" (İpek Aurora)
            let orbs = vec![
                FfiAmbientOrb {
                    cx: 0.72 + 0.08 * c1,
                    cy: 0.06 + 0.04 * s1,
                    radius: 0.78 + 0.05 * s2,
                    color_argb: soft_primary,
                    alpha: 0.22 + 0.03 * s1,
                },
                FfiAmbientOrb {
                    cx: 0.76 - 0.10 * s1,
                    cy: 0.94 + 0.04 * c1,
                    radius: 0.74 + 0.06 * c2,
                    color_argb: mid_accent,
                    alpha: 0.19 + 0.03 * c1,
                },
                FfiAmbientOrb {
                    cx: 0.10 + 0.07 * s2,
                    cy: 0.48 + 0.06 * c1,
                    radius: 0.62 + 0.04 * s1,
                    color_argb: deep_primary,
                    alpha: 0.13 + 0.02 * s2,
                },
            ];

            let ribbons = vec![
                FfiAmbientRibbon {
                    x0: 0.22 + 0.05 * c1,
                    y0: -0.04,
                    cx1: 0.44 + 0.06 * s1,
                    cy1: 0.15 + 0.03 * c1,
                    cx2: 0.68 - 0.05 * c2,
                    cy2: 0.02 + 0.04 * s1,
                    x1: 1.08,
                    y1: 0.13 + 0.03 * c1,
                    thickness: 0.11 + 0.015 * s1,
                    color_argb: soft_primary,
                    alpha: 0.18 + 0.03 * c1,
                },
                FfiAmbientRibbon {
                    x0: 0.34 - 0.04 * s1,
                    y0: 0.01,
                    cx1: 0.56 + 0.05 * c1,
                    cy1: 0.19 - 0.03 * s1,
                    cx2: 0.78 + 0.04 * s2,
                    cy2: 0.06 + 0.03 * c2,
                    x1: 1.12,
                    y1: 0.20 - 0.02 * s1,
                    thickness: 0.075 + 0.012 * c2,
                    color_argb: mid_accent,
                    alpha: 0.12 + 0.025 * s1,
                },
            ];

            FfiAmbientBackdropFrame {
                orbs,
                ribbons,
                rings: Vec::new(),
            }
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiAdaptiveTextPalette {
    pub on_background_argb: u32,
    pub on_background_secondary_argb: u32,
    pub on_card_argb: u32,
    pub on_card_secondary_argb: u32,
    pub on_accent_argb: u32,
    pub is_dark_background: bool,
}

use core_themes::{argb_to_hex, contrast_ratio, relative_luminance};

fn pick_foreground_pair(surface_argb: u32, primary_argb: u32) -> (u32, u32, bool) {
    let is_dark = relative_luminance(surface_argb) < 0.34;
    if is_dark {
        // Subtle 6% theme tint on pure crisp white so text pops against dark/ambient surfaces
        let tinted_white = blend_argb(0xFFFF_FFFF, primary_argb, 0.06);
        let primary_text = if contrast_ratio(tinted_white, surface_argb) >= 7.0 {
            tinted_white
        } else {
            0xFFF8_FAFC
        };
        let mut secondary = blend_argb(0xFFCB_D5E1, primary_argb, 0.14);
        if contrast_ratio(secondary, surface_argb) < 4.5 {
            secondary = 0xFFE2_E8F0;
        }
        (primary_text, secondary, true)
    } else {
        let tinted_ink = blend_argb(0xFF11_1827, primary_argb, 0.08);
        let primary_text = if contrast_ratio(tinted_ink, surface_argb) >= 7.0 {
            tinted_ink
        } else {
            0xFF0F_172A
        };
        let mut secondary = blend_argb(0xFF47_5569, primary_argb, 0.12);
        if contrast_ratio(secondary, surface_argb) < 4.5 {
            secondary = 0xFF33_4155;
        }
        (primary_text, secondary, false)
    }
}

/// Appearance mode of a custom theme.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiThemeAppearance {
    Dark,
    Amoled,
    Light,
}

impl From<FfiThemeAppearance> for core_themes::ThemeAppearance {
    fn from(a: FfiThemeAppearance) -> Self {
        match a {
            FfiThemeAppearance::Dark => Self::Dark,
            FfiThemeAppearance::Amoled => Self::Amoled,
            FfiThemeAppearance::Light => Self::Light,
        }
    }
}

/// Accent/background color harmony scheme of a custom theme.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiThemeHarmony {
    Monochrome,
    Analogous,
    Complementary,
    Split,
    Neutral,
}

impl From<FfiThemeHarmony> for core_themes::ThemeHarmony {
    fn from(h: FfiThemeHarmony) -> Self {
        match h {
            FfiThemeHarmony::Monochrome => Self::Monochrome,
            FfiThemeHarmony::Analogous => Self::Analogous,
            FfiThemeHarmony::Complementary => Self::Complementary,
            FfiThemeHarmony::Split => Self::Split,
            FfiThemeHarmony::Neutral => Self::Neutral,
        }
    }
}

impl From<core_themes::ThemeHarmony> for FfiThemeHarmony {
    fn from(h: core_themes::ThemeHarmony) -> Self {
        match h {
            core_themes::ThemeHarmony::Monochrome => Self::Monochrome,
            core_themes::ThemeHarmony::Analogous => Self::Analogous,
            core_themes::ThemeHarmony::Complementary => Self::Complementary,
            core_themes::ThemeHarmony::Split => Self::Split,
            core_themes::ThemeHarmony::Neutral => Self::Neutral,
        }
    }
}

/// A random custom theme plus the harmony scheme it was built with.
#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiRandomCustomTheme {
    pub spec: FfiCustomThemeSpec,
    pub harmony: FfiThemeHarmony,
}

/// Generates a varied, contrast-aware random custom theme in Rust for the
/// given appearance. `harmony: None` lets Rust pick a scheme (returned).
#[uniffi::export]
pub fn generate_random_custom_theme(
    appearance: FfiThemeAppearance,
    harmony: Option<FfiThemeHarmony>,
) -> FfiRandomCustomTheme {
    let (spec, used) =
        core_themes::generate_random_custom_theme_for(appearance.into(), harmony.map(Into::into));
    FfiRandomCustomTheme {
        spec: spec.into(),
        harmony: used.into(),
    }
}

/// Derived background/card/text colors for the custom theme editor.
#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiThemeSurfaces {
    pub background_hex: String,
    pub card_hex: String,
    pub text_hex: String,
}

/// Derives editor surfaces from an accent color, appearance, harmony scheme
/// and the editor's intensity/depth/contrast sliders (`0.0..=1.0`).
#[uniffi::export]
pub fn derive_custom_theme_surfaces(
    accent_argb: u32,
    appearance: FfiThemeAppearance,
    harmony: FfiThemeHarmony,
    intensity: f32,
    depth: f32,
    contrast: f32,
) -> FfiThemeSurfaces {
    let s = core_themes::derive_theme_surfaces(
        accent_argb,
        appearance.into(),
        harmony.into(),
        intensity,
        depth,
        contrast,
    );
    FfiThemeSurfaces {
        background_hex: s.background_hex,
        card_hex: s.card_hex,
        text_hex: s.text_hex,
    }
}

/// Pure-Rust WCAG 2.1 contrast-aware foreground text palette engine.
/// Automatically adapts primary/secondary text and icon colors to the effective
/// background (including ambient aurora glow lift) and card surfaces.
#[uniffi::export]
pub fn compute_adaptive_text_palette(
    background_argb: u32,
    card_argb: u32,
    primary_argb: u32,
    ambient_enabled: bool,
) -> FfiAdaptiveTextPalette {
    let effective_bg = if ambient_enabled {
        blend_argb(background_argb, primary_argb, 0.14)
    } else {
        background_argb
    };
    let (on_bg, on_bg_sec, is_dark) = pick_foreground_pair(effective_bg, primary_argb);
    let (on_card, on_card_sec, _) = pick_foreground_pair(card_argb, primary_argb);
    let on_accent = if contrast_ratio(0xFFFF_FFFF, primary_argb) >= contrast_ratio(0xFF14_171A, primary_argb) {
        0xFFFF_FFFF
    } else {
        0xFF14_171A
    };

    FfiAdaptiveTextPalette {
        on_background_argb: on_bg,
        on_background_secondary_argb: on_bg_sec,
        on_card_argb: on_card,
        on_card_secondary_argb: on_card_sec,
        on_accent_argb: on_accent,
        is_dark_background: is_dark,
    }
}

/// Component colours a theme file does not name, derived from its accent and surfaces.
#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiComponentColors {
    pub readable_accent_argb: u32,
    pub selected_container_argb: u32,
    pub on_selected_container_argb: u32,
    pub negative_argb: u32,
    pub on_negative_argb: u32,
    pub negative_container_argb: u32,
    pub on_negative_container_argb: u32,
    pub positive_argb: u32,
    pub warning_argb: u32,
    pub divider_argb: u32,
    pub control_outline_argb: u32,
}

#[uniffi::export]
pub fn compute_component_colors(
    background_argb: u32,
    card_argb: u32,
    accent_argb: u32,
) -> FfiComponentColors {
    let c = core_themes::component_colors(background_argb, card_argb, accent_argb);
    FfiComponentColors {
        readable_accent_argb: c.readable_accent_argb,
        selected_container_argb: c.selected_container_argb,
        on_selected_container_argb: c.on_selected_container_argb,
        negative_argb: c.negative_argb,
        on_negative_argb: c.on_negative_argb,
        negative_container_argb: c.negative_container_argb,
        on_negative_container_argb: c.on_negative_container_argb,
        positive_argb: c.positive_argb,
        warning_argb: c.warning_argb,
        divider_argb: c.divider_argb,
        control_outline_argb: c.control_outline_argb,
    }
}

/// Mini player colours: the theme card with a hint of the cover, and a progress/icon accent
/// that stays visible on it.
#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiMiniPlayerColors {
    pub container_argb: u32,
    pub accent_argb: u32,
}

#[uniffi::export]
pub fn mini_player_colors(
    card_argb: u32,
    artwork_top_argb: u32,
    artwork_accent_argb: u32,
) -> FfiMiniPlayerColors {
    let c = core_themes::mini_player_colors(card_argb, artwork_top_argb, artwork_accent_argb);
    FfiMiniPlayerColors {
        container_argb: c.container_argb,
        accent_argb: c.accent_argb,
    }
}

/// Opaque colours of the Flow wheel for the active theme.
#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiFlowWheelColors {
    pub mood_argb: u32,
    pub genre_argb: u32,
    pub scrim_argb: u32,
}

#[uniffi::export]
pub fn flow_wheel_colors(accent_argb: u32) -> FfiFlowWheelColors {
    let colors = core_themes::flow_wheel_colors(accent_argb);
    FfiFlowWheelColors {
        mood_argb: colors.mood_argb,
        genre_argb: colors.genre_argb,
        scrim_argb: colors.scrim_argb,
    }
}

/// Colors extracted from an artwork bitmap (opaque ARGB).
#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiExtractedArtworkColors {
    pub dominant_argb: u32,
    pub accent_argb: u32,
    pub secondary_argb: u32,
    pub background_top_argb: u32,
    pub background_bottom_argb: u32,
}

/// Pure-Rust artwork color extraction (quantization + soft palette mapping).
/// `pixels` is a row-major ARGB bitmap of `width * height`; invalid input
/// yields a neutral fallback instead of an error. Called once per artwork.
#[uniffi::export]
pub fn extract_artwork_colors(
    pixels: Vec<u32>,
    width: u32,
    height: u32,
    calm_mode: bool,
) -> FfiExtractedArtworkColors {
    let colors = core_themes::extract_artwork_colors(&pixels, width, height, calm_mode);
    FfiExtractedArtworkColors {
        dominant_argb: colors.dominant_argb,
        accent_argb: colors.accent_argb,
        secondary_argb: colors.secondary_argb,
        background_top_argb: colors.background_top_argb,
        background_bottom_argb: colors.background_bottom_argb,
    }
}

/// Returns a `size`x`size` rendition of a Deezer CDN artwork URL for large
/// surfaces such as the system media controls. Non-Deezer URLs pass through.
#[uniffi::export]
pub fn upscale_artwork_url(url: String, size: u32) -> String {
    provider_deezer::artwork::upscale_artwork_url(&url, size)
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiNowPlayingGlassPalette {
    pub base_backdrop_argb: u32,
    pub beam_primary_argb: u32,
    pub beam_secondary_argb: u32,
    pub beam_intensity: f32,
    pub veil_top_argb: u32,
    pub veil_mid_argb: u32,
    pub veil_bottom_argb: u32,
    pub glass_surface_argb: u32,
    pub glass_surface_active_argb: u32,
    pub glass_border_argb: u32,
    pub text_primary_argb: u32,
    pub text_secondary_argb: u32,
}

fn with_alpha(rgb: u32, alpha: f32) -> u32 {
    let a = (alpha.clamp(0.0, 1.0) * 255.0).round().clamp(0.0, 255.0) as u32;
    (a << 24) | (rgb & 0x00FF_FFFF)
}

/// Pure-Rust translucent Now Playing glass & ambient light-beam palette engine.
/// Called once per track/theme change (zero per-frame FFI overhead).
#[uniffi::export]
pub fn compute_now_playing_glass_palette(
    top_argb: u32,
    bottom_argb: u32,
    accent_argb: u32,
    secondary_argb: u32,
    theme_bg_argb: u32,
    ambient_enabled: bool,
) -> FfiNowPlayingGlassPalette {
    // Perceptual (OKLCH) mapping: chroma and lightness follow the artwork
    // instead of being forced into a fixed saturated/dark band, so pale
    // covers stay pastel and different covers keep distinct backdrops.
    let top = argb_to_oklch(top_argb);
    let acc = argb_to_oklch(accent_argb);
    let sec = argb_to_oklch(secondary_argb);
    const NEUTRAL: f32 = 0.025;

    let base_l = if ambient_enabled {
        (top.l * 0.85).clamp(0.17, 0.30)
    } else {
        (top.l * 0.92).clamp(0.19, 0.33)
    };
    let tuned_base = oklch_to_argb(Oklch {
        l: base_l,
        c: top.c * 0.9,
        h: top.h,
    });
    let base_backdrop_argb = blend_argb(tuned_base, theme_bg_argb, 0.12);

    let is_monochrome = acc.c < NEUTRAL && top.c < NEUTRAL && sec.c < NEUTRAL;
    let (beam_primary_argb, beam_secondary_argb) = if is_monochrome {
        // Softly tinted silver light, following the artwork's faint hue.
        (
            oklch_to_argb(Oklch {
                l: 0.86,
                c: acc.c.min(0.015),
                h: acc.h,
            }),
            oklch_to_argb(Oklch {
                l: 0.64,
                c: top.c.min(0.02),
                h: top.h,
            }),
        )
    } else {
        let primary_src = if acc.c >= NEUTRAL { acc } else { top };
        let primary = Oklch {
            l: primary_src.l.clamp(0.66, 0.80),
            c: primary_src.c.clamp(0.03, 0.17),
            h: primary_src.h,
        };
        let secondary = if sec.c >= NEUTRAL && hue_distance(primary.h, sec.h) >= 25.0 {
            Oklch {
                l: sec.l.clamp(0.60, 0.72),
                c: sec.c.clamp(0.03, 0.16),
                h: sec.h,
            }
        } else if top.c >= NEUTRAL && hue_distance(primary.h, top.h) >= 20.0 {
            Oklch {
                l: 0.64,
                c: (top.c * 1.6).clamp(0.03, 0.15),
                h: top.h,
            }
        } else {
            Oklch {
                l: 0.64,
                c: primary.c * 0.9,
                h: (primary.h + 35.0).rem_euclid(360.0),
            }
        };
        (oklch_to_argb(primary), oklch_to_argb(secondary))
    };

    let beam_intensity = if ambient_enabled { 1.55 } else { 0.0 };

    let mid_tint = blend_argb(top_argb, bottom_argb, 0.45);
    let bottom_tint = blend_argb(bottom_argb, base_backdrop_argb, 0.35);
    let (veil_top_argb, veil_mid_argb, veil_bottom_argb) = if ambient_enabled {
        (
            with_alpha(top_argb, 0.26),
            with_alpha(mid_tint, 0.14),
            with_alpha(bottom_tint, 0.40),
        )
    } else {
        (
            with_alpha(top_argb, 0.92),
            with_alpha(mid_tint, 0.88),
            with_alpha(bottom_tint, 0.96),
        )
    };

    let glass_tint = blend_argb(0xFF0E_1318, top_argb, 0.24);
    let glass_surface_argb = with_alpha(glass_tint, 0.38);
    let active_tint = blend_argb(accent_argb, 0xFFFF_FFFF, 0.14);
    let glass_surface_active_argb = with_alpha(active_tint, 0.30);
    let rim_tint = blend_argb(0xFFFF_FFFF, beam_primary_argb, 0.32);
    let glass_border_argb = with_alpha(rim_tint, 0.20);

    let worst_case_bg = if ambient_enabled {
        blend_argb(base_backdrop_argb, beam_primary_argb, 0.28)
    } else {
        blend_argb(base_backdrop_argb, top_argb, 0.75)
    };
    let (mut text_primary_argb, mut text_secondary_argb, _) =
        pick_foreground_pair(worst_case_bg, beam_primary_argb);
    if contrast_ratio(text_primary_argb, worst_case_bg) < 7.0 {
        text_primary_argb = 0xFFFF_FFFF;
    }
    if contrast_ratio(text_secondary_argb, worst_case_bg) < 4.5 {
        text_secondary_argb = 0xFFE2_E8F0;
    }

    FfiNowPlayingGlassPalette {
        base_backdrop_argb,
        beam_primary_argb,
        beam_secondary_argb,
        beam_intensity,
        veil_top_argb,
        veil_mid_argb,
        veil_bottom_argb,
        glass_surface_argb,
        glass_surface_active_argb,
        glass_border_argb,
        text_primary_argb,
        text_secondary_argb,
    }
}

/// Minimum contrast between the accent and the theme background/card surfaces.
const ALBUM_THEME_ACCENT_MIN_CONTRAST: f32 = 3.0;

/// Composites a translucent ARGB color over an opaque surface.
fn composite_over(surface_argb: u32, overlay_argb: u32) -> u32 {
    let alpha = ((overlay_argb >> 24) & 0xFF) as f32 / 255.0;
    blend_argb(
        surface_argb | 0xFF00_0000,
        overlay_argb | 0xFF00_0000,
        alpha,
    )
}

/// Moves the accent's OKLCH lightness away from the surfaces until it reaches
/// [`ALBUM_THEME_ACCENT_MIN_CONTRAST`] against both, keeping hue and chroma.
fn readable_accent(accent_argb: u32, background_argb: u32, card_argb: u32) -> u32 {
    let min_contrast =
        |argb: u32| contrast_ratio(argb, background_argb).min(contrast_ratio(argb, card_argb));
    if min_contrast(accent_argb) >= ALBUM_THEME_ACCENT_MIN_CONTRAST {
        return accent_argb | 0xFF00_0000;
    }
    let base = argb_to_oklch(accent_argb);
    let lighten = relative_luminance(background_argb) < 0.34;
    let mut best = accent_argb | 0xFF00_0000;
    let mut best_contrast = min_contrast(best);
    for step in 1..=12 {
        let delta = step as f32 * 0.05;
        let l = if lighten {
            base.l + delta
        } else {
            base.l - delta
        }
        .clamp(0.0, 1.0);
        let candidate = oklch_to_argb(Oklch { l, ..base }) | 0xFF00_0000;
        let contrast = min_contrast(candidate);
        if contrast > best_contrast {
            best = candidate;
            best_contrast = contrast;
        }
        if contrast >= ALBUM_THEME_ACCENT_MIN_CONTRAST {
            break;
        }
    }
    best
}

/// Turns the Now Playing artwork palette into a saveable custom theme named
/// `name`. Inputs are the same artwork colors the Now Playing screen uses, so
/// the theme matches what the user sees: the veil-tinted backdrop becomes the
/// background, the glass surface the card color, and accent/text are made
/// readable on both.
#[uniffi::export]
pub fn custom_theme_from_artwork(
    name: String,
    top_argb: u32,
    bottom_argb: u32,
    accent_argb: u32,
    secondary_argb: u32,
    theme_bg_argb: u32,
    ambient_enabled: bool,
) -> FfiCustomThemeSpec {
    let palette = compute_now_playing_glass_palette(
        top_argb,
        bottom_argb,
        accent_argb,
        secondary_argb,
        theme_bg_argb,
        ambient_enabled,
    );
    let background = composite_over(palette.base_backdrop_argb, palette.veil_mid_argb);
    let card = composite_over(background, palette.glass_surface_argb);
    let accent = readable_accent(accent_argb, background, card);
    let (text, _, _) = pick_foreground_pair(background, accent);
    let trimmed = core_themes::truncate_utf8_bytes(name.trim(), 64).trim();
    FfiCustomThemeSpec {
        id: format!("{}{:x}", core_themes::ALBUM_THEME_ID_PREFIX, now_epoch_ms()),
        name: if trimmed.is_empty() {
            "Albüm Teması".to_string()
        } else {
            trimmed.to_string()
        },
        background_hex: argb_to_hex(background),
        card_hex: argb_to_hex(card),
        accent_hex: argb_to_hex(accent),
        text_hex: argb_to_hex(text),
    }
}

/// Result cap of each artist/album/playlist section in the search overview.
const OVERVIEW_SECTION_LIMIT: u32 = 10;
/// Tracks shown in the search overview.
const OVERVIEW_TRACK_LIMIT: usize = 4;

/// Items of a search branch, or empty (with a warning) when it failed. The
/// query text is never logged.
fn page_or_empty<T>(result: DomainResult<core_domain::Page<T>>, branch: &str) -> Vec<T> {
    match result {
        Ok(page) => page.items,
        Err(e) => {
            log::warn!("{branch} branch failed: {e}");
            Vec::new()
        }
    }
}

fn tracks_or_empty(result: DomainResult<Vec<Track>>, branch: &str) -> Vec<Track> {
    result.unwrap_or_else(|e| {
        log::warn!("{branch} branch failed: {e}");
        Vec::new()
    })
}

fn extract_numeric_id(input: &str) -> Option<String> {
    let trimmed = input.trim();
    if trimmed.is_empty() {
        return None;
    }
    // If input is purely digits
    if trimmed.chars().all(|c| c.is_ascii_digit()) {
        return Some(trimmed.to_string());
    }
    // If it contains /profile/ or /user/
    for pattern in ["/profile/", "/user/"] {
        if let Some(pos) = trimmed.find(pattern) {
            let after = &trimmed[pos + pattern.len()..];
            let digits: String = after.chars().take_while(|c| c.is_ascii_digit()).collect();
            if !digits.is_empty() {
                return Some(digits);
            }
        }
    }
    // Fallback: take continuous digits if length >= 1
    let digits: String = trimmed.chars().filter(|c| c.is_ascii_digit()).collect();
    if !digits.is_empty() {
        Some(digits)
    } else {
        None
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn classify_local_media_maps_download_folder() {
        assert_eq!(
            classify_local_media(Some("Music/KawaiiDeezer/".into()), None),
            FfiLocalMediaSource::AppDownload
        );
        assert_eq!(
            classify_local_media(Some("Music/".into()), Some("A [Live].mp3".into())),
            FfiLocalMediaSource::Device
        );
    }

    #[test]
    fn album_theme_is_named_and_readable() {
        let spec = custom_theme_from_artwork(
            "  Veridis Quo ".into(),
            0xFF2A_1F4D,
            0xFF0B_0A14,
            0xFF3A_2E6E,
            0xFFC0_6040,
            0xFF14_1224,
            false,
        );
        assert_eq!(spec.name, "Veridis Quo");
        assert!(spec.id.starts_with(core_themes::ALBUM_THEME_ID_PREFIX));
        let parse = |hex: &str| 0xFF00_0000 | u32::from_str_radix(&hex[1..], 16).unwrap();
        let bg = parse(&spec.background_hex);
        let card = parse(&spec.card_hex);
        let accent = parse(&spec.accent_hex);
        let text = parse(&spec.text_hex);
        assert!(contrast_ratio(text, bg) >= 4.5);
        assert!(contrast_ratio(accent, bg) >= ALBUM_THEME_ACCENT_MIN_CONTRAST);
        assert!(contrast_ratio(accent, card) >= ALBUM_THEME_ACCENT_MIN_CONTRAST);

        let unnamed = custom_theme_from_artwork(" ".into(), 0, 0, 0, 0, 0xFF14_1224, true);
        assert_eq!(unnamed.name, "Albüm Teması");
    }

    #[test]
    fn core_initialization_and_basic_flows() {
        let dir = tempfile::tempdir().unwrap();
        let core = PlasmaWaveCore::new(dir.path().to_string_lossy().into()).unwrap();
        assert!(core.get_version().contains("Kawaii Deezer"));

        let providers = core.get_providers();
        assert_eq!(providers.len(), 3);

        let current_theme = core.get_current_theme();
        assert_eq!(current_theme.id, "org.kde.breeze-dark");

        let mods = core.list_mods();
        assert!(!mods.is_empty());

        let actions = core.get_custom_track_actions();
        assert_eq!(actions.len(), 1);

        let action_res = core
            .execute_track_mod_action(actions[0].id.clone(), "local:test_track".into())
            .unwrap();
        assert!(action_res.contains("Estimated Tempo"));

        assert_eq!(extract_numeric_id("5"), Some("5".into()));
        assert_eq!(
            extract_numeric_id("https://www.deezer.com/profile/123456"),
            Some("123456".into())
        );
        assert_eq!(
            extract_numeric_id("https://www.deezer.com/en/profile/789"),
            Some("789".into())
        );
        assert_eq!(extract_numeric_id("deezer.com/user/42"), Some("42".into()));

        let track = FfiTrack {
            id: "deezer:3135556".into(),
            provider: "deezer".into(),
            title: "Harder, Better, Faster, Stronger".into(),
            artist: "Daft Punk".into(),
            album: "Discovery".into(),
            duration_ms: 224_000,
            artwork_url: None,
            playback_uri: Some("https://example.invalid/audio.mp3".into()),
            is_preview: true,
            origin: "public_catalog".into(),
        };

        let cap = core.get_track_download_capability(track.id.clone());
        assert!(cap.is_available);
        assert!(cap.unavailable_reason.is_none());

        // Custom accent color roundtrip & reset
        let updated_theme = core.set_custom_accent_color(Some("ff4081".into())).unwrap();
        assert_eq!(updated_theme.accent_color, "#FF4081");
        assert_eq!(core.get_current_theme().accent_color, "#FF4081");
        assert!(core.set_custom_accent_color(Some("not-a-color".into())).is_err());
        let reset_theme = core.set_custom_accent_color(None).unwrap();
        assert_eq!(reset_theme.accent_color.to_uppercase(), "#3DAEE9");

        // Custom theme creation & persistence
        let saved_custom = core
            .save_user_custom_theme(FfiCustomThemeSpec {
                id: "org.custom.user.test1".into(),
                name: "Test Custom Theme".into(),
                background_hex: "#120924".into(),
                card_hex: "#231442".into(),
                accent_hex: "#E066FF".into(),
                text_hex: "#F8F2FF".into(),
            })
            .unwrap();
        assert_eq!(saved_custom.id, "org.custom.user.test1");
        assert_eq!(core.list_user_custom_themes().unwrap().len(), 1);

        // Stats, history, resume & export
        core.record_track_play(track.clone(), true, true, 1_700_000_000_000)
            .unwrap();
        let total = core
            .record_listening_tick(track.clone(), 65_000, true, 1_700_000_065_000)
            .unwrap();
        assert_eq!(total, 65_000);
        assert_eq!(core.format_duration_tr(total), "1 dk 5 sn");

        let quick_artists = core.get_quick_artists(5, vec![]).unwrap();
        assert_eq!(quick_artists.len(), 1);
        assert_eq!(quick_artists[0].artist, "Daft Punk");

        let mix = core.generate_mood_mix("enerjik".into(), 5, vec![track.clone()]);
        assert_eq!(mix.len(), 1);

        let exported = core.build_user_data_export_json(1_700_000_100_000).unwrap();
        assert!(exported.contains("Daft Punk"));

        // Home Layout (SQLite-backed Rust customization)
        let catalog = core.get_home_widget_catalog();
        assert!(catalog.iter().any(|c| c.kind == "widget_recent_tracks"));
        let layout = core.get_home_layout().unwrap();
        assert!(!layout.is_empty());
        let added = core
            .add_home_widget("widget_listening_summary".into(), Some(0))
            .unwrap();
        assert_eq!(added[0].kind, "widget_listening_summary");
        let added_id = added[0].instance_id.clone();
        let patched = core
            .customize_home_widget(
                added_id.clone(),
                FfiHomeWidgetPatch {
                    enabled: None,
                    size: Some(FfiHomeWidgetSize::Expanded),
                    style: Some(FfiHomeWidgetStyle::Minimal),
                    max_items: None,
                    show_subtitle: Some(false),
                    clear_custom_title: false,
                    custom_title: Some("Özetim".into()),
                    clear_accent_hex: false,
                    accent_hex: Some("#3DAEE9".into()),
                },
            )
            .unwrap();
        assert_eq!(patched[0].custom_title.as_deref(), Some("Özetim"));
        let reloaded = core.get_home_layout().unwrap();
        assert_eq!(reloaded[0].instance_id, added_id);
        let reset = core.reset_home_layout().unwrap();
        assert!(reset.iter().all(|i| i.instance_id != added_id));

        // Library layout, playlist appearance and recent playlists
        assert_eq!(core.get_library_widget_catalog().len(), 10);
        let lib = core.get_library_layout(false, true).unwrap();
        assert_eq!(lib.len(), 5);
        let lib = core
            .add_library_widget("lib_summary".into(), Some(0))
            .unwrap();
        assert_eq!(lib[0].kind, "lib_summary");
        assert_eq!(
            core.get_library_layout(true, true).unwrap()[0].kind,
            "lib_summary"
        );
        let appearances = core
            .set_playlist_appearance(FfiPlaylistAppearance {
                playlist_id: "deezer:1".into(),
                form: FfiPlaylistCardForm::Rectangle,
                style: Some("OUTLINED".into()),
                custom_cover_file: None,
            })
            .unwrap();
        assert_eq!(appearances.len(), 1);
        assert_eq!(core.get_playlist_appearances().unwrap().len(), 1);
        assert_eq!(
            core.normalize_playlist_title("  Yaz  ".into()).unwrap(),
            "Yaz"
        );
        assert!(core.normalize_playlist_title("   ".into()).is_err());
        core.record_playlist_open("deezer:1".into(), "Yaz".into(), None)
            .unwrap();
        assert_eq!(
            core.get_recent_playlists(10).unwrap()[0].playlist_id,
            "deezer:1"
        );
    }

    #[test]
    fn test_now_playing_glass_palette_translucency_and_contrast() {
        let palette = compute_now_playing_glass_palette(
            0xFF16_2B26,
            0xFF0B_1614,
            0xFF7A_B3A8,
            0xFFD8_B48A,
            0xFF10_171D,
            true,
        );
        assert_eq!(palette.base_backdrop_argb >> 24, 0xFF);
        assert!((palette.veil_top_argb >> 24) < 0x60);
        assert!((palette.veil_mid_argb >> 24) < (palette.veil_top_argb >> 24));
        assert!((palette.veil_bottom_argb >> 24) < 0x80);
        assert!(palette.beam_intensity > 1.2);

        let effective_bg = blend_argb(palette.base_backdrop_argb, palette.beam_primary_argb, 0.28);
        assert!(contrast_ratio(palette.text_primary_argb, effective_bg) >= 7.0);
        assert!(contrast_ratio(palette.text_secondary_argb, effective_bg) >= 4.5);

        let disabled = compute_now_playing_glass_palette(
            0xFF18_1818,
            0xFF10_1010,
            0xFFE0_E0E0,
            0xFF80_8080,
            0xFF12_1212,
            false,
        );
        assert_eq!(disabled.beam_intensity, 0.0);
        assert!((disabled.veil_top_argb >> 24) > 0xDF);
    }

    /// Scripted gw transport: returns one canned response per call.
    struct FakeTransport {
        responses: Mutex<Vec<Result<String, FfiError>>>,
        calls: Mutex<Vec<String>>,
        /// `None` simulates a missing Deezer session.
        user: Option<String>,
    }

    impl FakeTransport {
        fn new(responses: Vec<Result<String, FfiError>>) -> Box<Self> {
            Self::for_user(Some("42"), responses)
        }

        fn for_user(user: Option<&str>, responses: Vec<Result<String, FfiError>>) -> Box<Self> {
            Box::new(Self {
                responses: Mutex::new(responses),
                calls: Mutex::new(Vec::new()),
                user: user.map(str::to_owned),
            })
        }
    }

    impl DeezerGwTransport for FakeTransport {
        fn call(&self, method: String, _body_json: String) -> Result<String, FfiError> {
            self.calls.lock().unwrap().push(method);
            let mut responses = self.responses.lock().unwrap();
            if responses.is_empty() {
                return Err(FfiError::OperationFailed {
                    reason: "no scripted response".into(),
                });
            }
            responses.remove(0)
        }

        fn user_id(&self) -> Result<String, FfiError> {
            self.user.clone().ok_or(FfiError::NotAuthenticated)
        }

        fn graphql(&self, body_json: String) -> Result<String, FfiError> {
            self.call("graphql".into(), body_json)
        }
    }

    const FLOW_LIST: &str = r#"{"data":{"me":{"flowConfigs":{
      "moods":{"edges":[{"node":{"id":"flow_config:happy","title":"Happy"}}]},
      "genres":{"edges":[{"node":{"id":"flow_config:rock","title":"Rock"}}]}}}}}"#;
    const FLOW_LIST_EMPTY: &str =
        r#"{"data":{"me":{"flowConfigs":{"moods":{"edges":[]},"genres":{"edges":[]}}}}}"#;

    fn offline() -> Result<String, FfiError> {
        Err(FfiError::OperationFailed {
            reason: "offline".into(),
        })
    }

    fn flow_batch(ids: std::ops::Range<u32>) -> Vec<FfiTrack> {
        let rows: Vec<String> = ids
            .map(|n| format!(r#"{{"track":{{"id":"{n}","title":"Song {n}","duration":1}}}}"#))
            .collect();
        let raw = format!(
            r#"{{"data":{{"flowConfig":{{"tracks":[{}]}}}}}}"#,
            rows.join(",")
        );
        let (_dir, core) = new_core();
        core.fetch_flow_tracks(
            "flow_config:happy".into(),
            FakeTransport::new(vec![Ok(raw)]),
        )
        .unwrap()
    }

    fn variety_ids(core: &PlasmaWaveCore) -> Vec<String> {
        let list = core.get_flow_varieties().unwrap();
        list.into_iter().map(|v| v.id).collect()
    }

    fn core_with_varieties() -> (tempfile::TempDir, Arc<PlasmaWaveCore>) {
        let (dir, core) = new_core();
        core.refresh_flow_varieties(FakeTransport::new(vec![Ok(FLOW_LIST.into())]))
            .unwrap();
        (dir, core)
    }

    #[test]
    fn flow_list_survives_failed_and_empty_refreshes() {
        let (_dir, core) = new_core();
        assert_eq!(variety_ids(&core), ["mix"]);
        core.refresh_flow_varieties(FakeTransport::new(vec![Ok(FLOW_LIST.into())]))
            .unwrap();
        let full = ["mix", "flow_config:happy", "flow_config:rock"];
        assert_eq!(variety_ids(&core), full);

        assert!(core
            .refresh_flow_varieties(FakeTransport::new(vec![offline()]))
            .is_err());
        assert_eq!(variety_ids(&core), full);
        let kept = core
            .refresh_flow_varieties(FakeTransport::new(vec![Ok(FLOW_LIST_EMPTY.into())]))
            .unwrap();
        assert_eq!(kept.len(), 3);
    }

    #[test]
    fn flow_list_of_another_account_is_dropped_even_when_offline() {
        let (_dir, core) = core_with_varieties();
        let other = FakeTransport::for_user(Some("77"), vec![offline()]);
        assert!(core.refresh_flow_varieties(other).is_err());
        assert_eq!(variety_ids(&core), ["mix"]);
        let signed_out = FakeTransport::for_user(None, vec![Ok(FLOW_LIST.into())]);
        assert!(core.refresh_flow_varieties(signed_out).is_err());
        assert_eq!(variety_ids(&core), ["mix"]);
    }

    #[test]
    fn only_a_queue_replacement_ends_flow() {
        let (_dir, core) = core_with_varieties();
        let playing = || core.get_queue_snapshot().flow.map(|v| v.title);
        core.queue_replace_with_flow("flow_config:happy".into(), flow_batch(1..4))
            .unwrap();
        assert_eq!(playing().as_deref(), Some("Mutlu"));
        core.queue_add(flow_batch(10..11)).unwrap();
        core.queue_play_next(flow_batch(11..12)).unwrap();
        assert_eq!(playing().as_deref(), Some("Mutlu"));

        let refill = core.begin_flow_refill().unwrap();
        assert_eq!(refill.variety_id, "flow_config:happy");
        core.queue_replace(flow_batch(20..22), 0).unwrap();
        assert_eq!(playing(), None);
        let late = core.finish_flow_refill(refill.session_id, flow_batch(30..33));
        assert_eq!(late.appended, 0);
        assert_eq!(core.get_queue_snapshot().entries.len(), 2);
    }

    #[test]
    fn unusable_flow_start_leaves_the_queue_playing() {
        let (_dir, core) = core_with_varieties();
        core.queue_replace(flow_batch(1..3), 1).unwrap();
        assert!(core
            .queue_replace_with_flow("flow_config:happy".into(), Vec::new())
            .is_err());
        assert!(core
            .queue_replace_with_flow("flow_config:gone".into(), flow_batch(5..6))
            .is_err());
        let snapshot = core.get_queue_snapshot();
        assert_eq!(
            (snapshot.entries.len(), snapshot.current_index),
            (2, Some(1))
        );
        assert_eq!(core.get_last_flow_variety().unwrap().id, "mix");
    }

    #[test]
    fn last_variety_survives_settings_writes_and_falls_back_when_gone() {
        let (_dir, core) = core_with_varieties();
        let stale = core.get_settings().unwrap();
        core.queue_replace_with_flow("flow_config:rock".into(), flow_batch(1..3))
            .unwrap();
        let updated = core
            .update_settings(FfiSettings {
                flow_picker_style: "nope".into(),
                ..stale
            })
            .unwrap();
        assert_eq!(updated.flow_picker_style, "WHEEL");
        assert_eq!(core.get_last_flow_variety().unwrap().id, "flow_config:rock");

        core.clear_flow_varieties().unwrap();
        assert_eq!(core.get_last_flow_variety().unwrap().id, "mix");
        assert_eq!(core.get_queue_snapshot().flow, None);
        assert_eq!(core.get_queue_snapshot().entries.len(), 2);
    }

    fn local_input(n: u32, path: Option<&str>) -> FfiLocalTrackInput {
        FfiLocalTrackInput {
            uri: format!("content://media/external/audio/media/{n}"),
            title: Some(format!("Song {n}")),
            artist: Some("Artist".into()),
            album: None,
            duration_ms: 120_000,
            artwork_uri: None,
            file_name: Some(format!("Song {n}.mp3")),
            relative_path: path.map(Into::into),
        }
    }

    #[test]
    fn sync_keeps_referenced_downloads_and_drops_unreferenced() {
        let (_dir, core) = new_core();
        core.sync_local_tracks(vec![local_input(1, None), local_input(2, None)], 0)
            .unwrap();
        let tracks = core.get_local_tracks();
        assert_eq!(tracks.len(), 2);
        let fav = tracks.iter().find(|t| t.title == "Song 1").unwrap().clone();
        core.toggle_favorite(fav.clone()).unwrap();
        let pl = core.create_playlist("Mix".into()).unwrap();
        core.add_tracks_to_playlist(pl.id.clone(), vec![fav.clone()])
            .unwrap();

        let dl = Some("Music/KawaiiDeezer/");
        let stats = core
            .sync_local_tracks(vec![local_input(1, dl), local_input(2, dl)], 0)
            .unwrap();
        assert_eq!(stats.skipped_downloads, 2);
        assert_eq!(core.get_favorites().unwrap().len(), 1, "favorite lost");
        assert_eq!(
            core.get_playlist_tracks(pl.id).unwrap().len(),
            1,
            "playlist entry lost"
        );
        let left: Vec<String> = core
            .get_local_tracks()
            .into_iter()
            .map(|t| t.title)
            .collect();
        assert_eq!(left, vec!["Song 1".to_string()]);
    }

    fn new_core() -> (tempfile::TempDir, Arc<PlasmaWaveCore>) {
        let dir = tempfile::tempdir().unwrap();
        let core = PlasmaWaveCore::new(dir.path().to_string_lossy().into()).unwrap();
        (dir, core)
    }

    fn album(id: &str) -> FfiAlbum {
        FfiAlbum {
            id: id.into(),
            title: format!("Album {id}"),
            artist_name: "Artist".into(),
            cover_url: None,
            release_date: None,
            nb_tracks: 10,
            record_type: Some("album".into()),
        }
    }

    const OK: &str = r#"{"success":true}"#;

    #[test]
    fn set_album_saved_rolls_back_on_transport_error() {
        let (_dir, core) = new_core();
        let transport = FakeTransport::new(vec![Err(FfiError::OperationFailed {
            reason: "boom".into(),
        })]);
        let result = core.set_album_saved(album("deezer:302127"), true, transport);
        assert!(result.is_err());
        assert!(!core.is_album_saved("deezer:302127".into()).unwrap());
    }

    #[test]
    fn set_album_saved_rolls_back_removal_on_unsuccessful_result() {
        let (_dir, core) = new_core();
        let ok = FakeTransport::new(vec![Ok(OK.into())]);
        core.set_album_saved(album("deezer:7"), true, ok).unwrap();
        let before = core.get_saved_albums().unwrap();
        let bad = FakeTransport::new(vec![Ok(r#"{"success":false}"#.into())]);
        assert!(core.set_album_saved(album("deezer:7"), false, bad).is_err());
        let after = core.get_saved_albums().unwrap();
        assert_eq!(after.len(), 1);
        assert_eq!(after[0].id, before[0].id);
        assert!(core.is_album_saved("7".into()).unwrap());
    }

    #[test]
    fn set_album_saved_twice_is_idempotent() {
        let (_dir, core) = new_core();
        assert!(core
            .set_album_saved(
                album("deezer:302127"),
                true,
                FakeTransport::new(vec![Ok(OK.into())])
            )
            .unwrap());
        assert!(core
            .set_album_saved(
                album("302127"),
                true,
                FakeTransport::new(vec![Ok(OK.into())])
            )
            .unwrap());
        let saved = core.get_saved_albums().unwrap();
        assert_eq!(saved.len(), 1);
        assert_eq!(saved[0].id, "deezer:302127");
        assert_eq!(saved[0].record_type.as_deref(), Some("album"));
    }

    fn boom() -> Result<String, FfiError> {
        Err(FfiError::OperationFailed {
            reason: "boom".into(),
        })
    }

    fn favorites_page(ids: &[u32]) -> Result<String, FfiError> {
        let data: Vec<String> = ids
            .iter()
            .map(|i| format!(r#"{{"ALB_ID":"{i}","ALB_TITLE":"A{i}","ART_NAME":"X"}}"#))
            .collect();
        Ok(format!(
            r#"{{"TAB":{{"albums":{{"data":[{}],"total":{}}}}}}}"#,
            data.join(","),
            ids.len()
        ))
    }

    #[test]
    fn set_album_saved_already_saved_remotely_is_success() {
        let (_dir, core) = new_core();
        let transport = FakeTransport::new(vec![boom(), favorites_page(&[5, 302127])]);
        let result = core.set_album_saved(album("deezer:302127"), true, transport);
        assert!(result.unwrap());
        assert!(core.is_album_saved("deezer:302127".into()).unwrap());
        let cached = core.get_saved_albums().unwrap();
        assert_eq!(cached.len(), 2);
        assert_eq!(cached[0].id, "deezer:5");
    }

    #[test]
    fn set_album_saved_verify_fetch_fails_rolls_back() {
        let (_dir, core) = new_core();
        let transport = FakeTransport::new(vec![
            Err(FfiError::OperationFailed {
                reason: "original".into(),
            }),
            boom(),
        ]);
        let result = core.set_album_saved(album("deezer:302127"), true, transport);
        match result {
            Err(FfiError::OperationFailed { reason }) => assert_eq!(reason, "original"),
            other => panic!("unexpected result: {other:?}"),
        }
        assert!(!core.is_album_saved("deezer:302127".into()).unwrap());
    }

    #[test]
    fn set_album_saved_not_in_requested_state_rolls_back() {
        let (_dir, core) = new_core();
        let transport = FakeTransport::new(vec![boom(), favorites_page(&[5])]);
        assert!(core
            .set_album_saved(album("deezer:302127"), true, transport)
            .is_err());
        assert!(!core.is_album_saved("deezer:302127".into()).unwrap());
        assert!(!core.is_album_saved("deezer:5".into()).unwrap());
    }

    #[test]
    fn remove_already_absent_remotely_is_success() {
        let (_dir, core) = new_core();
        core.set_album_saved(
            album("deezer:7"),
            true,
            FakeTransport::new(vec![Ok(OK.into())]),
        )
        .unwrap();
        let transport = FakeTransport::new(vec![boom(), favorites_page(&[9])]);
        assert!(!core
            .set_album_saved(album("deezer:7"), false, transport)
            .unwrap());
        assert!(!core.is_album_saved("deezer:7".into()).unwrap());
        assert!(core.is_album_saved("deezer:9".into()).unwrap());
    }

    #[test]
    fn set_album_saved_requires_login() {
        let (_dir, core) = new_core();
        let transport = FakeTransport::for_user(None, vec![Ok(OK.into())]);
        let result = core.set_album_saved(album("deezer:1"), true, transport);
        assert!(matches!(result, Err(FfiError::NotAuthenticated)));
        assert!(!core.is_album_saved("deezer:1".into()).unwrap());

        let blank = FakeTransport::for_user(Some("  "), vec![Ok(OK.into())]);
        let result = core.set_album_saved(album("deezer:1"), true, blank);
        assert!(matches!(result, Err(FfiError::NotAuthenticated)));
        assert!(!core.is_album_saved("deezer:1".into()).unwrap());
    }

    #[test]
    fn saved_albums_ignore_settings_user_id() {
        let (_dir, core) = new_core();
        core.settings_service
            .update(|s| s.deezer_user_id = None)
            .unwrap();
        assert!(core
            .set_album_saved(
                album("deezer:1"),
                true,
                FakeTransport::new(vec![Ok(OK.into())])
            )
            .unwrap());
        assert!(core.is_album_saved("deezer:1".into()).unwrap());
    }

    #[test]
    fn set_album_saved_rejects_non_numeric_id() {
        let (_dir, core) = new_core();
        let transport = FakeTransport::new(vec![Ok(OK.into())]);
        let result = core.set_album_saved(album("deezer:abc"), true, transport);
        assert!(matches!(result, Err(FfiError::OperationFailed { .. })));
    }

    #[test]
    fn sync_failure_keeps_cache() {
        let (_dir, core) = new_core();
        for id in ["deezer:1", "deezer:2"] {
            core.set_album_saved(album(id), true, FakeTransport::new(vec![Ok(OK.into())]))
                .unwrap();
        }
        let transport = FakeTransport::new(vec![Ok("not json".into())]);
        assert!(core.sync_saved_albums(transport).is_err());
        assert_eq!(core.get_saved_albums().unwrap().len(), 2);
    }

    #[test]
    fn sync_empty_list_keeps_cache() {
        let (_dir, core) = new_core();
        core.set_album_saved(
            album("deezer:1"),
            true,
            FakeTransport::new(vec![Ok(OK.into())]),
        )
        .unwrap();
        let transport = FakeTransport::new(vec![Ok(
            r#"{"TAB":{"albums":{"data":[],"total":0}}}"#.into()
        )]);
        let synced = core.sync_saved_albums(transport).unwrap();
        assert_eq!(synced.len(), 1);
        assert!(core.is_album_saved("deezer:1".into()).unwrap());
    }

    #[test]
    fn sync_saved_albums_single_request_keeps_order() {
        let (_dir, core) = new_core();
        let ids: Vec<u32> = (1..131).collect();
        let transport = FakeTransport::new(vec![favorites_page(&ids)]);
        let synced = core.sync_saved_albums(transport).unwrap();
        assert_eq!(synced.len(), 130);
        let cached = core.get_saved_albums().unwrap();
        assert_eq!(cached.len(), 130);
        assert_eq!(cached[0].id, "deezer:1");
        assert_eq!(cached[129].id, "deezer:130");
    }

    #[test]
    fn sync_requires_login() {
        let (_dir, core) = new_core();
        let transport = FakeTransport::for_user(None, vec![]);
        assert!(matches!(
            core.sync_saved_albums(transport),
            Err(FfiError::NotAuthenticated)
        ));
    }

    #[test]
    fn overview_blank_query_is_empty() {
        let (_dir, core) = new_core();
        let overview = core.search_deezer_overview("  ".into()).unwrap();
        assert!(overview.top_result.is_none());
        assert!(overview.tracks.is_empty());
        assert!(overview.artists.is_empty());
        assert!(overview.albums.is_empty());
        assert!(overview.playlists.is_empty());
    }

    #[test]
    fn recent_searches_round_trip() {
        let (_dir, core) = new_core();
        core.add_recent_search("daft punk".into()).unwrap();
        core.add_recent_search("muse".into()).unwrap();
        assert_eq!(
            core.get_recent_searches().unwrap(),
            vec!["muse", "daft punk"]
        );
        core.remove_recent_search("muse".into()).unwrap();
        assert_eq!(core.get_recent_searches().unwrap(), vec!["daft punk"]);
        core.clear_recent_searches().unwrap();
        assert!(core.get_recent_searches().unwrap().is_empty());
    }

    #[test]
    fn clear_deezer_user_keeps_saved_albums() {
        let (_dir, core) = new_core();
        core.set_album_saved(
            album("deezer:1"),
            true,
            FakeTransport::new(vec![Ok(OK.into())]),
        )
        .unwrap();
        core.clear_deezer_user().unwrap();
        assert!(core.is_album_saved("deezer:1".into()).unwrap());
    }

    #[test]
    fn clear_saved_albums_after_sync_leaves_cache_empty() {
        let (_dir, core) = new_core();
        let synced = core
            .sync_saved_albums(FakeTransport::new(vec![favorites_page(&[1, 2])]))
            .unwrap();
        assert_eq!(synced.len(), 2);
        core.clear_saved_albums().unwrap();
        assert!(core.get_saved_albums().unwrap().is_empty());
        assert_eq!(
            KeyValueStore::get(core.database.as_ref(), SAVED_ALBUMS_OWNER_KEY).unwrap(),
            None
        );
    }

    #[test]
    fn owner_switch_drops_previous_accounts_albums() {
        let (_dir, core) = new_core();
        core.sync_saved_albums(FakeTransport::for_user(
            Some("42"),
            vec![favorites_page(&[1, 2])],
        ))
        .unwrap();

        // A failed sync for another account still drops the old cache.
        let failing = FakeTransport::for_user(Some("77"), vec![boom()]);
        assert!(core.sync_saved_albums(failing).is_err());
        assert!(core.get_saved_albums().unwrap().is_empty());

        core.sync_saved_albums(FakeTransport::for_user(
            Some("42"),
            vec![favorites_page(&[1, 2])],
        ))
        .unwrap();
        // Saving as another account clears the old cache before writing.
        core.set_album_saved(
            album("deezer:9"),
            true,
            FakeTransport::for_user(Some("77"), vec![Ok(OK.into())]),
        )
        .unwrap();
        let cached = core.get_saved_albums().unwrap();
        assert_eq!(cached.len(), 1);
        assert_eq!(cached[0].id, "deezer:9");
        assert_eq!(
            KeyValueStore::get(core.database.as_ref(), SAVED_ALBUMS_OWNER_KEY)
                .unwrap()
                .as_deref(),
            Some("77")
        );
    }

    #[test]
    fn clear_waits_for_in_flight_sync() {
        use std::sync::mpsc;

        /// Blocks inside the gw call until released, holding the sync open.
        struct GatedTransport {
            entered: Mutex<Option<mpsc::Sender<()>>>,
            release: Mutex<mpsc::Receiver<()>>,
        }
        impl DeezerGwTransport for GatedTransport {
            fn call(&self, _method: String, _body_json: String) -> Result<String, FfiError> {
                if let Some(tx) = self.entered.lock().unwrap().take() {
                    tx.send(()).unwrap();
                }
                self.release.lock().unwrap().recv().unwrap();
                favorites_page(&[1, 2])
            }
            fn graphql(&self, _body_json: String) -> Result<String, FfiError> {
                Err(FfiError::NotAuthenticated)
            }

            fn user_id(&self) -> Result<String, FfiError> {
                Ok("42".into())
            }
        }

        let (_dir, core) = new_core();
        let (entered_tx, entered_rx) = mpsc::channel();
        let (release_tx, release_rx) = mpsc::channel();
        let transport = Box::new(GatedTransport {
            entered: Mutex::new(Some(entered_tx)),
            release: Mutex::new(release_rx),
        });
        let sync_core = Arc::clone(&core);
        let sync = std::thread::spawn(move || sync_core.sync_saved_albums(transport));
        entered_rx.recv().unwrap();

        let clear_core = Arc::clone(&core);
        let clear = std::thread::spawn(move || clear_core.clear_saved_albums());
        // Give the clear a chance to run; it must block on the in-flight sync.
        std::thread::sleep(std::time::Duration::from_millis(50));
        assert!(!clear.is_finished());

        release_tx.send(()).unwrap();
        assert_eq!(sync.join().unwrap().unwrap().len(), 2);
        clear.join().unwrap().unwrap();
        assert!(core.get_saved_albums().unwrap().is_empty());
    }
}
