//! Classification of platform audio files into user-owned device music and
//! tracks downloaded by this app.

/// Where a local audio file came from.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum LocalMediaSource {
    Device,
    AppDownload,
}

/// Folders (lowercase, `/`-wrapped) that hold files downloaded by this app.
/// `plasmawave` is the folder used under the app's former name.
const DOWNLOAD_FOLDERS: [&str; 2] = ["/music/kawaiideezer/", "/music/plasmawave/"];

/// Classifies a platform audio file.
///
/// `relative_path` is the MediaStore `RELATIVE_PATH` (API 29+) or the absolute
/// `DATA` path (API 26-28). When a path is known it is authoritative; only
/// without one does the download file-name pattern `[<digits>].<ext>` decide.
pub fn classify_local_media(
    relative_path: Option<&str>,
    file_name: Option<&str>,
) -> LocalMediaSource {
    match relative_path.map(str::trim).filter(|p| !p.is_empty()) {
        Some(path) => {
            let normalized = format!("/{}/", path.replace('\\', "/").to_lowercase());
            if DOWNLOAD_FOLDERS.iter().any(|f| normalized.contains(f)) {
                LocalMediaSource::AppDownload
            } else {
                LocalMediaSource::Device
            }
        }
        None if file_name.is_some_and(has_download_id_suffix) => LocalMediaSource::AppDownload,
        None => LocalMediaSource::Device,
    }
}

/// True for names ending in `[<digits>].<ext>` with a 1-5 character
/// alphanumeric extension, as written by the download worker.
fn has_download_id_suffix(name: &str) -> bool {
    let Some((stem, ext)) = name.rsplit_once('.') else {
        return false;
    };
    if ext.is_empty() || ext.len() > 5 || !ext.chars().all(|c| c.is_ascii_alphanumeric()) {
        return false;
    }
    let Some(inner) = stem.strip_suffix(']') else {
        return false;
    };
    let Some((_, digits)) = inner.rsplit_once('[') else {
        return false;
    };
    !digits.is_empty() && digits.chars().all(|c| c.is_ascii_digit())
}

#[cfg(test)]
mod tests {
    use super::*;
    use LocalMediaSource::*;

    #[test]
    fn download_folders_case_insensitive_and_legacy() {
        assert_eq!(
            classify_local_media(Some("Music/KawaiiDeezer/"), Some("a [1].flac")),
            AppDownload
        );
        assert_eq!(
            classify_local_media(Some("MUSIC/kawaiideezer/Rock/"), Some("a.flac")),
            AppDownload
        );
        assert_eq!(
            classify_local_media(Some("Music/PlasmaWave/"), Some("a.mp3")),
            AppDownload
        );
    }

    #[test]
    fn bracketed_device_file_is_device() {
        assert_eq!(
            classify_local_media(Some("Music/"), Some("Artist - Song [Live].mp3")),
            Device
        );
        assert_eq!(
            classify_local_media(Some("Download/"), Some("x [123].mp3")),
            Device
        );
    }

    #[test]
    fn absolute_data_path_is_normalized() {
        assert_eq!(
            classify_local_media(
                Some("/storage/emulated/0/Music/KawaiiDeezer/x [5].flac"),
                None
            ),
            AppDownload
        );
        assert_eq!(
            classify_local_media(Some("/storage/1A2B-3C4D/Music/song.mp3"), None),
            Device
        );
    }

    #[test]
    fn no_path_falls_back_to_file_name() {
        assert_eq!(
            classify_local_media(None, Some("A - B [3135556].flac")),
            AppDownload
        );
        assert_eq!(
            classify_local_media(Some("  "), Some("A - B [Live].flac")),
            Device
        );
        assert_eq!(classify_local_media(None, None), Device);
    }

    #[test]
    fn similar_folder_name_is_device() {
        assert_eq!(
            classify_local_media(Some("Music/KawaiiDeezerBackup/"), Some("a [1].mp3")),
            Device
        );
    }
}
