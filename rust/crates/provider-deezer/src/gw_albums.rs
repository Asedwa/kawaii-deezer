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
    /// Rows the page returned before invalid entries were dropped; drives
    /// the pagination stop condition.
    pub raw_count: usize,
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

/// Lists the user's favorite albums in one request. The body matches the
/// widely used deezer-py client exactly (`USER_ID`, `tab`, `nb`); the profile
/// page has no verified offset parameter, so callers fetch everything at once.
pub fn list_favorite_albums(user_id: &str, nb: u32) -> GwCall {
    GwCall {
        method: "deezer.pageProfile",
        body: json!({
            "USER_ID": user_id,
            "tab": "albums",
            "nb": nb,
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
    #[serde(default)]
    albums: Option<RawAlbums>,
}

#[derive(Deserialize)]
struct RawAlbums {
    data: Vec<RawAlbum>,
    #[serde(default)]
    total: Option<Value>,
}

#[derive(Deserialize)]
struct RawAlbum {
    #[serde(rename = "ALB_ID")]
    id: Value,
    // Everything but the id is read leniently: gw may send null or a
    // differently typed value, which must not fail the whole page.
    #[serde(rename = "ALB_TITLE", default)]
    title: Option<Value>,
    #[serde(rename = "ART_NAME", default)]
    artist_name: Option<Value>,
    #[serde(rename = "ALB_PICTURE", default)]
    picture: Option<Value>,
    #[serde(rename = "NUMBER_TRACK", default)]
    nb_tracks: Option<Value>,
    #[serde(rename = "PHYSICAL_RELEASE_DATE", default)]
    release_date: Option<Value>,
    #[serde(rename = "RECORD_TYPE", default)]
    record_type: Option<Value>,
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

/// Non-empty trimmed string from a JSON string; anything else is `None`.
fn value_to_text(v: Option<&Value>) -> Option<String> {
    match v? {
        Value::String(s) => Some(s.trim().to_owned()).filter(|s| !s.is_empty()),
        _ => None,
    }
}

/// Parses the unwrapped `deezer.pageProfile` (albums tab) result.
pub fn parse_favorite_albums(results_json: &str) -> DomainResult<GwAlbumPage> {
    let raw: RawResults = serde_json::from_str(results_json)
        .map_err(|e| DomainError::Provider(format!("unexpected gw album response: {e}")))?;
    // A missing albums tab is a malformed response, not an empty library:
    // treating it as empty would wipe the saved-album cache on sync.
    let (data, total) = match raw.tab.albums {
        Some(a) => (a.data, a.total),
        None => {
            return Err(DomainError::Provider(
                "gw album response has no albums tab".into(),
            ))
        }
    };
    let raw_count = data.len();
    let albums: Vec<GwAlbum> = data
        .into_iter()
        .filter_map(|a| {
            let id = value_to_id(&a.id)?;
            Some(GwAlbum {
                id: format!("deezer:{id}"),
                title: value_to_text(a.title.as_ref()).unwrap_or_default(),
                artist_name: value_to_text(a.artist_name.as_ref()).unwrap_or_default(),
                cover_url: value_to_text(a.picture.as_ref()).and_then(|h| cover_url(&h)),
                release_date: value_to_text(a.release_date.as_ref()),
                nb_tracks: a.nb_tracks.as_ref().and_then(value_to_u32).unwrap_or(0),
                record_type: value_to_text(a.record_type.as_ref()),
            })
        })
        .collect();
    // Rows that all fail to parse mean an unknown row shape, not an empty
    // library; reporting it as empty would wipe the saved-album cache.
    if raw_count > 0 && albums.is_empty() {
        return Err(DomainError::Provider(
            "gw album response has no parsable album rows".into(),
        ));
    }
    let total = total.as_ref().and_then(value_to_u32);
    Ok(GwAlbumPage {
        albums,
        total,
        raw_count,
    })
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
    fn parse_favorite_albums_is_lenient_about_types() {
        let json = r#"{"TAB":{"albums":{"data":[
          {"ALB_ID": 7, "ALB_TITLE": null, "ART_NAME": "A", "NUMBER_TRACK": 9,
           "RECORD_TYPE": 1},
          {"ALB_ID": "8", "ALB_TITLE": "T", "RECORD_TYPE": "ep"},
          {"ALB_ID": "9", "ALB_TITLE": "U"}
        ], "total": "3"}}}"#;
        let page = parse_favorite_albums(json).unwrap();
        assert_eq!(page.total, Some(3));
        assert_eq!(page.albums.len(), 3);
        assert_eq!(page.albums[0].id, "deezer:7");
        assert_eq!(page.albums[0].title, "");
        assert_eq!(page.albums[0].nb_tracks, 9);
        assert_eq!(page.albums[0].record_type, None);
        assert_eq!(page.albums[1].record_type.as_deref(), Some("ep"));
        assert_eq!(page.albums[2].record_type, None);
    }

    #[test]
    fn parse_favorite_albums_missing_albums_or_data_errs() {
        assert!(parse_favorite_albums(r#"{"TAB":{}}"#).is_err());
        assert!(parse_favorite_albums(r#"{"TAB":{"albums":{"total":0}}}"#).is_err());
        assert!(parse_favorite_albums("{}").is_err());
    }

    #[test]
    fn parse_favorite_albums_raw_count_includes_dropped_rows() {
        let json = r#"{"TAB":{"albums":{"data":[
          {"ALB_ID": "1"}, {"ALB_ID": "x"}, {"ALB_ID": null}
        ], "total": 3}}}"#;
        let page = parse_favorite_albums(json).unwrap();
        assert_eq!(page.albums.len(), 1);
        assert_eq!(page.raw_count, 3);
    }

    #[test]
    fn parse_favorite_albums_all_rows_invalid_errs() {
        let json = r#"{"TAB":{"albums":{"data":[{"ALB_ID": null}, {"X": 1}]}}}"#;
        assert!(parse_favorite_albums(json).is_err());
    }

    #[test]
    fn list_favorite_albums_body_has_no_offset() {
        let call = list_favorite_albums("42", 2000);
        assert_eq!(call.method, "deezer.pageProfile");
        assert_eq!(
            call.body,
            json!({"USER_ID": "42", "tab": "albums", "nb": 2000})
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
        assert_eq!(page.raw_count, 0);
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
