//! UniFFI surface for choosing between downloaded copies of a track.

use core_downloads::{DownloadFormat, DownloadedCopy};

#[derive(Debug, Clone, Copy, PartialEq, Eq, uniffi::Enum)]
pub enum FfiDownloadFormat {
    Mp3Kbps128,
    Mp3Kbps320,
    Flac,
}

impl From<DownloadFormat> for FfiDownloadFormat {
    fn from(f: DownloadFormat) -> Self {
        match f {
            DownloadFormat::Mp3Kbps128 => Self::Mp3Kbps128,
            DownloadFormat::Mp3Kbps320 => Self::Mp3Kbps320,
            DownloadFormat::Flac => Self::Flac,
        }
    }
}

impl From<FfiDownloadFormat> for DownloadFormat {
    fn from(f: FfiDownloadFormat) -> Self {
        match f {
            FfiDownloadFormat::Mp3Kbps128 => Self::Mp3Kbps128,
            FfiDownloadFormat::Mp3Kbps320 => Self::Mp3Kbps320,
            FfiDownloadFormat::Flac => Self::Flac,
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiDownloadedCopy {
    pub recorded: FfiDownloadFormat,
    pub mime_type: Option<String>,
    pub uri: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiRankedCopy {
    /// Position in the list passed to `rank_downloaded_copies`.
    pub index: u32,
    pub format: FfiDownloadFormat,
}

/// Orders copies of one track best first, with each file's actual format.
#[uniffi::export]
pub fn rank_downloaded_copies(copies: Vec<FfiDownloadedCopy>) -> Vec<FfiRankedCopy> {
    let copies: Vec<_> = copies
        .iter()
        .map(|c| DownloadedCopy {
            recorded: c.recorded.into(),
            mime_type: c.mime_type.as_deref(),
            uri: &c.uri,
        })
        .collect();
    core_downloads::rank_downloaded_copies(&copies)
        .into_iter()
        .map(|(index, format)| FfiRankedCopy {
            index: index as u32,
            format: format.into(),
        })
        .collect()
}
