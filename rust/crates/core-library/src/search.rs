//! Search result helpers: top result selection, name matching and
//! discography bucketing.

use core_domain::{normalize_for_match, Album, Artist, Track};

/// Best single hit across artists, albums and tracks.
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum TopResult {
    Artist(Artist),
    Album(Album),
    Track(Track),
}

/// Picks the top result: exact artist name, then exact album title, then the
/// first track, then the first artist.
pub fn pick_top_result(
    query: &str,
    artists: &[Artist],
    albums: &[Album],
    tracks: &[Track],
) -> Option<TopResult> {
    let q = normalize_for_match(query);
    if !q.is_empty() {
        if let Some(a) = artists.iter().find(|a| normalize_for_match(&a.name) == q) {
            return Some(TopResult::Artist(a.clone()));
        }
        if let Some(a) = albums.iter().find(|a| normalize_for_match(&a.title) == q) {
            return Some(TopResult::Album(a.clone()));
        }
    }
    if let Some(t) = tracks.first() {
        return Some(TopResult::Track(t.clone()));
    }
    artists.first().map(|a| TopResult::Artist(a.clone()))
}

/// Finds the item whose key best matches `name`: exact (normalized), then
/// containment either way, then the first item.
pub fn best_name_match<'a, T>(
    name: &str,
    items: &'a [T],
    key: impl Fn(&T) -> &str,
) -> Option<&'a T> {
    let target = normalize_for_match(name);
    if !target.is_empty() {
        if let Some(item) = items.iter().find(|i| normalize_for_match(key(i)) == target) {
            return Some(item);
        }
        if let Some(item) = items.iter().find(|i| {
            let k = normalize_for_match(key(i));
            !k.is_empty() && (k.contains(&target) || target.contains(&k))
        }) {
            return Some(item);
        }
    }
    items.first()
}

/// Splits releases into (albums, singles and EPs) by `record_type`.
pub fn split_discography(albums: Vec<Album>) -> (Vec<Album>, Vec<Album>) {
    albums.into_iter().partition(|a| {
        !a.record_type
            .as_deref()
            .is_some_and(|t| t.eq_ignore_ascii_case("single") || t.eq_ignore_ascii_case("ep"))
    })
}

#[cfg(test)]
mod tests {
    use super::*;
    use core_domain::{DataOrigin, TrackId};

    fn artist(name: &str) -> Artist {
        Artist {
            id: "1".into(),
            name: name.into(),
            picture_url: None,
        }
    }

    fn album(title: &str, rt: Option<&str>) -> Album {
        Album {
            id: "1".into(),
            title: title.into(),
            artist_name: "x".into(),
            cover_url: None,
            record_type: rt.map(Into::into),
        }
    }

    fn track(title: &str) -> Track {
        Track {
            id: TrackId::parse("deezer:1").unwrap(),
            title: title.into(),
            artist: "x".into(),
            album: "y".into(),
            duration_ms: 1000,
            artwork_url: None,
            playback_uri: None,
            is_preview: true,
            origin: DataOrigin::PublicCatalog,
        }
    }

    #[test]
    fn top_result_prefers_exact_artist() {
        let r = pick_top_result(
            "sezen aksu",
            &[artist("Sezen Aksu")],
            &[],
            &[track("Gülümse")],
        );
        assert!(matches!(r, Some(TopResult::Artist(_))));
    }

    #[test]
    fn top_result_handles_turkish_letters() {
        let r = pick_top_result("sebnem ferah", &[artist("Şebnem Ferah")], &[], &[]);
        assert!(matches!(r, Some(TopResult::Artist(_))));
    }

    #[test]
    fn top_result_falls_back_to_album_then_track() {
        let r = pick_top_result(
            "abbey road",
            &[artist("Other")],
            &[album("Abbey Road", None)],
            &[track("t1")],
        );
        assert!(matches!(r, Some(TopResult::Album(_))));
        let r = pick_top_result(
            "zzz",
            &[artist("Other")],
            &[album("Abbey Road", None)],
            &[track("t1")],
        );
        assert!(matches!(r, Some(TopResult::Track(_))));
    }

    #[test]
    fn top_result_empty_is_none() {
        assert!(pick_top_result("q", &[], &[], &[]).is_none());
    }

    #[test]
    fn best_name_match_order() {
        let items = ["Daft Punk Tribute", "Daft"];
        assert_eq!(best_name_match("daft", &items, |s| s), Some(&"Daft"));
        assert_eq!(
            best_name_match("punk", &items, |s| s),
            Some(&"Daft Punk Tribute")
        );
        assert_eq!(
            best_name_match("zzz", &items, |s| s),
            Some(&"Daft Punk Tribute")
        );
        let empty: [&str; 0] = [];
        assert!(best_name_match("a", &empty, |s| s).is_none());
    }

    #[test]
    fn split_discography_buckets() {
        let (albums, other) = split_discography(vec![
            album("a", Some("album")),
            album("b", Some("single")),
            album("c", Some("EP")),
            album("d", None),
        ]);
        assert_eq!(albums.len(), 2);
        assert_eq!(other.len(), 2);
    }
}
