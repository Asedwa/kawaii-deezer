//! SQLite persistence, migrations, and repositories for PlasmaWave.

mod db;
mod download_repo;
mod library_repo;
mod saved_albums_repo;
mod settings_repo;
mod stats_analytics_repo;
mod user_data_repo;

pub use db::Database;
pub use saved_albums_repo::StoredSavedAlbum;
pub use stats_analytics_repo::{
    AlbumStatSummary, ArtistStatSummary, DailyListeningPoint, HourlyListeningBucket,
    ImportBackupReport, ListeningAnalyticsSummary,
};
pub use user_data_repo::{
    now_epoch_ms, StoredHistoryEntry, StoredPinnedItem, StoredPlaylistRecord,
    StoredPlaylistTrackEntry, StoredRecentPlaylist, StoredResumePlaybackState,
    StoredTrackListeningStat, StoredTrackRecord, RECENT_PLAYLISTS_LIMIT,
};
