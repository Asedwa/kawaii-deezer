//! Request builders and response parsers for Deezer Flow varieties (moods and
//! genres) on the GraphQL gateway `pipe.deezer.com`.
//!
//! Transport-free like [`crate::gw_albums`]: this module only builds request
//! bodies and parses response text. The queries follow the open-source
//! `music-assistant/deezer-python-gql` client. The API is unofficial, so
//! every parser treats the response as untrusted input.

use std::collections::HashSet;

use core_domain::{DataOrigin, DomainError, DomainResult, ProviderId, Track, TrackId};
use serde::{Deserialize, Deserializer, Serialize};
use serde_json::{json, Value};
use url::Url;

/// Id of the plain Flow, which has no variety on Deezer's side.
pub const MIX_VARIETY_ID: &str = "mix";

const PAGE_SIZE: u32 = 50;
const MAX_VARIETY_ID_LEN: usize = 128;
const GENERIC_ICON: &str = "flow";

const LIST_QUERY: &str = "query GetFlowConfigs(\
$first: Int!, $moodsAfter: String, $genresAfter: String, \
$withMoods: Boolean!, $withGenres: Boolean!) { \
me { flowConfigs { \
moods(first: $first, after: $moodsAfter) @include(if: $withMoods) { \
edges { node { id title } } pageInfo { hasNextPage endCursor } } \
genres(first: $first, after: $genresAfter) @include(if: $withGenres) { \
edges { node { id title } } pageInfo { hasNextPage endCursor } } \
} } }";

const TRACKS_QUERY: &str = "query GetFlowConfigTracks($flowConfigId: String!) { \
flowConfig(flowConfigId: $flowConfigId) { id tracks { track { \
id title duration \
album { displayTitle cover { urls(pictureRequest: { width: 500, height: 500 }) } } \
contributors(first: 10, roles: [MAIN, FEATURED]) { edges { roles node { ... on Artist { name } } } } \
} } } }";

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "snake_case")]
pub enum FlowVarietyKind {
    /// The plain Flow.
    Mix,
    Mood,
    Genre,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct FlowVariety {
    pub id: String,
    pub kind: FlowVarietyKind,
    /// Turkish name for known varieties, Deezer's own title otherwise.
    pub title: String,
    /// Key of an icon the app draws itself; `flow` when the variety is unknown.
    pub icon_key: String,
}

impl FlowVariety {
    pub fn mix() -> Self {
        Self {
            id: MIX_VARIETY_ID.into(),
            kind: FlowVarietyKind::Mix,
            title: "Karışık".into(),
            icon_key: "mix".into(),
        }
    }
}

/// Where one group of the list continues.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum GroupCursor {
    Start,
    After(String),
    Done,
}

/// Position in both groups of the variety list.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct FlowListCursor {
    pub moods: GroupCursor,
    pub genres: GroupCursor,
}

impl FlowListCursor {
    pub fn start() -> Self {
        Self {
            moods: GroupCursor::Start,
            genres: GroupCursor::Start,
        }
    }

    pub fn is_done(&self) -> bool {
        self.moods == GroupCursor::Done && self.genres == GroupCursor::Done
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct FlowListPage {
    pub moods: Vec<FlowVariety>,
    pub genres: Vec<FlowVariety>,
    pub next: FlowListCursor,
}

pub fn list_request(cursor: &FlowListCursor) -> Value {
    let after = |group: &GroupCursor| match group {
        GroupCursor::After(value) => Some(value.clone()),
        GroupCursor::Start | GroupCursor::Done => None,
    };
    json!({
        "operationName": "GetFlowConfigs",
        "query": LIST_QUERY,
        "variables": {
            "first": PAGE_SIZE,
            "moodsAfter": after(&cursor.moods),
            "genresAfter": after(&cursor.genres),
            "withMoods": cursor.moods != GroupCursor::Done,
            "withGenres": cursor.genres != GroupCursor::Done,
        }
    })
}

pub fn tracks_request(variety_id: &str) -> DomainResult<Value> {
    let id = variety_id.trim();
    if id.is_empty()
        || id == MIX_VARIETY_ID
        || id.len() > MAX_VARIETY_ID_LEN
        || id.chars().any(char::is_control)
    {
        return Err(DomainError::InvalidInput("invalid Flow variety id".into()));
    }
    Ok(json!({
        "operationName": "GetFlowConfigTracks",
        "query": TRACKS_QUERY,
        "variables": { "flowConfigId": id }
    }))
}

pub fn parse_list(raw: &str) -> DomainResult<FlowListPage> {
    let data: ListData = parse_data(raw, "variety list")?;
    let configs = data
        .me
        .and_then(|me| me.flow_configs)
        .ok_or_else(|| missing("variety list"))?;
    let (moods, moods_next) = read_group(configs.moods, FlowVarietyKind::Mood);
    let (genres, genres_next) = read_group(configs.genres, FlowVarietyKind::Genre);
    Ok(FlowListPage {
        moods,
        genres,
        next: FlowListCursor {
            moods: moods_next,
            genres: genres_next,
        },
    })
}

pub fn parse_tracks(raw: &str) -> DomainResult<Vec<Track>> {
    let data: TracksData = parse_data(raw, "tracks")?;
    let config = data.flow_config.ok_or_else(|| missing("tracks"))?;
    Ok(config
        .tracks
        .into_iter()
        .filter_map(|entry| entry.track.and_then(into_track))
        .collect())
}

/// Known varieties: accepted names, Turkish name, icon key. Checked against a
/// live account on 2026-12-23 (ids such as `happy` and `genre-indierock`).
/// Deezer's titles are matched too, because the ids are undocumented.
const KNOWN: &[(&[&str], &str, &str)] = &[
    (&["happy"], "Mutlu", "happy"),
    (&["you and me", "love"], "Aşk", "love"),
    (&["motivation", "workout"], "Spor", "workout"),
    (&["chill"], "Sakin", "chill"),
    (&["melancholy", "sad"], "Hüzünlü", "sad"),
    (&["focus"], "Odak", "focus"),
    (&["party"], "Parti", "party"),
    (&["sleep"], "Uyku", "sleep"),
    (&["discovery"], "Keşif", "discovery"),
    (&["library"], "Kitaplık", "library"),
    (&["pop"], "Pop", "pop"),
    (&["anime"], "Anime", "anime"),
    (&["kpop"], "K-pop", "pop"),
    (&["rock"], "Rock", "rock"),
    (&["indierock"], "Indie Rock", "rock"),
    (&["indiepop"], "Indie Pop", "pop"),
    (&["folk"], "Folk", "folk"),
    (&["electronic"], "Elektronik", "electronic"),
    (&["alternative"], "Alternatif", "rock"),
    (&["rap"], "Rap", "rap"),
    (&["classical"], "Klasik", "classical"),
    (&["reggae"], "Reggae", "reggae"),
    (&["rnb"], "R&B", "rnb"),
    (&["country"], "Country", "folk"),
    (&["jazz"], "Caz", "jazz"),
    (&["poprock"], "Pop Rock", "rock"),
    (&["classicrock"], "Klasik Rock", "rock"),
    (&["latin"], "Latin", "latin"),
    (&["danceedm"], "Dans & EDM", "electronic"),
    (&["reggaeton"], "Reggaeton", "latin"),
    (&["soul"], "Soul", "rnb"),
    (&["metal"], "Metal", "metal"),
    (&["numetal"], "Nu Metal", "metal"),
    (&["synthwave"], "Synthwave", "electronic"),
    (&["lofi"], "Lofi", "chill"),
    (&["latinpop"], "Latin Pop", "latin"),
    (&["house"], "House", "electronic"),
    (&["rapfr"], "Fransız Rap", "rap"),
    (&["progrock"], "Progresif Rock", "rock"),
    (&["blues"], "Blues", "jazz"),
    (&["postpunk"], "Post-Punk", "rock"),
    (&["neosoul"], "Neo Soul", "rnb"),
    (&["dnb"], "Drum & Bass", "electronic"),
    (&["industrial"], "Endüstriyel", "metal"),
    (&["trance"], "Trance", "electronic"),
    (&["punk"], "Punk", "rock"),
    (&["techno"], "Techno", "electronic"),
    (&["deephouse"], "Deep House", "electronic"),
    (&["bossanova"], "Bossa Nova", "latin"),
    (&["rapde"], "Alman Rap", "rap"),
    (&["disco"], "Disco", "electronic"),
    (&["ambient"], "Ambient", "chill"),
    (&["zouk"], "Zouk", "latin"),
    (&["forro"], "Forró", "latin"),
    (&["sambapagode"], "Samba", "latin"),
    (&["mpb"], "MPB", "latin"),
    (&["sertanejo"], "Sertanejo", "latin"),
    (&["brfunk"], "Brezilya Funk", "rap"),
    (&["gospel"], "Brezilya Gospel", "rnb"),
    (&["oldschool"], "Old School", "rap"),
];

/// `genre-indie_rock` and `Indie Rock` both become `indierock`.
fn lookup_token(raw: &str) -> String {
    raw.chars()
        .filter(|c| c.is_alphanumeric())
        .flat_map(char::to_lowercase)
        .collect()
}

fn known_variety(id: &str, title: &str) -> Option<(&'static str, &'static str)> {
    let slug = id.rsplit(':').next().unwrap_or(id);
    let slug = slug.strip_prefix("genre-").unwrap_or(slug);
    let find = |token: &str| {
        KNOWN
            .iter()
            .find(|(names, _, _)| names.iter().any(|name| lookup_token(name) == token))
            .map(|(_, name, icon)| (*name, *icon))
    };
    find(&lookup_token(slug)).or_else(|| find(&lookup_token(title)))
}

fn read_group(group: Option<RawGroup>, kind: FlowVarietyKind) -> (Vec<FlowVariety>, GroupCursor) {
    let Some(group) = group else {
        return (Vec::new(), GroupCursor::Done);
    };
    let mut seen = HashSet::new();
    let varieties = group
        .edges
        .into_iter()
        .filter_map(|edge| edge.node)
        .filter_map(|node| {
            let id = non_blank(node.id)?;
            let title = non_blank(node.title)?;
            if id == MIX_VARIETY_ID || !seen.insert(id.clone()) {
                return None;
            }
            let (title, icon_key) = match known_variety(&id, &title) {
                Some((name, icon)) => (name.to_owned(), icon.to_owned()),
                None => (title, GENERIC_ICON.to_owned()),
            };
            Some(FlowVariety {
                id,
                kind,
                title,
                icon_key,
            })
        })
        .collect();
    let next = group
        .page_info
        .filter(|page| page.has_next_page)
        .and_then(|page| non_blank(page.end_cursor))
        .map_or(GroupCursor::Done, GroupCursor::After);
    (varieties, next)
}

fn into_track(raw: RawTrack) -> Option<Track> {
    let id = numeric_id(raw.id.as_ref())?;
    let title = non_blank(raw.title)?;
    let (album, artwork_url) = raw.album.map_or((String::new(), None), |album| {
        (
            non_blank(album.display_title).unwrap_or_default(),
            album
                .cover
                .and_then(|cover| cover.urls.into_iter().find(|url| is_deezer_asset_url(url))),
        )
    });
    Some(Track {
        id: TrackId::new(ProviderId::deezer(), id).ok()?,
        title,
        artist: artist_names(raw.contributors),
        album,
        duration_ms: raw
            .duration
            .as_ref()
            .and_then(as_u64)
            .unwrap_or(0)
            .saturating_mul(1000),
        artwork_url,
        playback_uri: None,
        is_preview: false,
        origin: DataOrigin::Real,
    })
}

/// Main artists joined with commas; the first featured artist if none is main.
fn artist_names(contributors: Option<RawContributors>) -> String {
    let mut main: Vec<String> = Vec::new();
    let mut featured = None;
    for edge in contributors.map(|c| c.edges).unwrap_or_default() {
        let Some(name) = edge.node.and_then(|node| non_blank(node.name)) else {
            continue;
        };
        if edge.roles.iter().any(|role| role == "MAIN") {
            if !main.contains(&name) {
                main.push(name);
            }
        } else if featured.is_none() {
            featured = Some(name);
        }
    }
    if main.is_empty() {
        featured.unwrap_or_default()
    } else {
        main.join(", ")
    }
}

fn is_deezer_asset_url(raw: &str) -> bool {
    let Ok(url) = Url::parse(raw) else {
        return false;
    };
    url.scheme() == "https"
        && url.host_str().is_some_and(|host| {
            ["deezer.com", "dzcdn.net"].iter().any(|trusted| {
                host == *trusted
                    || host
                        .strip_suffix(trusted)
                        .is_some_and(|prefix| prefix.ends_with('.'))
            })
        })
}

fn non_blank(value: Option<String>) -> Option<String> {
    value.map(|v| v.trim().to_owned()).filter(|v| !v.is_empty())
}

fn as_u64(value: &Value) -> Option<u64> {
    match value {
        Value::Number(n) => n.as_u64(),
        Value::String(s) => s.trim().parse().ok(),
        _ => None,
    }
}

fn numeric_id(value: Option<&Value>) -> Option<String> {
    value
        .and_then(as_u64)
        .filter(|id| *id > 0)
        .map(|id| id.to_string())
}

fn missing(what: &str) -> DomainError {
    DomainError::Provider(format!("Deezer Flow {what} missing from the response"))
}

/// Reads `data` out of a GraphQL envelope. Errors carry only the error type
/// Deezer reports, never the response text.
fn parse_data<T: for<'de> Deserialize<'de>>(raw: &str, what: &str) -> DomainResult<T> {
    let envelope: Envelope = serde_json::from_str(raw)
        .map_err(|_| DomainError::Provider(format!("Deezer Flow {what} could not be read")))?;
    let rejected = envelope.errors.iter().find_map(|e| {
        e.kind
            .as_deref()
            .filter(|kind| !kind.is_empty() && kind.chars().all(|c| c.is_ascii_alphanumeric()))
    });
    let data = envelope.data.filter(|data| {
        data.as_object()
            .is_some_and(|o| o.values().any(|v| !v.is_null()))
    });
    match (data, rejected) {
        (Some(data), _) => serde_json::from_value(data)
            .map_err(|_| DomainError::Provider(format!("Deezer Flow {what} could not be read"))),
        (None, Some(kind)) => Err(DomainError::Provider(format!(
            "Deezer rejected the Flow {what} ({kind})"
        ))),
        (None, None) => Err(missing(what)),
    }
}

/// GraphQL sends `null` for lists it could not resolve.
fn null_as_empty<'de, D, T>(deserializer: D) -> Result<Vec<T>, D::Error>
where
    D: Deserializer<'de>,
    T: Deserialize<'de>,
{
    Ok(Option::<Vec<T>>::deserialize(deserializer)?.unwrap_or_default())
}

#[derive(Deserialize)]
struct Envelope {
    #[serde(default)]
    data: Option<Value>,
    #[serde(default, deserialize_with = "null_as_empty")]
    errors: Vec<RawError>,
}

#[derive(Deserialize)]
struct RawError {
    #[serde(rename = "type", default)]
    kind: Option<String>,
}

#[derive(Deserialize)]
struct ListData {
    #[serde(default)]
    me: Option<RawMe>,
}

#[derive(Deserialize)]
struct RawMe {
    #[serde(rename = "flowConfigs", default)]
    flow_configs: Option<RawConfigs>,
}

#[derive(Deserialize)]
struct RawConfigs {
    #[serde(default)]
    moods: Option<RawGroup>,
    #[serde(default)]
    genres: Option<RawGroup>,
}

#[derive(Deserialize)]
struct RawGroup {
    #[serde(default, deserialize_with = "null_as_empty")]
    edges: Vec<RawVarietyEdge>,
    #[serde(rename = "pageInfo", default)]
    page_info: Option<RawPageInfo>,
}

#[derive(Deserialize)]
struct RawVarietyEdge {
    #[serde(default)]
    node: Option<RawVariety>,
}

#[derive(Deserialize)]
struct RawVariety {
    #[serde(default)]
    id: Option<String>,
    #[serde(default)]
    title: Option<String>,
}

#[derive(Deserialize)]
struct RawPageInfo {
    #[serde(rename = "hasNextPage", default)]
    has_next_page: bool,
    #[serde(rename = "endCursor", default)]
    end_cursor: Option<String>,
}

#[derive(Deserialize)]
struct TracksData {
    #[serde(rename = "flowConfig", default)]
    flow_config: Option<RawConfigTracks>,
}

#[derive(Deserialize)]
struct RawConfigTracks {
    #[serde(default, deserialize_with = "null_as_empty")]
    tracks: Vec<RawTrackEntry>,
}

#[derive(Deserialize)]
struct RawTrackEntry {
    #[serde(default)]
    track: Option<RawTrack>,
}

#[derive(Deserialize)]
struct RawTrack {
    #[serde(default)]
    id: Option<Value>,
    #[serde(default)]
    title: Option<String>,
    #[serde(default)]
    duration: Option<Value>,
    #[serde(default)]
    album: Option<RawAlbum>,
    #[serde(default)]
    contributors: Option<RawContributors>,
}

#[derive(Deserialize)]
struct RawAlbum {
    #[serde(rename = "displayTitle", default)]
    display_title: Option<String>,
    #[serde(default)]
    cover: Option<RawCover>,
}

#[derive(Deserialize)]
struct RawCover {
    #[serde(default, deserialize_with = "null_as_empty")]
    urls: Vec<String>,
}

#[derive(Deserialize)]
struct RawContributors {
    #[serde(default, deserialize_with = "null_as_empty")]
    edges: Vec<RawContributorEdge>,
}

#[derive(Deserialize)]
struct RawContributorEdge {
    #[serde(default, deserialize_with = "null_as_empty")]
    roles: Vec<String>,
    #[serde(default)]
    node: Option<RawContributor>,
}

#[derive(Deserialize)]
struct RawContributor {
    #[serde(default)]
    name: Option<String>,
}

#[cfg(test)]
mod tests {
    use super::*;

    const LIST: &str = r#"{"data":{"me":{"flowConfigs":{
      "moods":{"edges":[
        {"node":{"id":"happy","title":"Happy"}},
        {"node":{"id":"you_and_me","title":"Love"}},
        {"node":{"id":"zen-42","title":"Zen"}},
        {"node":{"id":"happy","title":"Happy again"}},
        {"node":null},
        {"node":{"id":"  ","title":"No id"}}],
        "pageInfo":{"hasNextPage":true,"endCursor":"m2"}},
      "genres":{"edges":[
        {"node":{"id":"genre-rock","title":"Rock"}},
        {"node":{"id":"flow_config:77","title":"Indie Rock"}}],
        "pageInfo":{"hasNextPage":false,"endCursor":"g1"}}}}}}"#;

    fn summary(list: &[FlowVariety]) -> Vec<(&str, &str)> {
        list.iter()
            .map(|v| (v.title.as_str(), v.icon_key.as_str()))
            .collect()
    }

    #[test]
    fn list_keeps_deezer_order_and_names_known_varieties_in_turkish() {
        let page = parse_list(LIST).unwrap();
        assert_eq!(
            summary(&page.moods),
            [("Mutlu", "happy"), ("Aşk", "love"), ("Zen", "flow")]
        );
        assert_eq!(
            summary(&page.genres),
            [("Rock", "rock"), ("Indie Rock", "rock")]
        );
        assert!(page.moods.iter().all(|v| v.kind == FlowVarietyKind::Mood));
        assert!(page.genres.iter().all(|v| v.kind == FlowVarietyKind::Genre));
    }

    #[test]
    fn next_request_asks_only_for_the_unfinished_group() {
        let first = list_request(&FlowListCursor::start());
        assert_eq!(first["variables"]["withMoods"], true);
        assert_eq!(first["variables"]["withGenres"], true);
        assert!(first["variables"]["moodsAfter"].is_null());

        let page = parse_list(LIST).unwrap();
        assert!(!page.next.is_done());
        let second = list_request(&page.next);
        assert_eq!(second["variables"]["moodsAfter"], "m2");
        assert_eq!(second["variables"]["withGenres"], false);

        let last = parse_list(r#"{"data":{"me":{"flowConfigs":{"moods":{"edges":[]}}}}}"#).unwrap();
        assert!(last.next.is_done());
    }

    #[test]
    fn rejected_and_unreadable_responses_are_errors_without_the_response_text() {
        let rejected = r#"{"errors":[{"message":"secret-detail","type":"UnloggedUserError"}],"data":{"me":null}}"#;
        let message = parse_list(rejected).unwrap_err().to_string();
        assert!(message.contains("UnloggedUserError"), "{message}");
        assert!(!message.contains("secret-detail"), "{message}");

        for raw in [
            "<html>secret-detail",
            "{}",
            r#"{"data":null}"#,
            r#"{"data":[]}"#,
        ] {
            let message = parse_list(raw).unwrap_err().to_string();
            assert!(!message.contains("secret-detail"), "{message}");
            assert!(parse_tracks(raw).is_err());
        }
    }

    #[test]
    fn partial_errors_still_return_the_data() {
        let raw = r#"{"errors":[{"type":"Timeout"}],"data":{"me":{"flowConfigs":{
          "moods":{"edges":[{"node":{"id":"flow_config:party","title":"Party"}}],"pageInfo":null},
          "genres":null}}}}"#;
        let page = parse_list(raw).unwrap();
        assert_eq!(summary(&page.moods), [("Parti", "party")]);
        assert!(page.genres.is_empty());
    }

    #[test]
    fn tracks_are_mapped_and_invalid_rows_skipped() {
        let raw = r#"{"data":{"flowConfig":{"id":"flow_config:chill","tracks":[
          {"track":{"id":"916424","title":"Around the World","duration":428,
            "album":{"displayTitle":"Homework","cover":{"urls":["https://cdn-images.dzcdn.net/a.jpg"]}},
            "contributors":{"edges":[
              {"roles":["FEATURED"],"node":{"name":"Guest"}},
              {"roles":["MAIN"],"node":{"name":"Daft Punk"}},
              {"roles":["MAIN"],"node":{"name":"Second"}}]}}},
          {"track":{"id":"abc","title":"Bad id"}},
          {"track":{"id":"7","title":" "}},
          {"track":null},
          {"track":{"id":42,"title":"Plain","duration":null,
            "album":{"displayTitle":null,"cover":{"urls":["https://evildeezer.com/a.jpg","http://deezer.com/a.jpg"]}},
            "contributors":{"edges":[{"roles":["FEATURED"],"node":{"name":"Only guest"}},{"roles":null,"node":{}}]}}}
        ]}}}"#;
        let tracks = parse_tracks(raw).unwrap();
        assert_eq!(tracks.len(), 2);
        assert_eq!(tracks[0].id.to_string(), "deezer:916424");
        assert_eq!(tracks[0].artist, "Daft Punk, Second");
        assert_eq!(tracks[0].album, "Homework");
        assert_eq!(tracks[0].duration_ms, 428_000);
        assert_eq!(
            tracks[0].artwork_url.as_deref(),
            Some("https://cdn-images.dzcdn.net/a.jpg")
        );
        assert_eq!(tracks[1].id.to_string(), "deezer:42");
        assert_eq!(tracks[1].artist, "Only guest");
        assert_eq!(tracks[1].artwork_url, None);
    }

    #[test]
    fn tracks_request_rejects_ids_that_are_not_deezer_varieties() {
        for id in ["", "  ", MIX_VARIETY_ID, "a\nb", &"a".repeat(129)] {
            assert!(tracks_request(id).is_err(), "{id:?}");
        }
        let body = tracks_request(" flow_config:chill ").unwrap();
        assert_eq!(body["variables"]["flowConfigId"], "flow_config:chill");
    }
}
