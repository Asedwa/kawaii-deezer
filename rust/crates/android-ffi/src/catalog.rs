//! Pure helpers for the search overview, artist profile and saved-album
//! FFI: domain-to-FFI conversions, id parsing and the gw favorite-album
//! fetch.

use std::collections::HashSet;

use core_domain::{Album, Artist};
use core_library::search::TopResult;
use core_storage::StoredSavedAlbum;
use provider_deezer::api::DzArtistDetail;
use provider_deezer::gw_albums::{self, GwAlbum, GwCall};

use crate::{
    DeezerGwTransport, FfiAlbum, FfiArtist, FfiError, FfiResult, FfiSearchTopKind,
    FfiSearchTopResult, FfiTrack,
};

/// Maximum albums requested by one `deezer.pageProfile` albums call.
pub(crate) const FAVORITE_ALBUMS_LIMIT: u32 = 2000;

impl From<Album> for FfiAlbum {
    fn from(a: Album) -> Self {
        Self {
            id: a.id,
            title: a.title,
            artist_name: a.artist_name,
            cover_url: a.cover_url,
            release_date: None,
            nb_tracks: 0,
            record_type: a.record_type,
        }
    }
}

impl From<Artist> for FfiArtist {
    fn from(a: Artist) -> Self {
        Self {
            id: a.id,
            name: a.name,
            picture_url: a.picture_url,
            nb_albums: 0,
            nb_fans: 0,
        }
    }
}

impl From<DzArtistDetail> for FfiArtist {
    fn from(a: DzArtistDetail) -> Self {
        Self {
            id: format!("deezer:{}", a.id),
            name: a.name,
            picture_url: a.picture_medium,
            nb_albums: a.nb_album.unwrap_or(0),
            nb_fans: a.nb_fan.unwrap_or(0),
        }
    }
}

impl From<StoredSavedAlbum> for FfiAlbum {
    fn from(a: StoredSavedAlbum) -> Self {
        Self {
            id: a.album_id,
            title: a.title,
            artist_name: a.artist_name,
            cover_url: a.cover_url,
            release_date: a.release_date,
            nb_tracks: a.nb_tracks,
            record_type: a.record_type,
        }
    }
}

impl From<GwAlbum> for FfiAlbum {
    fn from(a: GwAlbum) -> Self {
        Self {
            id: a.id,
            title: a.title,
            artist_name: a.artist_name,
            cover_url: a.cover_url,
            release_date: a.release_date,
            nb_tracks: a.nb_tracks,
            record_type: a.record_type,
        }
    }
}

impl From<TopResult> for FfiSearchTopResult {
    fn from(top: TopResult) -> Self {
        match top {
            TopResult::Artist(a) => Self {
                kind: FfiSearchTopKind::Artist,
                artist: Some(a.into()),
                album: None,
                track: None,
            },
            TopResult::Album(a) => Self {
                kind: FfiSearchTopKind::Album,
                artist: None,
                album: Some(a.into()),
                track: None,
            },
            TopResult::Track(t) => Self {
                kind: FfiSearchTopKind::Track,
                artist: None,
                album: None,
                track: Some(FfiTrack::from(t)),
            },
        }
    }
}

/// Numeric Deezer id from `deezer:<n>` or `<n>`.
pub(crate) fn parse_deezer_num_id(id: &str) -> Option<u64> {
    let trimmed = id.trim();
    trimmed
        .strip_prefix("deezer:")
        .unwrap_or(trimmed)
        .parse()
        .ok()
}

/// Cache row for `album`, stored under the canonical `deezer:<n>` id.
pub(crate) fn stored_saved_album(album: &FfiAlbum, num_id: u64, saved_at: u64) -> StoredSavedAlbum {
    StoredSavedAlbum {
        album_id: format!("deezer:{num_id}"),
        title: album.title.clone(),
        artist_name: album.artist_name.clone(),
        cover_url: album.cover_url.clone(),
        release_date: album.release_date.clone(),
        nb_tracks: album.nb_tracks,
        record_type: album.record_type.clone(),
        saved_at,
    }
}

/// Converts the synced list into cache rows; `saved_at = now - index` keeps
/// the server order under the `saved_at DESC` listing.
pub(crate) fn stored_from_synced(albums: &[GwAlbum], now_ms: u64) -> Vec<StoredSavedAlbum> {
    albums
        .iter()
        .enumerate()
        .map(|(index, a)| StoredSavedAlbum {
            album_id: a.id.clone(),
            title: a.title.clone(),
            artist_name: a.artist_name.clone(),
            cover_url: a.cover_url.clone(),
            release_date: a.release_date.clone(),
            nb_tracks: a.nb_tracks,
            record_type: a.record_type.clone(),
            saved_at: now_ms.saturating_sub(index as u64),
        })
        .collect()
}

/// Sends one gw call through the platform transport.
pub(crate) fn call_gw(transport: &dyn DeezerGwTransport, call: GwCall) -> FfiResult<String> {
    transport.call(call.method.to_owned(), call.body.to_string())
}

/// Fetches the user's favorite albums with a single request of up to
/// `FAVORITE_ALBUMS_LIMIT` rows, dropping duplicate ids. Any error aborts.
pub(crate) fn fetch_all_favorite_albums(
    transport: &dyn DeezerGwTransport,
    user_id: &str,
) -> FfiResult<Vec<GwAlbum>> {
    let call = gw_albums::list_favorite_albums(user_id, FAVORITE_ALBUMS_LIMIT);
    let page = gw_albums::parse_favorite_albums(&call_gw(transport, call)?)?;
    if page.raw_count >= FAVORITE_ALBUMS_LIMIT as usize {
        log::warn!("favorite albums: limit of {FAVORITE_ALBUMS_LIMIT} reached, list may be cut");
    }
    let mut seen: HashSet<String> = HashSet::new();
    Ok(page
        .albums
        .into_iter()
        .filter(|a| seen.insert(a.id.clone()))
        .collect())
}

/// Error for a gw call whose result did not report success.
pub(crate) fn gw_rejected(method: &str) -> FfiError {
    FfiError::OperationFailed {
        reason: format!("Deezer `{method}` request was not successful"),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parse_deezer_num_id_accepts_prefixed_and_bare() {
        assert_eq!(parse_deezer_num_id("deezer:302127"), Some(302127));
        assert_eq!(parse_deezer_num_id(" 42 "), Some(42));
        assert_eq!(parse_deezer_num_id("deezer:abc"), None);
        assert_eq!(parse_deezer_num_id(""), None);
    }
}
