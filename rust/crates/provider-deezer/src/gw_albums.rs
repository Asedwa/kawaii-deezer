//! Request builders and response parsers for the Deezer gateway (gw-light)
//! album-favorites calls.
//!
//! This module is transport-free: it only describes the calls (`GwCall`) and
//! parses the *unwrapped* `results` JSON the platform transport returns.
//! Boolean results arrive as `{"success":true}`, numbers/strings as
//! `{"value":...}`.
//!
//! Method names follow open-source clients (deemix `deezer-py`, `gw.py`):
//! `album.addFavorite`, `album.deleteFavorite` (body `{"ALB_ID": ...}`) and
//! `deezer.pageProfile` (`USER_ID`, `tab`, `nb`; result `TAB.albums.data`).

use core_domain::{DomainError, DomainResult};
use serde::Deserialize;
use serde_json::{json, Value};

const COVER_BASE: &str = "https://e-cdns-images.dzcdn.net/images/cover";

/// One gateway call: method name plus JSON body.
#[derive(Debug, Clone, PartialEq)]
pub struct GwCall {
    pub method: &'static str,
    pub body: Value,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GwAlbum {
    /// `deezer:<numeric id>`
    pub id: String,
    pub title: String,
    pub artist_name: String,
    pub cover_url: Option<String>,
    pub release_date: Option<String>,
    pub nb_tracks: u32,
    pub record_type: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GwAlbumPage {
    pub albums: Vec<GwAlbum>,
    pub total: Option<u32>,
}

pub fn add_favorite_album(album_num_id: u64) -> GwCall {
    GwCall {
        method: "album.addFavorite",
        body: json!({ "ALB_ID": album_num_id.to_string() }),
    }
}

pub fn remove_favorite_album(album_num_id: u64) -> GwCall {
    GwCall {
        method: "album.deleteFavorite",
        body: json!({ "ALB_ID": album_num_id.to_string() }),
    }
}

pub fn list_favorite_albums(user_id: &str, start: u32, nb: u32) -> GwCall {
    GwCall {
        method: "deezer.pageProfile",
        body: json!({
            "USER_ID": user_id,
            "user_id": user_id,
            "tab": "albums",
            "nb": nb,
            "start": start,
        }),
    }
}

/// True when the unwrapped result is `{"success":true}` or carries a `value`.
pub fn is_success(results_json: &str) -> bool {
    let Ok(v) = serde_json::from_str::<Value>(results_json) else {
        return false;
    };
    match v.get("success") {
        Some(Value::Bool(b)) => *b,
        Some(_) => false,
        None => v.get("value").is_some(),
    }
}

#[derive(Deserialize)]
struct RawResults {
    #[serde(rename = "TAB")]
    tab: RawTab,
}

#[derive(Deserialize)]
struct RawTab {
    albums: RawAlbums,
}

#[derive(Deserialize)]
struct RawAlbums {
    #[serde(default)]
    data: Vec<RawAlbum>,
    #[serde(default)]
    total: Option<Value>,
}

#[derive(Deserialize)]
struct RawAlbum {
    #[serde(rename = "ALB_ID")]
    id: Value,
    #[serde(rename = "ALB_TITLE", default)]
    title: String,
    #[serde(rename = "ART_NAME", default)]
    artist_name: String,
    #[serde(rename = "ALB_PICTURE", default)]
    picture: Option<String>,
    #[serde(rename = "NUMBER_TRACK", default)]
    nb_tracks: Option<Value>,
    #[serde(rename = "PHYSICAL_RELEASE_DATE", default)]
    release_date: Option<String>,
    #[serde(rename = "RECORD_TYPE", default)]
    record_type: Option<String>,
}

/// Deezer gw encodes numbers as either JSON numbers or strings.
fn value_to_u32(v: &Value) -> Option<u32> {
    match v {
        Value::Number(n) => n.as_u64().and_then(|n| u32::try_from(n).ok()),
        Value::String(s) => s.trim().parse().ok(),
        _ => None,
    }
}

fn value_to_id(v: &Value) -> Option<String> {
    let id = match v {
        Value::Number(n) => n.as_u64()?.to_string(),
        Value::String(s) => s.trim().to_owned(),
        _ => return None,
    };
    (!id.is_empty() && id.bytes().all(|b| b.is_ascii_digit())).then_some(id)
}

fn cover_url(hash: &str) -> Option<String> {
    let hash = hash.trim();
    if hash.is_empty() || !hash.bytes().all(|b| b.is_ascii_alphanumeric()) {
        return None;
    }
    Some(format!("{COVER_BASE}/{hash}/250x250-000000-80-0-0.jpg"))
}

fn non_empty(s: Option<String>) -> Option<String> {
    s.map(|v| v.trim().to_owned()).filter(|v| !v.is_empty())
}

/// Parses the unwrapped `deezer.pageProfile` (albums tab) result.
pub fn parse_favorite_albums(results_json: &str) -> DomainResult<GwAlbumPage> {
    let raw: RawResults = serde_json::from_str(results_json)
        .map_err(|e| DomainError::Provider(format!("unexpected gw album response: {e}")))?;
    let albums = raw
        .tab
        .albums
        .data
        .into_iter()
        .filter_map(|a| {
            let id = value_to_id(&a.id)?;
            Some(GwAlbum {
                id: format!("deezer:{id}"),
                title: a.title,
                artist_name: a.artist_name,
                cover_url: a.picture.as_deref().and_then(cover_url),
                release_date: non_empty(a.release_date),
                nb_tracks: a.nb_tracks.as_ref().and_then(value_to_u32).unwrap_or(0),
                record_type: non_empty(a.record_type),
            })
        })
        .collect();
    let total = raw.tab.albums.total.as_ref().and_then(value_to_u32);
    Ok(GwAlbumPage { albums, total })
}

#[cfg(test)]
mod tests {
    use super::*;

    const FIXTURE: &str = r#"{
      "TAB": {"albums": {"data": [
        {"ALB_ID": "302127", "ALB_TITLE": "Discovery", "ART_NAME": "Daft Punk",
         "ALB_PICTURE": "2e018122cb56986277102d2041a592c8", "NUMBER_TRACK": "14",
         "PHYSICAL_RELEASE_DATE": "2001-03-07"}
      ], "total": 1}}
    }"#;

    #[test]
    fn parse_favorite_albums_maps_fields() {
        let page = parse_favorite_albums(FIXTURE).unwrap();
        assert_eq!(page.total, Some(1));
        let a = &page.albums[0];
        assert_eq!(a.id, "deezer:302127");
        assert_eq!(a.title, "Discovery");
        assert_eq!(a.artist_name, "Daft Punk");
        assert_eq!(a.nb_tracks, 14);
        assert_eq!(a.release_date.as_deref(), Some("2001-03-07"));
        assert_eq!(
            a.cover_url.as_deref(),
            Some("https://e-cdns-images.dzcdn.net/images/cover/2e018122cb56986277102d2041a592c8/250x250-000000-80-0-0.jpg")
        );
    }

    #[test]
    fn parse_favorite_albums_rejects_garbage() {
        assert!(parse_favorite_albums("not json").is_err());
    }

    #[test]
    fn parse_favorite_albums_empty_list_is_ok() {
        let page = parse_favorite_albums(r#"{"TAB":{"albums":{"data":[],"total":0}}}"#).unwrap();
        assert!(page.albums.is_empty());
    }

    #[test]
    fn add_favorite_album_body() {
        assert_eq!(add_favorite_album(42).body, json!({"ALB_ID":"42"}));
        assert_eq!(remove_favorite_album(42).method, "album.deleteFavorite");
    }

    #[test]
    fn is_success_accepts_flags() {
        assert!(is_success(r#"{"success":true}"#));
        assert!(is_success(r#"{"value":1}"#));
        assert!(!is_success("{}"));
        assert!(!is_success(r#"{"success":false}"#));
    }
}
