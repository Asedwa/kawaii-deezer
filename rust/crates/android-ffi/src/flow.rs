//! Deezer Flow varieties: the cached list, and the running Flow session with
//! its refill rules.

use std::collections::HashSet;

use core_domain::{Track, TrackId};
use core_queue::{Queue, RepeatMode};
use core_settings::KeyValueStore;
use core_storage::Database;
use provider_deezer::flow::{self, FlowListCursor, FlowVariety, FlowVarietyKind};
use serde::{Deserialize, Serialize};

use crate::{DeezerGwTransport, FfiError, FfiFlowRefillResult, FfiFlowVariety, FfiFlowVarietyKind};
use crate::{FfiResult, FfiTrack};

/// Settings-table key of the cached list. Owner and list share one value, so
/// they can never disagree.
const VARIETIES_KEY: &str = "deezer.flow_varieties";
const MAX_LIST_PAGES: usize = 5;

/// A refill is due once this many tracks or fewer follow the current one.
const REFILL_AT_REMAINING: usize = 5;
/// Batches in a row without a new track before refilling pauses.
const MAX_DRY_BATCHES: u8 = 2;

impl From<FlowVariety> for FfiFlowVariety {
    fn from(v: FlowVariety) -> Self {
        Self {
            id: v.id,
            kind: match v.kind {
                FlowVarietyKind::Mix => FfiFlowVarietyKind::Mix,
                FlowVarietyKind::Mood => FfiFlowVarietyKind::Mood,
                FlowVarietyKind::Genre => FfiFlowVarietyKind::Genre,
            },
            title: v.title,
            icon_key: v.icon_key,
        }
    }
}

// ----------------------------------------------------------------------------
// Variety list
// ----------------------------------------------------------------------------

#[derive(Serialize, Deserialize)]
struct StoredVarieties {
    owner: String,
    varieties: Vec<FlowVariety>,
}

fn load_stored(db: &Database) -> FfiResult<Option<StoredVarieties>> {
    let raw = KeyValueStore::get(db, VARIETIES_KEY)?;
    // An unreadable cache is only a cache miss; the next refresh rewrites it.
    Ok(raw.and_then(|json| serde_json::from_str(&json).ok()))
}

/// The plain Flow followed by the cached varieties.
pub(crate) fn cached_varieties(db: &Database) -> FfiResult<Vec<FlowVariety>> {
    let stored = load_stored(db)?.map(|s| s.varieties).unwrap_or_default();
    Ok(std::iter::once(FlowVariety::mix()).chain(stored).collect())
}

pub(crate) fn clear_varieties(db: &Database) -> FfiResult<()> {
    Ok(KeyValueStore::remove(db, VARIETIES_KEY)?)
}

/// Fetches the list for `user_id` and caches it. A failed or empty response
/// keeps the cached list, unless that list belongs to another account.
pub(crate) fn refresh_varieties(
    db: &Database,
    user_id: &str,
    transport: &dyn DeezerGwTransport,
) -> FfiResult<Vec<FlowVariety>> {
    if load_stored(db)?.is_some_and(|stored| stored.owner != user_id) {
        clear_varieties(db)?;
    }
    let varieties = fetch_varieties(transport)?;
    if varieties.is_empty() {
        log::warn!("Flow variety list came back empty, keeping the cached list");
    } else {
        let stored = StoredVarieties {
            owner: user_id.to_owned(),
            varieties,
        };
        let json = serde_json::to_string(&stored).map_err(|e| FfiError::OperationFailed {
            reason: format!("serialize Flow varieties: {e}"),
        })?;
        KeyValueStore::set(db, VARIETIES_KEY, &json)?;
    }
    cached_varieties(db)
}

/// Moods, then genres, each in Deezer's order.
fn fetch_varieties(transport: &dyn DeezerGwTransport) -> FfiResult<Vec<FlowVariety>> {
    let mut moods = Vec::new();
    let mut genres = Vec::new();
    let mut cursor = FlowListCursor::start();
    for page_index in 0..MAX_LIST_PAGES {
        let page = transport
            .graphql(flow::list_request(&cursor).to_string())
            .and_then(|raw| Ok(flow::parse_list(&raw)?));
        let page = match page {
            Ok(page) => page,
            Err(e) if page_index == 0 => return Err(e),
            Err(e) => {
                log::warn!("Flow variety list cut after {page_index} pages: {e}");
                break;
            }
        };
        moods.extend(page.moods);
        genres.extend(page.genres);
        cursor = page.next;
        if cursor.is_done() {
            break;
        }
    }
    let mut seen = HashSet::new();
    moods.append(&mut genres);
    moods.retain(|v: &FlowVariety| seen.insert(v.id.clone()));
    Ok(moods)
}

pub(crate) fn fetch_tracks(
    variety_id: &str,
    transport: &dyn DeezerGwTransport,
) -> FfiResult<Vec<FfiTrack>> {
    let raw = transport.graphql(flow::tracks_request(variety_id)?.to_string())?;
    let tracks = flow::parse_tracks(&raw)?;
    Ok(tracks.into_iter().map(FfiTrack::from).collect())
}

// ----------------------------------------------------------------------------
// Flow session
// ----------------------------------------------------------------------------

/// The running Flow, if any. Locked after the queue, never before it.
#[derive(Default)]
pub(crate) struct FlowState {
    session: Option<FlowSession>,
    last_session_id: u64,
}

impl FlowState {
    pub(crate) fn variety(&self) -> Option<&FlowVariety> {
        self.session.as_ref().map(|s| &s.variety)
    }

    pub(crate) fn end(&mut self) {
        self.session = None;
    }

    /// Replaces the queue with a first Flow batch. An empty batch changes nothing.
    pub(crate) fn start(
        &mut self,
        queue: &mut Queue,
        variety: FlowVariety,
        batch: Vec<Track>,
    ) -> bool {
        let mut seen = HashSet::new();
        let tracks = only_new(batch, &mut seen);
        if tracks.is_empty() {
            return false;
        }
        queue.replace(tracks, 0);
        self.last_session_id += 1;
        self.session = Some(FlowSession {
            id: self.last_session_id,
            variety,
            seen,
            refilling: false,
            dry_batches: 0,
            paused_at: None,
        });
        true
    }

    /// Claims the next refill if one is due: session id and variety id.
    pub(crate) fn begin_refill(&mut self, queue: &Queue) -> Option<(u64, String)> {
        let session = self.session.as_mut()?;
        if !session.is_refill_due(queue) {
            return None;
        }
        session.refilling = true;
        session.dry_batches = 0;
        Some((session.id, session.variety.id.clone()))
    }

    /// Appends the new tracks of a refill batch. A batch for a session that
    /// has ended is dropped.
    pub(crate) fn finish_refill(
        &mut self,
        queue: &mut Queue,
        session_id: u64,
        batch: Vec<Track>,
    ) -> FfiFlowRefillResult {
        let nothing = FfiFlowRefillResult {
            appended: 0,
            fetch_again: false,
        };
        let Some(session) = self.refilling_session(session_id) else {
            return nothing;
        };
        session
            .seen
            .extend(queue.entries().iter().map(|e| e.track.id.clone()));
        let tracks = only_new(batch, &mut session.seen);
        if tracks.is_empty() {
            session.dry_batches += 1;
            if session.dry_batches < MAX_DRY_BATCHES {
                return FfiFlowRefillResult {
                    appended: 0,
                    fetch_again: true,
                };
            }
            session.pause(queue);
            return nothing;
        }
        session.refilling = false;
        FfiFlowRefillResult {
            appended: u32::try_from(queue.add_to_queue(tracks).len()).unwrap_or(u32::MAX),
            fetch_again: false,
        }
    }

    /// Gives a failed refill back; it is retried once another track plays.
    pub(crate) fn cancel_refill(&mut self, queue: &Queue, session_id: u64) {
        if let Some(session) = self.refilling_session(session_id) {
            session.pause(queue);
        }
    }

    fn refilling_session(&mut self, session_id: u64) -> Option<&mut FlowSession> {
        self.session
            .as_mut()
            .filter(|s| s.id == session_id && s.refilling)
    }
}

struct FlowSession {
    id: u64,
    variety: FlowVariety,
    /// Every track this session has queued, including ones already removed.
    seen: HashSet<TrackId>,
    refilling: bool,
    dry_batches: u8,
    /// Queue entry that was playing when refilling gave up.
    paused_at: Option<u64>,
}

impl FlowSession {
    fn is_refill_due(&self, queue: &Queue) -> bool {
        let (Some(index), Some(current)) = (queue.current_index(), queue.current()) else {
            return false;
        };
        let remaining = queue.len().saturating_sub(index + 1);
        !self.refilling
            && queue.repeat() == RepeatMode::Off
            && remaining <= REFILL_AT_REMAINING
            && self.paused_at != Some(current.entry_id)
    }

    fn pause(&mut self, queue: &Queue) {
        self.refilling = false;
        self.paused_at = queue.current().map(|e| e.entry_id);
    }
}

fn only_new(batch: Vec<Track>, seen: &mut HashSet<TrackId>) -> Vec<Track> {
    batch
        .into_iter()
        .filter(|t| seen.insert(t.id.clone()))
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;
    use core_domain::{DataOrigin, ProviderId};
    use core_queue::AdvanceReason;

    fn tracks(ids: std::ops::Range<u32>) -> Vec<Track> {
        ids.map(|n| Track {
            id: TrackId::new(ProviderId::deezer(), n.to_string()).unwrap(),
            title: format!("Song {n}"),
            artist: "Artist".into(),
            album: String::new(),
            duration_ms: 1000,
            artwork_url: None,
            playback_uri: None,
            is_preview: false,
            origin: DataOrigin::Real,
        })
        .collect()
    }

    fn started(count: u32) -> (Queue, FlowState) {
        let mut queue = Queue::default();
        let mut state = FlowState::default();
        assert!(state.start(&mut queue, FlowVariety::mix(), tracks(0..count)));
        (queue, state)
    }

    #[test]
    fn refill_is_due_at_five_remaining_and_claimed_once() {
        let (mut queue, mut state) = started(7);
        assert!(state.begin_refill(&queue).is_none(), "6 remain");
        queue.advance(AdvanceReason::UserSkip);
        let (id, variety) = state.begin_refill(&queue).expect("5 remain");
        assert_eq!(variety, "mix");
        assert!(state.begin_refill(&queue).is_none(), "already running");

        let result = state.finish_refill(&mut queue, id, tracks(5..12));
        assert_eq!((result.appended, result.fetch_again), (5, false));
        assert_eq!(queue.len(), 12);
        assert!(state.begin_refill(&queue).is_none(), "10 remain");
    }

    #[test]
    fn no_refill_while_repeating() {
        let (mut queue, mut state) = started(3);
        for mode in [RepeatMode::One, RepeatMode::All] {
            queue.set_repeat(mode);
            assert!(state.begin_refill(&queue).is_none(), "{mode:?}");
        }
        queue.set_repeat(RepeatMode::Off);
        assert!(state.begin_refill(&queue).is_some());
    }

    #[test]
    fn two_batches_without_new_tracks_pause_until_the_track_changes() {
        let (mut queue, mut state) = started(3);
        let (id, _) = state.begin_refill(&queue).unwrap();
        assert!(
            state
                .finish_refill(&mut queue, id, tracks(0..3))
                .fetch_again
        );
        assert!(!state.finish_refill(&mut queue, id, Vec::new()).fetch_again);
        assert!(state.begin_refill(&queue).is_none(), "paused");
        queue.advance(AdvanceReason::TrackEnded);
        assert!(state.begin_refill(&queue).is_some());
    }

    #[test]
    fn failed_refill_waits_for_the_next_track() {
        let (mut queue, mut state) = started(3);
        let (id, _) = state.begin_refill(&queue).unwrap();
        state.cancel_refill(&queue, id);
        assert!(state.begin_refill(&queue).is_none());
        queue.advance(AdvanceReason::TrackEnded);
        assert!(state.begin_refill(&queue).is_some());
    }

    #[test]
    fn late_batch_for_an_ended_session_is_dropped() {
        let (mut queue, mut state) = started(3);
        let (old, _) = state.begin_refill(&queue).unwrap();
        assert!(state.start(&mut queue, FlowVariety::mix(), tracks(50..52)));
        assert_eq!(
            state.finish_refill(&mut queue, old, tracks(9..12)).appended,
            0
        );
        assert_eq!(queue.len(), 2);
        state.end();
        assert_eq!(
            state.finish_refill(&mut queue, old, tracks(9..12)).appended,
            0
        );
        assert!(state.begin_refill(&queue).is_none());
    }

    #[test]
    fn removed_tracks_do_not_come_back() {
        let (mut queue, mut state) = started(3);
        let removed = queue.entries()[2].entry_id;
        queue.remove(removed);
        let (id, _) = state.begin_refill(&queue).unwrap();
        assert_eq!(
            state.finish_refill(&mut queue, id, tracks(2..4)).appended,
            1
        );
    }

    #[test]
    fn empty_first_batch_leaves_queue_and_session_alone() {
        let (mut queue, mut state) = started(3);
        assert!(!state.start(&mut queue, FlowVariety::mix(), Vec::new()));
        assert_eq!(queue.len(), 3);
        assert!(state.variety().is_some());
    }
}
