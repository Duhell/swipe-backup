use crate::{meter::Meter, storage, trust::Trust};
use axum::{
    Json, Router,
    body::Body,
    extract::{ConnectInfo, Path, State},
    http::{HeaderMap, StatusCode as Status},
    response::Html,
    routing::{get, post},
};
use futures_util::StreamExt;
use serde::Serialize;
use sha2::{Digest, Sha256};
use std::{
    collections::VecDeque,
    io,
    net::{IpAddr, SocketAddr},
    path::PathBuf,
    sync::{Arc, Mutex},
    time::{Duration, Instant, SystemTime, UNIX_EPOCH},
};
use tempfile::NamedTempFile;
use tokio::{io::AsyncWriteExt, time::timeout};

#[derive(Clone, Serialize)]
pub struct Receipt {
    saved: bool,
    duplicate: bool,
    sha256: String,
    name: String,
    bytes: u64,
    received: u64,
}

pub struct Receiver {
    pub id: String,
    pub layout: Mutex<storage::Layout>,
    pub phone: Mutex<Option<(Instant, u64)>>,
    pub meter: Meter,
    pub folder: Mutex<PathBuf>,
    pub recent: Mutex<VecDeque<Receipt>>,
    pub trust: Mutex<Trust>,
    pub paired: Mutex<bool>,
    publish: Mutex<()>,
}

impl Receiver {
    pub fn new(folder: PathBuf) -> Self {
        Self {
            id: format!(
                "{:016x}{:016x}",
                getrandom::u64().unwrap(),
                getrandom::u64().unwrap()
            ),
            layout: Mutex::default(),
            phone: Mutex::default(),
            meter: Meter::default(),
            folder: Mutex::new(folder),
            recent: Mutex::default(),
            trust: Mutex::default(),
            paired: Mutex::default(),
            publish: Mutex::default(),
        }
    }

    fn authorize(&self, headers: &HeaderMap) -> Result<(), Status> {
        if !self.trust.lock().unwrap().authorized(headers) {
            return Err(Status::UNAUTHORIZED);
        }
        if let Some(id) = headers.get("x-swipe-receiver")
            && id.as_bytes() != self.id.as_bytes()
        {
            return Err(Status::CONFLICT);
        }
        Ok(())
    }
}

pub fn public_routes(certificate: Vec<u8>) -> Router {
    Router::new()
        .route("/android", get(android))
        .route("/SwipeBackup.apk", get(installer))
        .route(
            "/certificate",
            get(
                move |ConnectInfo(peer): ConnectInfo<SocketAddr>| async move {
                    if !is_local(peer.ip()) {
                        return Err(Status::FORBIDDEN);
                    }
                    Ok(([("cache-control", "no-store")], certificate))
                },
            ),
        )
}

pub fn secure_routes(receiver: Arc<Receiver>) -> Router {
    Router::new()
        .route("/v1/enroll", post(enroll))
        .route("/v1/pair", get(pair))
        .route("/v1/duplicates/{bytes}", post(duplicate))
        .route("/v1/files/{name}", post(upload))
        .with_state(receiver)
}

const APK: &[u8] = include_bytes!(concat!(env!("OUT_DIR"), "/SwipeBackup.apk"));

pub fn has_installer() -> bool {
    !APK.is_empty()
}

async fn android(ConnectInfo(peer): ConnectInfo<SocketAddr>) -> Result<Html<String>, Status> {
    if !is_local(peer.ip()) {
        return Err(Status::FORBIDDEN);
    }
    Ok(Html(include_str!("android.html").replace(
        "__APK_AVAILABLE__",
        &has_installer().to_string(),
    )))
}

async fn installer(
    ConnectInfo(peer): ConnectInfo<SocketAddr>,
) -> Result<axum::response::Response, Status> {
    if !is_local(peer.ip()) {
        return Err(Status::FORBIDDEN);
    }
    if !has_installer() {
        return Err(Status::NOT_FOUND);
    }
    Ok(axum::response::Response::builder()
        .header("Content-Type", "application/vnd.android.package-archive")
        .header(
            "Content-Disposition",
            "attachment; filename=SwipeBackup.apk",
        )
        .header("Cache-Control", "no-store")
        .body(Body::from(APK))
        .unwrap())
}

pub fn is_local(ip: IpAddr) -> bool {
    matches!(ip, IpAddr::V4(v4) if v4.is_loopback() || v4.is_private() || v4.is_link_local())
}

fn media_name(name: &str) -> bool {
    if name.starts_with(['.', ' '])
        || name
            .chars()
            .any(|c| c.is_control() || r#"/\:*?"<>|"#.contains(c))
    {
        return false;
    }
    let base = name
        .split('.')
        .next()
        .unwrap()
        .trim_end()
        .to_ascii_uppercase();
    if matches!(base.as_str(), "CON" | "NUL" | "PRN" | "AUX")
        || ((base.starts_with("COM") || base.starts_with("LPT"))
            && base.len() == 4
            && base.as_bytes()[3].is_ascii_digit())
    {
        return false;
    }
    name.rsplit_once('.').is_some_and(|(_, ext)| {
        matches!(
            ext.to_ascii_lowercase().as_str(),
            "jpg"
                | "jpeg"
                | "png"
                | "gif"
                | "webp"
                | "heic"
                | "heif"
                | "avif"
                | "dng"
                | "bmp"
                | "tiff"
                | "tif"
                | "mp4"
                | "mov"
                | "m4v"
                | "mkv"
                | "avi"
                | "webm"
                | "3gp"
                | "3gpp"
                | "mts"
        )
    })
}

fn number(headers: &HeaderMap, key: &str) -> Result<u64, Status> {
    headers
        .get(key)
        .and_then(|v| v.to_str().ok()?.parse().ok())
        .ok_or(Status::BAD_REQUEST)
}

fn storage_error(error: io::Error) -> Status {
    eprintln!("Backup write failed: {error}");
    Status::INSUFFICIENT_STORAGE
}

async fn enroll(
    ConnectInfo(peer): ConnectInfo<SocketAddr>,
    State(receiver): State<Arc<Receiver>>,
    headers: HeaderMap,
) -> Result<(Status, HeaderMap), Status> {
    if !is_local(peer.ip()) {
        return Err(Status::FORBIDDEN);
    }
    let pin = headers
        .get("x-swipe-pin")
        .and_then(|s| s.to_str().ok())
        .unwrap_or("");
    let name = headers
        .get("x-swipe-phone")
        .and_then(|s| s.to_str().ok())
        .unwrap_or("");
    let (token, id) = receiver.trust.lock().unwrap().enroll(pin, name)?;
    let mut out = HeaderMap::new();
    out.insert("cache-control", "no-store".parse().unwrap());
    out.insert("x-swipe-token", token.parse().unwrap());
    out.insert("x-swipe-device", id.parse().unwrap());
    Ok((Status::NO_CONTENT, out))
}

async fn pair(
    ConnectInfo(peer): ConnectInfo<SocketAddr>,
    State(receiver): State<Arc<Receiver>>,
    headers: HeaderMap,
) -> Result<(Status, HeaderMap), Status> {
    if !is_local(peer.ip()) {
        return Err(Status::FORBIDDEN);
    }
    receiver.authorize(&headers)?;
    *receiver.paired.lock().unwrap() = true;
    if let Ok(free) = number(&headers, "x-swipe-phone-free") {
        *receiver.phone.lock().unwrap() = Some((Instant::now(), free));
    }
    let mut out = HeaderMap::new();
    out.insert("x-swipe-checksum", "sha256".parse().unwrap());
    out.insert("x-swipe-receiver", receiver.id.parse().unwrap());
    out.insert("cache-control", "no-store".parse().unwrap());
    let folder = receiver.folder.lock().unwrap().clone();
    if let Ok(Ok(free)) = tokio::task::spawn_blocking(move || fs2::available_space(folder)).await {
        out.insert("x-swipe-free", free.into());
    }
    Ok((Status::NO_CONTENT, out))
}

// A size match is only a hint. Read the actual file on every positive result,
// including fresh checks before the phone removes any original.
fn find_copy(folder: &std::path::Path, bytes: u64, hash: &str) -> io::Result<Option<String>> {
    if let Some(found) = find_in(folder, bytes, hash)? {
        return Ok(Some(found));
    }
    for entry in std::fs::read_dir(folder)?.flatten() {
        let Ok(name) = entry.file_name().into_string() else {
            continue;
        };
        if storage::managed(&name)
            && entry
                .metadata()
                .is_ok_and(|m| m.is_dir() && storage::ordinary(&m))
            && let Ok(Some(found)) = find_in(&entry.path(), bytes, hash)
        {
            return Ok(Some(format!("{name}/{found}")));
        }
    }
    Ok(None)
}

fn find_in(folder: &std::path::Path, bytes: u64, hash: &str) -> io::Result<Option<String>> {
    for entry in std::fs::read_dir(folder)?.flatten() {
        let Ok(name) = entry.file_name().into_string() else {
            continue;
        };
        if !media_name(&name) || !entry.file_type().is_ok_and(|t| t.is_file()) {
            continue;
        }
        let Ok(before) = entry.metadata() else {
            continue;
        };
        if !storage::ordinary(&before) || before.len() != bytes {
            continue;
        }
        let Ok(mut file) = std::fs::File::open(entry.path()) else {
            continue;
        };
        let mut digest = Sha256::new();
        if std::io::copy(&mut file, &mut digest).ok() != Some(bytes)
            || format!("{:x}", digest.finalize()) != hash
        {
            continue;
        }
        let after = std::fs::symlink_metadata(entry.path())?;
        if after.is_file() && after.len() == bytes && after.modified()? == before.modified()? {
            return Ok(Some(name));
        }
    }
    Ok(None)
}

async fn duplicate(
    ConnectInfo(peer): ConnectInfo<SocketAddr>,
    State(receiver): State<Arc<Receiver>>,
    Path(bytes): Path<u64>,
    headers: HeaderMap,
) -> Result<Status, Status> {
    if !is_local(peer.ip()) {
        return Err(Status::FORBIDDEN);
    }
    receiver.authorize(&headers)?;
    let hash = headers
        .get("x-swipe-sha256")
        .and_then(|v| v.to_str().ok())
        .ok_or(Status::BAD_REQUEST)?;
    if bytes == 0 || hash.len() != 64 || !hash.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err(Status::BAD_REQUEST);
    }
    let hash = hash.to_owned();
    let folder = receiver.folder.lock().unwrap().clone();
    let found = tokio::task::spawn_blocking(move || find_copy(&folder, bytes, &hash))
        .await
        .map_err(|_| Status::INTERNAL_SERVER_ERROR)?
        .map_err(storage_error)?;
    receiver.authorize(&headers)?;
    Ok(if found.is_some() {
        Status::NO_CONTENT
    } else {
        Status::NOT_FOUND
    })
}

async fn upload(
    ConnectInfo(peer): ConnectInfo<SocketAddr>,
    State(receiver): State<Arc<Receiver>>,
    Path(name): Path<String>,
    headers: HeaderMap,
    body: Body,
) -> Result<(Status, Json<Receipt>), Status> {
    if !is_local(peer.ip()) {
        return Err(Status::FORBIDDEN);
    }
    receiver.authorize(&headers)?;
    let bytes = number(&headers, "content-length")?;
    let modified = UNIX_EPOCH
        .checked_add(Duration::from_millis(number(&headers, "x-modified-ms")?))
        .ok_or(Status::BAD_REQUEST)?;
    if bytes == 0 || !media_name(&name) {
        return Err(Status::BAD_REQUEST);
    }

    let folder = receiver.folder.lock().unwrap().clone();
    let child = receiver
        .layout
        .lock()
        .unwrap()
        .directory(modified, &headers)
        .map_err(|_| Status::BAD_REQUEST)?;
    let root = folder.clone();
    let directory = child.clone();
    let (file, path) = tokio::task::spawn_blocking(move || {
        NamedTempFile::new_in(storage::destination(&folder, &directory, bytes)?)
    })
    .await
    .map_err(|_| Status::INTERNAL_SERVER_ERROR)?
    .map_err(storage_error)?
    .into_parts();
    let mut file = tokio::io::BufWriter::with_capacity(256 * 1024, tokio::fs::File::from_std(file));
    let transfer = receiver.meter.start(bytes);
    let mut stream = body.into_data_stream();
    let mut digest = Sha256::new();
    let mut total = 0;
    while let Some(chunk) = timeout(Duration::from_secs(60), stream.next())
        .await
        .map_err(|_| Status::REQUEST_TIMEOUT)?
    {
        let chunk = chunk.map_err(|_| Status::BAD_REQUEST)?;
        // Bound the amount of data we continue accepting after a phone is revoked.
        if (total >> 20) != ((total + chunk.len() as u64) >> 20) {
            receiver.authorize(&headers)?;
        }
        total += chunk.len() as u64;
        if total > bytes {
            return Err(Status::BAD_REQUEST);
        }
        file.write_all(&chunk).await.map_err(storage_error)?;
        digest.update(&chunk);
        transfer.update(total);
    }
    file.flush().await.map_err(storage_error)?;
    if total != bytes {
        return Err(Status::BAD_REQUEST);
    }

    receiver.authorize(&headers)?;
    let temp = NamedTempFile::from_parts(file.into_inner().into_std().await, path);
    let sha256 = format!("{:x}", digest.finalize());
    let hash = sha256.clone();
    let state = receiver.clone();
    let (saved_name, duplicate) = tokio::task::spawn_blocking(move || {
        // Serialize the lookup and publish step, never the network transfer.
        let _guard = state.publish.lock().unwrap();
        if let Some(existing) = find_copy(&root, bytes, &hash)? {
            return Ok((existing, true));
        }
        let saved = finish(temp, &name, modified, bytes)?;
        Ok((
            if child.is_empty() {
                saved
            } else {
                format!("{child}/{saved}")
            },
            false,
        ))
    })
    .await
    .map_err(|_| Status::INTERNAL_SERVER_ERROR)?
    .map_err(storage_error)?;
    receiver.authorize(&headers)?;
    let receipt = Receipt {
        saved: true,
        sha256,
        duplicate,
        name: saved_name,
        bytes,
        received: SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_secs(),
    };
    let mut recent = receiver.recent.lock().unwrap();
    recent.push_front(receipt.clone());
    recent.truncate(20);
    Ok((Status::CREATED, Json(receipt)))
}

// Publish only a complete, synced file. Never overwrite a concurrent upload.
fn finish(
    mut temp: NamedTempFile,
    name: &str,
    modified: SystemTime,
    bytes: u64,
) -> io::Result<String> {
    temp.as_file().set_modified(modified)?;
    temp.as_file().sync_all()?;
    if temp.as_file().metadata()?.len() != bytes {
        return Err(io::Error::other("File size mismatch"));
    }
    let (stem, ext) = name.rsplit_once('.').unwrap();
    let folder = temp.path().parent().unwrap().to_owned();
    for index in 0..10000 {
        let candidate = if index == 0 {
            name.to_owned()
        } else {
            format!("{stem} ({index}).{ext}")
        };
        match temp.persist_noclobber(folder.join(&candidate)) {
            Ok(_) => {
                #[cfg(unix)]
                std::fs::File::open(folder)?.sync_all()?;
                return Ok(candidate);
            }
            Err(e) if e.error.kind() == io::ErrorKind::AlreadyExists => temp = e.file,
            Err(e) => return Err(e.error),
        }
    }
    Err(io::Error::other("Too many duplicates"))
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::fs;

    #[test]
    fn local_clients_only() {
        for ip in ["127.0.0.1", "192.168.0.14", "10.0.0.1", "172.16.1.1"] {
            assert!(is_local(ip.parse().unwrap()));
        }
        assert!(!is_local("203.0.113.1".parse().unwrap()));
    }

    #[test]
    fn installer_and_landing_page_are_local_only() {
        let runtime = tokio::runtime::Builder::new_current_thread()
            .build()
            .unwrap();
        runtime.block_on(async {
            let remote = "203.0.113.1:1234".parse().unwrap();
            let local = "192.168.1.2:1234".parse().unwrap();
            assert_eq!(
                android(ConnectInfo(remote)).await.err(),
                Some(Status::FORBIDDEN)
            );
            assert_eq!(
                installer(ConnectInfo(remote)).await.err(),
                Some(Status::FORBIDDEN)
            );
            let page = android(ConnectInfo(local)).await.unwrap().0;
            assert!(page.contains("swipebackup://"));
            assert!(!page.contains("pin="));
            assert!(!page.contains("__APK_AVAILABLE__"));
            let response = installer(ConnectInfo(local)).await;
            if has_installer() {
                let response = response.unwrap();
                assert_eq!(
                    response.headers()["Content-Type"],
                    "application/vnd.android.package-archive"
                );
                let body = axum::body::to_bytes(response.into_body(), APK.len())
                    .await
                    .unwrap();
                assert_eq!(body.as_ref(), APK);
            } else {
                assert_eq!(response.unwrap_err(), Status::NOT_FOUND);
            }
        });
    }

    #[test]
    fn only_single_media_names() {
        for name in [
            "../a.jpg",
            "a/b.jpg",
            r"..\b.png",
            "NUL.jpg",
            "a:b.mp4",
            ".hidden.jpg",
            "a.exe",
            "bad\n.png",
        ] {
            assert!(!media_name(name), "{name}");
        }
        assert!(media_name("旅行 (2).JPEG"));
        assert!(media_name("comp.mp4"));
    }

    #[tokio::test(flavor = "current_thread")]
    async fn plaintext_listener_has_no_backup_routes() {
        use tower::ServiceExt;
        for (method, path) in [
            ("POST", "/v1/enroll"),
            ("GET", "/v1/pair"),
            ("POST", "/v1/files/test.jpg"),
            ("POST", "/v1/duplicates/1"),
        ] {
            let req = axum::http::Request::builder()
                .method(method)
                .uri(path)
                .body(Body::empty())
                .unwrap();
            let response = public_routes(vec![]).oneshot(req).await.unwrap();
            assert_eq!(response.status(), Status::NOT_FOUND);
        }
    }

    #[test]
    fn pin_is_never_a_transfer_credential() {
        let receiver = Receiver::new(PathBuf::new());
        let mut headers = HeaderMap::new();
        let pin = receiver.trust.lock().unwrap().pin.clone();
        headers.insert("authorization", format!("Bearer {pin}").parse().unwrap());
        assert_eq!(receiver.authorize(&headers), Err(Status::UNAUTHORIZED));
    }

    #[test]
    fn invalid_pin_attempts_are_limited() {
        let mut trust = Trust::default();
        for _ in 0..10 {
            assert_eq!(trust.enroll("bad", "phone"), Err(Status::UNAUTHORIZED));
        }
        assert_eq!(trust.enroll("bad", "phone"), Err(Status::TOO_MANY_REQUESTS));
    }

    fn token(receiver: &Receiver) -> String {
        let mut trust = receiver.trust.lock().unwrap();
        let pin = trust.pin.clone();
        trust.enroll(&pin, "test").unwrap().0
    }

    #[test]
    fn pairing_advertises_checksums_only_after_authentication() {
        let receiver = Arc::new(Receiver::new(PathBuf::new()));
        let runtime = tokio::runtime::Builder::new_current_thread()
            .build()
            .unwrap();
        let peer = "127.0.0.1:80".parse().unwrap();
        let mut headers = HeaderMap::new();
        assert_eq!(
            runtime.block_on(pair(
                ConnectInfo(peer),
                State(receiver.clone()),
                headers.clone()
            )),
            Err(Status::UNAUTHORIZED)
        );
        assert!(!*receiver.paired.lock().unwrap());
        let secret = token(&receiver);
        headers.insert(
            "authorization",
            format!("Bearer {}", secret).parse().unwrap(),
        );
        headers.insert("x-swipe-phone-free", "123".parse().unwrap());
        let (status, out) = runtime
            .block_on(pair(
                ConnectInfo(peer),
                State(receiver.clone()),
                headers.clone(),
            ))
            .unwrap();
        assert_eq!(status, Status::NO_CONTENT);
        assert_eq!(out["x-swipe-checksum"], "sha256");
        assert_eq!(out["x-swipe-receiver"], receiver.id.as_str());
        assert_eq!(receiver.phone.lock().unwrap().unwrap().1, 123);
        headers.insert("x-swipe-receiver", "other".parse().unwrap());
        assert_eq!(receiver.authorize(&headers), Err(Status::CONFLICT));
        assert!(*receiver.paired.lock().unwrap());
    }

    #[test]
    fn verify_before_publishing_and_keep_both_copies() {
        let dir = tempfile::tempdir().unwrap();
        let receiver = Arc::new(Receiver::new(dir.path().to_owned()));
        let runtime = tokio::runtime::Builder::new_current_thread()
            .enable_all()
            .build()
            .unwrap();
        let secret = token(&receiver);
        let send = |data: &'static str| {
            let mut headers = HeaderMap::new();
            headers.insert(
                "authorization",
                format!("Bearer {}", secret).parse().unwrap(),
            );
            headers.insert("content-length", "3".parse().unwrap());
            headers.insert("x-modified-ms", "1700000000000".parse().unwrap());
            runtime.block_on(upload(
                ConnectInfo("127.0.0.1:80".parse().unwrap()),
                State(receiver.clone()),
                Path("photo.jpg".into()),
                headers,
                Body::from(data),
            ))
        };
        for data in ["ab", "abcd"] {
            assert_eq!(send(data).err(), Some(Status::BAD_REQUEST));
            assert_eq!(fs::read_dir(dir.path()).unwrap().count(), 0);
            assert!(receiver.recent.lock().unwrap().is_empty());
        }
        for (data, name) in [("one", "photo.jpg"), ("two", "photo (1).jpg")] {
            let (status, Json(receipt)) = send(data).unwrap();
            assert_eq!(status, Status::CREATED);
            assert!(receipt.saved);
            assert_eq!(receipt.sha256, format!("{:x}", Sha256::digest(data)));
            assert_eq!(receipt.name, name);
            let path = dir.path().join(name);
            assert_eq!(fs::read_to_string(&path).unwrap(), data);
            assert_eq!(
                fs::metadata(path).unwrap().modified().unwrap(),
                UNIX_EPOCH + Duration::from_secs(1700000000)
            );
        }
        assert_eq!(
            fs::read_to_string(dir.path().join("photo.jpg")).unwrap(),
            "one"
        );
        assert_eq!(receiver.recent.lock().unwrap().len(), 2);
        fs::rename(dir.path().join("photo.jpg"), dir.path().join("renamed.png")).unwrap();
        let (_, Json(copy)) = send("one").unwrap();
        assert!(copy.duplicate);
        assert_eq!(copy.name, "renamed.png");
        assert_eq!(fs::read_dir(dir.path()).unwrap().count(), 2);
        let check = |pin: &str| {
            let mut headers = HeaderMap::new();
            headers.insert("authorization", format!("Bearer {pin}").parse().unwrap());
            headers.insert("x-swipe-sha256", copy.sha256.parse().unwrap());
            runtime.block_on(duplicate(
                ConnectInfo("127.0.0.1:80".parse().unwrap()),
                State(receiver.clone()),
                Path(3),
                headers,
            ))
        };
        assert_eq!(check("wrong"), Err(Status::UNAUTHORIZED));
        assert_eq!(check(&secret), Ok(Status::NO_CONTENT));
        fs::write(dir.path().join("renamed.png"), "bad").unwrap();
        assert_eq!(check(&secret), Ok(Status::NOT_FOUND));
        let (_, Json(fresh)) = send("one").unwrap();
        assert!(!fresh.duplicate);
        std::fs::remove_file(dir.path().join("photo.jpg")).unwrap();
        *receiver.layout.lock().unwrap() = storage::Layout::Month;
        let (_, Json(organized)) = send("one").unwrap();
        assert_eq!(organized.name, "2023-11/photo.jpg");
        *receiver.layout.lock().unwrap() = storage::Layout::Flat;
        assert!(send("one").unwrap().1.0.duplicate);
        assert_eq!(check(&secret), Ok(Status::NO_CONTENT));
        fs::remove_file(dir.path().join(organized.name)).unwrap();
        assert_eq!(check(&secret), Ok(Status::NOT_FOUND));
    }

    #[test]
    fn cleanup_rechecks_contents_in_the_current_backup_tree() {
        let root = tempfile::tempdir().unwrap();
        let dir = root.path().join("Album - Camera");
        fs::create_dir(&dir).unwrap();
        let file = dir.join("original.jpg");
        let hash = format!("{:x}", Sha256::digest("one"));
        let matches = || find_copy(root.path(), 3, &hash).unwrap().is_some();
        fs::write(&file, "one").unwrap();
        assert!(matches());
        fs::write(&file, "two").unwrap();
        assert!(!matches());
        fs::write(&file, "one").unwrap();
        fs::rename(&dir, root.path().join("unmanaged")).unwrap();
        assert!(!matches());
    }

    #[cfg(unix)]
    #[test]
    fn ignore_links_and_non_media() {
        let dir = tempfile::tempdir().unwrap();
        let target = dir.path().join("other.txt");
        fs::write(&target, "one").unwrap();
        std::os::unix::fs::symlink(target, dir.path().join("link.jpg")).unwrap();
        let hash = format!("{:x}", Sha256::digest("one"));
        assert_eq!(find_copy(dir.path(), 3, &hash).unwrap(), None);
    }
}
