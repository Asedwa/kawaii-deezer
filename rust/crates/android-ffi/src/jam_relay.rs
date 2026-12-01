//! End-to-end protection for Jam messages sent through public MQTT brokers.
//!
//! The relay brokers are shared with the whole internet, so anyone can subscribe
//! to wildcard topics. Every value that is published must therefore be useless
//! without the Jam code:
//! - The topic name is derived from the code with a slow KDF, so wildcard
//!   subscribers cannot read the code from the topic.
//! - Payloads are sealed with AES-256-GCM using a key derived from the same code,
//!   so state cannot be read and commands cannot be forged without the code.
//! - Command payloads carry a timestamp and their nonce is remembered, so a
//!   captured command cannot be replayed later.

use std::collections::{HashSet, VecDeque};
use std::num::NonZeroU32;
use std::sync::{Arc, Mutex};

use base64::engine::general_purpose::URL_SAFE_NO_PAD;
use base64::Engine as _;
use ring::aead::{Aad, LessSafeKey, Nonce, UnboundKey, AES_256_GCM, NONCE_LEN};
use ring::rand::{SecureRandom, SystemRandom};

use crate::{FfiError, FfiResult};

const PAYLOAD_PREFIX: &str = "v2.";
const KDF_SALT: &[u8] = b"plasmawave/jam/relay/v2";
const KDF_ITERATIONS: u32 = 100_000;
const TOPIC_ID_BYTES: usize = 16;
const TIMESTAMP_BYTES: usize = 8;
/// Upper bound for an encoded payload; matches the MQTT client's packet limit.
const MAX_ENCODED_PAYLOAD_CHARS: usize = 512 * 1024;
const REPLAY_CACHE_CAPACITY: usize = 512;

/// Which relay channel a payload belongs to. Bound into the AEAD associated data
/// so a sealed state message cannot be replayed as a command or vice versa.
#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum JamRelayChannel {
    State,
    Command,
}

impl JamRelayChannel {
    fn label(self) -> &'static str {
        match self {
            Self::State => "state",
            Self::Command => "cmd",
        }
    }
}

#[derive(Default)]
struct ReplayCache {
    order: VecDeque<[u8; NONCE_LEN]>,
    seen: HashSet<[u8; NONCE_LEN]>,
}

impl ReplayCache {
    /// Records `nonce` and returns false when it was already seen.
    fn insert(&mut self, nonce: [u8; NONCE_LEN]) -> bool {
        if !self.seen.insert(nonce) {
            return false;
        }
        self.order.push_back(nonce);
        while self.order.len() > REPLAY_CACHE_CAPACITY {
            if let Some(old) = self.order.pop_front() {
                self.seen.remove(&old);
            }
        }
        true
    }
}

/// Per-session relay cipher derived from a Jam code. Derivation is deliberately
/// slow (PBKDF2), so construct it off the UI thread and reuse it for the session.
#[derive(uniffi::Object)]
pub struct JamRelayCipher {
    key: LessSafeKey,
    topic_id: String,
    rng: SystemRandom,
    replay: Mutex<ReplayCache>,
}

fn op_err(reason: &str) -> FfiError {
    FfiError::OperationFailed {
        reason: reason.to_owned(),
    }
}

fn is_valid_jam_code(code: &str) -> bool {
    (4..=12).contains(&code.len())
        && code
            .bytes()
            .all(|b| b.is_ascii_uppercase() || b.is_ascii_digit())
}

#[uniffi::export]
impl JamRelayCipher {
    #[uniffi::constructor]
    pub fn new(jam_code: String) -> FfiResult<Arc<Self>> {
        let code = jam_code.trim().to_ascii_uppercase();
        if !is_valid_jam_code(&code) {
            return Err(op_err("Geçersiz Jam kodu"));
        }
        let iterations =
            NonZeroU32::new(KDF_ITERATIONS).ok_or_else(|| op_err("Geçersiz KDF ayarı"))?;
        let mut derived = [0u8; 32 + TOPIC_ID_BYTES];
        ring::pbkdf2::derive(
            ring::pbkdf2::PBKDF2_HMAC_SHA256,
            iterations,
            KDF_SALT,
            code.as_bytes(),
            &mut derived,
        );
        let (key_bytes, topic_bytes) = derived.split_at(32);
        let unbound = UnboundKey::new(&AES_256_GCM, key_bytes)
            .map_err(|_| op_err("Jam anahtarı oluşturulamadı"))?;
        Ok(Arc::new(Self {
            key: LessSafeKey::new(unbound),
            topic_id: hex::encode(topic_bytes),
            rng: SystemRandom::new(),
            replay: Mutex::new(ReplayCache::default()),
        }))
    }

    /// MQTT topic for the given channel. Contains no part of the Jam code.
    pub fn topic(&self, channel: JamRelayChannel) -> String {
        format!("plasmawave/jam/v2/{}/{}", self.topic_id, channel.label())
    }

    /// Encrypts and authenticates `plaintext` for `channel`.
    pub fn seal(
        &self,
        channel: JamRelayChannel,
        plaintext: String,
        now_ms: u64,
    ) -> FfiResult<String> {
        let mut nonce_bytes = [0u8; NONCE_LEN];
        self.rng
            .fill(&mut nonce_bytes)
            .map_err(|_| op_err("Rastgele sayı üretilemedi"))?;

        let mut buf = Vec::with_capacity(TIMESTAMP_BYTES + plaintext.len() + AES_256_GCM.tag_len());
        buf.extend_from_slice(&now_ms.to_be_bytes());
        buf.extend_from_slice(plaintext.as_bytes());

        self.key
            .seal_in_place_append_tag(
                Nonce::assume_unique_for_key(nonce_bytes),
                Aad::from(self.aad(channel)),
                &mut buf,
            )
            .map_err(|_| op_err("Jam mesajı şifrelenemedi"))?;

        let mut packed = Vec::with_capacity(NONCE_LEN + buf.len());
        packed.extend_from_slice(&nonce_bytes);
        packed.extend_from_slice(&buf);
        Ok(format!(
            "{PAYLOAD_PREFIX}{}",
            URL_SAFE_NO_PAD.encode(packed)
        ))
    }

    /// Verifies and decrypts a payload. Returns `None` for anything that is not a
    /// valid message for this session: wrong key, tampered, malformed, too old
    /// (when `max_age_ms` is set) or already seen (command channel).
    pub fn open(
        &self,
        channel: JamRelayChannel,
        payload: String,
        now_ms: u64,
        max_age_ms: Option<u64>,
    ) -> Option<String> {
        if payload.len() > MAX_ENCODED_PAYLOAD_CHARS {
            return None;
        }
        let encoded = payload.strip_prefix(PAYLOAD_PREFIX)?;
        let mut packed = URL_SAFE_NO_PAD.decode(encoded).ok()?;
        if packed.len() < NONCE_LEN + TIMESTAMP_BYTES + AES_256_GCM.tag_len() {
            return None;
        }
        let mut ciphertext = packed.split_off(NONCE_LEN);
        let nonce_bytes: [u8; NONCE_LEN] = packed.as_slice().try_into().ok()?;

        let plain = self
            .key
            .open_in_place(
                Nonce::assume_unique_for_key(nonce_bytes),
                Aad::from(self.aad(channel)),
                &mut ciphertext,
            )
            .ok()?;

        let (ts_bytes, body) = plain.split_at(TIMESTAMP_BYTES);
        let sent_ms = u64::from_be_bytes(ts_bytes.try_into().ok()?);
        if let Some(max_age) = max_age_ms {
            if now_ms.abs_diff(sent_ms) > max_age {
                return None;
            }
        }
        let text = std::str::from_utf8(body).ok()?.to_owned();

        if channel == JamRelayChannel::Command {
            let mut cache = self.replay.lock().ok()?;
            if !cache.insert(nonce_bytes) {
                return None;
            }
        }
        Some(text)
    }
}

impl JamRelayCipher {
    fn aad(&self, channel: JamRelayChannel) -> Vec<u8> {
        format!("plasmawave-jam-v2|{}|{}", channel.label(), self.topic_id).into_bytes()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn round_trip_and_rejections() {
        let a = JamRelayCipher::new("ab12cd".into()).unwrap();
        let b = JamRelayCipher::new("AB12CD".into()).unwrap();
        let other = JamRelayCipher::new("ZZ99ZZ".into()).unwrap();

        assert_eq!(
            a.topic(JamRelayChannel::State),
            b.topic(JamRelayChannel::State)
        );
        assert!(!a.topic(JamRelayChannel::State).contains("AB12CD"));
        assert_ne!(
            a.topic(JamRelayChannel::State),
            other.topic(JamRelayChannel::State)
        );

        let sealed = a
            .seal(JamRelayChannel::Command, "{\"x\":1}".into(), 1_000)
            .unwrap();
        assert!(other
            .open(JamRelayChannel::Command, sealed.clone(), 1_000, None)
            .is_none());
        assert!(b
            .open(JamRelayChannel::State, sealed.clone(), 1_000, None)
            .is_none());
        assert!(b
            .open(
                JamRelayChannel::Command,
                sealed.clone(),
                999_999,
                Some(60_000)
            )
            .is_none());
        assert_eq!(
            b.open(
                JamRelayChannel::Command,
                sealed.clone(),
                1_000,
                Some(60_000)
            )
            .as_deref(),
            Some("{\"x\":1}")
        );
        // Replay of the same command is rejected.
        assert!(b
            .open(JamRelayChannel::Command, sealed, 1_000, Some(60_000))
            .is_none());

        assert!(JamRelayCipher::new("bad code!".into()).is_err());
    }
}
