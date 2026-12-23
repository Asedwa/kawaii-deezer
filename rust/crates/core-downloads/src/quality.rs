//! Picks the best copy when one track was downloaded more than once.

/// Audio formats the download worker can save, worst first so that the derived
/// ordering ranks quality.
#[derive(Debug, Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
pub enum DownloadFormat {
    Mp3Kbps128,
    Mp3Kbps320,
    Flac,
}

/// A completed download as recorded, plus what the platform knows of its file.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct DownloadedCopy<'a> {
    pub recorded: DownloadFormat,
    pub mime_type: Option<&'a str>,
    pub uri: &'a str,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
enum Container {
    Flac,
    Mp3,
}

impl DownloadedCopy<'_> {
    fn container(&self) -> Option<Container> {
        let from_mime =
            self.mime_type
                .and_then(|mime| match mime.trim().to_ascii_lowercase().as_str() {
                    "audio/flac" | "audio/x-flac" => Some(Container::Flac),
                    "audio/mpeg" | "audio/mp3" => Some(Container::Mp3),
                    _ => None,
                });
        from_mime.or_else(|| {
            let (_, extension) = self.uri.rsplit_once('.')?;
            match extension.to_ascii_lowercase().as_str() {
                "flac" => Some(Container::Flac),
                "mp3" => Some(Container::Mp3),
                _ => None,
            }
        })
    }

    /// The format of the file itself. Older records kept the requested FLAC
    /// quality even when only an MP3 was available, so the container wins.
    /// Such a fallback tried 320 kbps first, hence the assumed bitrate.
    pub fn actual_format(&self) -> DownloadFormat {
        match (self.container(), self.recorded) {
            (Some(Container::Flac), _) => DownloadFormat::Flac,
            (Some(Container::Mp3), DownloadFormat::Flac) => DownloadFormat::Mp3Kbps320,
            (_, recorded) => recorded,
        }
    }
}

/// Orders copies of one track best first, as `(index into copies, format)`.
/// Copies of equal quality keep their given order.
pub fn rank_downloaded_copies(copies: &[DownloadedCopy<'_>]) -> Vec<(usize, DownloadFormat)> {
    let mut ranked: Vec<_> = copies
        .iter()
        .enumerate()
        .map(|(index, copy)| (index, copy.actual_format()))
        .collect();
    ranked.sort_by_key(|&(_, format)| std::cmp::Reverse(format));
    ranked
}

#[cfg(test)]
mod tests {
    use super::*;
    use DownloadFormat::*;

    fn copy<'a>(
        recorded: DownloadFormat,
        mime_type: Option<&'a str>,
        uri: &'a str,
    ) -> DownloadedCopy<'a> {
        DownloadedCopy {
            recorded,
            mime_type,
            uri,
        }
    }

    #[test]
    fn flac_wins_over_an_earlier_mp3() {
        let copies = [
            copy(Mp3Kbps128, Some("audio/mpeg"), "content://media/1"),
            copy(Mp3Kbps320, Some("audio/mpeg"), "content://media/2"),
            copy(Flac, Some("audio/flac"), "content://media/3"),
        ];
        assert_eq!(
            rank_downloaded_copies(&copies),
            vec![(2, Flac), (1, Mp3Kbps320), (0, Mp3Kbps128)]
        );
    }

    #[test]
    fn mislabelled_mp3_does_not_beat_real_flac() {
        let copies = [
            copy(Flac, Some("audio/mpeg"), "content://media/1"),
            copy(Flac, None, "file:///Music/KawaiiDeezer/a%20[1].FLAC"),
        ];
        assert_eq!(
            rank_downloaded_copies(&copies),
            vec![(1, Flac), (0, Mp3Kbps320)]
        );
    }

    #[test]
    fn unknown_container_trusts_the_record_and_ties_keep_order() {
        let copies = [
            copy(Mp3Kbps320, None, "content://media/1"),
            copy(Mp3Kbps320, Some("audio/mpeg"), "content://media/2"),
        ];
        assert_eq!(
            rank_downloaded_copies(&copies),
            vec![(0, Mp3Kbps320), (1, Mp3Kbps320)]
        );
        assert!(rank_downloaded_copies(&[]).is_empty());
    }
}
