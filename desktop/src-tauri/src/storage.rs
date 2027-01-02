use axum::http::HeaderMap;
use serde::{Deserialize, Serialize};
use std::{
    fs, io,
    path::{Path, PathBuf},
    time::{SystemTime, UNIX_EPOCH},
};

#[derive(Clone, Copy, Default, Serialize, Deserialize, PartialEq, Eq, Debug)]
#[serde(rename_all = "lowercase")]
pub enum Layout {
    #[default]
    Flat,
    Year,
    Month,
    Album,
}

impl Layout {
    pub fn key(self) -> &'static str {
        match self {
            Self::Flat => "flat",
            Self::Year => "year",
            Self::Month => "month",
            Self::Album => "album",
        }
    }

    pub fn load(value: &str) -> Self {
        match value {
            "year" => Self::Year,
            "month" => Self::Month,
            "album" => Self::Album,
            _ => Self::Flat,
        }
    }

    pub fn directory(self, modified: SystemTime, headers: &HeaderMap) -> io::Result<String> {
        match self {
            Self::Flat => Ok(String::new()),
            Self::Album => {
                let raw = headers
                    .get("x-swipe-album")
                    .and_then(|h| h.to_str().ok())
                    .unwrap_or("");
                let decoded = percent_encoding::percent_decode_str(raw).decode_utf8_lossy();
                let name: String = decoded
                    .chars()
                    .take(60)
                    .map(|c| {
                        if c.is_control() || r#"/\:*?"<>|"#.contains(c) {
                            '_'
                        } else {
                            c
                        }
                    })
                    .collect();
                let label = name.trim_matches([' ', '.']);
                Ok(format!(
                    "Album - {}",
                    if label.is_empty() { "Other" } else { label }
                ))
            }
            Self::Year | Self::Month => {
                let secs = modified
                    .duration_since(UNIX_EPOCH)
                    .map_err(io::Error::other)?
                    .as_secs();
                let offset = headers
                    .get("x-swipe-offset")
                    .and_then(|v| v.to_str().ok()?.parse::<i64>().ok())
                    .filter(|v| (-840..=840).contains(v))
                    .unwrap_or(0);
                let date = time::OffsetDateTime::from_unix_timestamp(secs as i64 + offset * 60)
                    .map_err(io::Error::other)?;
                if self == Self::Year {
                    Ok(date.year().to_string())
                } else {
                    Ok(format!("{}-{:02}", date.year(), date.month() as u8))
                }
            }
        }
    }
}

// Only traverse the one level used by the app. Reject symlinks and Windows junctions.
pub fn ordinary(meta: &fs::Metadata) -> bool {
    #[cfg(windows)]
    {
        use std::os::windows::fs::MetadataExt;
        if meta.file_attributes() & 0x400 != 0 {
            return false;
        }
    }
    !meta.is_symlink()
}

pub fn managed(name: &str) -> bool {
    if name.starts_with("Album - ") {
        return true;
    }
    let (year, month) = name
        .split_once('-')
        .map_or((name, None), |(y, m)| (y, Some(m)));
    year.len() == 4
        && year.bytes().all(|b| b.is_ascii_digit())
        && month
            .is_none_or(|m| m.len() == 2 && m.parse::<u8>().is_ok_and(|v| (1..=12).contains(&v)))
}

pub fn destination(root: &Path, child: &str, bytes: u64) -> io::Result<PathBuf> {
    let mut path = root.to_owned();
    if !child.is_empty() {
        if !managed(child) || child.contains(['/', '\\']) {
            return Err(io::Error::other("Invalid folder"));
        }
        path.push(child);
        if let Err(e) = fs::create_dir(&path)
            && e.kind() != io::ErrorKind::AlreadyExists
        {
            return Err(e);
        }
        let meta = fs::symlink_metadata(&path)?;
        if !meta.is_dir() || !ordinary(&meta) {
            return Err(io::Error::other("Unsafe backup folder"));
        }
        #[cfg(unix)]
        fs::File::open(root)?.sync_all()?;
    }
    if fs2::available_space(&path).is_ok_and(|free| free < bytes) {
        return Err(io::Error::other("Not enough space for this file"));
    }
    Ok(path)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn date_boundary_and_album_names() {
        let mut h = HeaderMap::new();
        let date = UNIX_EPOCH + std::time::Duration::from_secs(1735689600);
        assert_eq!(Layout::Year.directory(date, &h).unwrap(), "2025");
        h.insert("x-swipe-offset", "-60".parse().unwrap());
        assert_eq!(Layout::Month.directory(date, &h).unwrap(), "2024-12");
        h.insert("x-swipe-album", "..%2F..%5CCamera%3A%20".parse().unwrap());
        let name = Layout::Album.directory(date, &h).unwrap();
        assert!(managed(&name) && !name.contains(['/', '\\', ':']));
        let dir = tempfile::tempdir().unwrap();
        assert_eq!(
            destination(dir.path(), &name, 1).unwrap().parent(),
            Some(dir.path())
        );
        assert!(destination(dir.path(), "../outside", 1).is_err());
        assert!(destination(dir.path(), "", u64::MAX).is_err());
    }
    #[cfg(unix)]
    #[test]
    fn never_write_through_an_album_link() {
        let dir = tempfile::tempdir().unwrap();
        std::os::unix::fs::symlink(dir.path(), dir.path().join("2025")).unwrap();
        assert!(destination(dir.path(), "2025", 1).is_err());
    }
}
