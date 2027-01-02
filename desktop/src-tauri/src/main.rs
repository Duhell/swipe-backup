#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod meter;
mod receiver;
mod storage;
mod trust;

use receiver::{Receipt, Receiver};
use serde::Serialize;
use std::{
    collections::VecDeque,
    fs,
    io::{self, Write},
    net::UdpSocket,
    path::PathBuf,
    sync::{Arc, Mutex},
};
use tauri::{
    Manager, State, WindowEvent,
    menu::{Menu, MenuItem},
    tray::TrayIconBuilder,
};
use tempfile::NamedTempFile;

fn port() -> u16 {
    std::env::var("SWIPE_BACKUP_PORT")
        .ok()
        .and_then(|s| s.parse().ok())
        .filter(|n| *n != 0)
        .unwrap_or(47821)
}

struct Desktop {
    receiver: Arc<Receiver>,
    config: PathBuf,
    fingerprint: String,
    server_error: Arc<Mutex<Option<String>>>,
}

#[derive(Serialize)]
struct Snapshot {
    address: Option<String>,
    error: Option<String>,
    pin: String,
    fingerprint: String,
    devices: Vec<(String, String)>,
    paired: bool,
    installer: bool,
    folder: PathBuf,
    recent: VecDeque<Receipt>,
    layout: storage::Layout,
    free: Option<u64>,
    phone: Option<u64>,
    progress: Option<meter::Progress>,
}

// UDP connect asks the OS for the local route without sending any packets.
fn address() -> Option<String> {
    let socket = UdpSocket::bind("0.0.0.0:0").ok()?;
    socket.connect("192.0.2.1:80").ok()?;
    let ip = socket.local_addr().ok()?.ip();
    receiver::is_local(ip).then(|| format!("{ip}:{}", port()))
}

#[tauri::command]
fn snapshot(state: State<Desktop>) -> Snapshot {
    let receiver = &state.receiver;
    let folder = receiver.folder.lock().unwrap().clone();
    let mut error = state.server_error.lock().unwrap().clone();
    if error.is_none() && !folder.is_dir() {
        error = Some("Backup folder unavailable. Choose another folder.".into());
    }
    let trust = receiver.trust.lock().unwrap();
    Snapshot {
        address: address(),
        error,
        pin: trust.pin.clone(),
        fingerprint: state.fingerprint.clone(),
        devices: trust
            .devices
            .iter()
            .map(|d| (d.id.clone(), d.name.clone()))
            .collect(),
        installer: receiver::has_installer(),
        paired: *receiver.paired.lock().unwrap(),
        layout: *receiver.layout.lock().unwrap(),
        free: fs2::available_space(&folder).ok(),
        phone: receiver
            .phone
            .lock()
            .unwrap()
            .filter(|(t, _)| t.elapsed().as_secs() < 45)
            .map(|(_, bytes)| bytes),
        progress: receiver.meter.progress(),
        folder,
        recent: receiver.recent.lock().unwrap().clone(),
    }
}

#[tauri::command]
fn revoke(state: State<Desktop>, id: String) -> Result<(), String> {
    let mut trust = state.receiver.trust.lock().unwrap();
    trust.revoke(&id).map_err(|e| e.to_string())?;
    if trust.devices.is_empty() {
        *state.receiver.paired.lock().unwrap() = false;
        *state.receiver.phone.lock().unwrap() = None;
    }
    Ok(())
}

#[tauri::command]
fn set_layout(state: State<Desktop>, layout: storage::Layout) -> Result<(), String> {
    let mut current = state.receiver.layout.lock().unwrap();
    fs::write(state.config.with_file_name("layout"), layout.key()).map_err(|e| e.to_string())?;
    *current = layout;
    Ok(())
}

#[tauri::command]
async fn open_releases() -> Result<(), String> {
    #[cfg(target_os = "windows")]
    let mut opener = std::process::Command::new("rundll32.exe");
    #[cfg(target_os = "windows")]
    opener.arg("url.dll,FileProtocolHandler");
    #[cfg(target_os = "linux")]
    let mut opener = std::process::Command::new("xdg-open");
    #[cfg(target_os = "macos")]
    let mut opener = std::process::Command::new("open");
    let status = opener
        .arg("https://github.com/Duhell/swipe-backup/releases/latest")
        .status()
        .map_err(|e| e.to_string())?;
    status
        .success()
        .then_some(())
        .ok_or_else(|| "Could not open browser".into())
}

#[tauri::command]
async fn open_folder(state: State<'_, Desktop>) -> Result<(), String> {
    let folder = state.receiver.folder.lock().unwrap().clone();
    if !folder.is_dir() {
        return Err("Backup folder unavailable.".into());
    }
    #[cfg(target_os = "windows")]
    let opener = "explorer";
    #[cfg(target_os = "macos")]
    let opener = "open";
    #[cfg(target_os = "linux")]
    let opener = "xdg-open";
    let result = std::process::Command::new(opener)
        .arg(folder)
        .status()
        .map_err(|e| e.to_string())?;
    if !cfg!(target_os = "windows") && !result.success() {
        return Err("Could not open the folder in your file manager.".into());
    }
    Ok(())
}

#[tauri::command]
async fn choose_folder(state: State<'_, Desktop>) -> Result<(), String> {
    let current = state.receiver.folder.lock().unwrap().clone();
    let Some(selected) = rfd::AsyncFileDialog::new()
        .set_directory(current)
        .pick_folder()
        .await
    else {
        return Ok(());
    };
    let path = selected.path();
    let value = path
        .to_str()
        .ok_or("Choose a folder with a valid Unicode path.")?;
    NamedTempFile::new_in(path).map_err(|e| format!("Cannot write to this folder. {e}"))?;
    let mut config =
        NamedTempFile::new_in(state.config.parent().unwrap()).map_err(|e| e.to_string())?;
    config
        .write_all(value.as_bytes())
        .map_err(|e| e.to_string())?;
    config.persist(&state.config).map_err(|e| e.to_string())?;
    *state.receiver.folder.lock().unwrap() = path.to_owned();
    Ok(())
}

fn serve(receiver: Arc<Receiver>, identity: trust::Identity) -> Arc<Mutex<Option<String>>> {
    let error = Arc::new(Mutex::new(None));
    let status = error.clone();
    tauri::async_runtime::spawn(async move {
        let result = async {
            let tls_port = port()
                .checked_add(1)
                .ok_or_else(|| io::Error::other("Invalid port"))?;
            let listener = tokio::net::TcpListener::bind(("0.0.0.0", port())).await?;
            let tls = std::net::TcpListener::bind(("0.0.0.0", tls_port))?;
            tls.set_nonblocking(true)?;
            let config = axum_server::tls_rustls::RustlsConfig::from_der(
                vec![identity.certificate.clone()],
                identity.key,
            )
            .await?;
            let public = receiver::public_routes(identity.certificate)
                .into_make_service_with_connect_info::<std::net::SocketAddr>();
            let secure = receiver::secure_routes(receiver)
                .into_make_service_with_connect_info::<std::net::SocketAddr>();
            tokio::try_join!(
                async { axum::serve(listener, public).await },
                axum_server::from_tcp_rustls(tls, config)?.serve(secure)
            )?;
            Ok::<(), io::Error>(())
        }
        .await;
        if let Err(e) = result {
            *status.lock().unwrap() = Some(format!("Cannot receive on port {}. {e}", port()));
        }
    });
    error
}

fn main() {
    tauri::Builder::default()
        .setup(|app| {
            let dir = app.path().app_config_dir()?;
            fs::create_dir_all(&dir)?;
            let config = dir.join("folder");
            let folder = match fs::read_to_string(&config) {
                Ok(path) => PathBuf::from(path),
                Err(e) if e.kind() == std::io::ErrorKind::NotFound => {
                    let path = app
                        .path()
                        .picture_dir()
                        .or_else(|_| app.path().home_dir())?
                        .join("Swipe Backup");
                    // If the location isn't writable, the UI still offers a folder picker.
                    let _ = fs::create_dir_all(&path);
                    path
                }
                Err(e) => return Err(e.into()),
            };
            let mut receiver = Receiver::new(folder);
            let identity = dir.join("receiver-id");
            match fs::read_to_string(&identity) {
                Ok(id) if id.len() == 32 && id.bytes().all(|b| b.is_ascii_hexdigit()) => {
                    receiver.id = id
                }
                Err(e) if e.kind() != std::io::ErrorKind::NotFound => return Err(e.into()),
                _ => fs::write(identity, &receiver.id)?,
            }
            *receiver.layout.lock().unwrap() =
                storage::Layout::load(&fs::read_to_string(dir.join("layout")).unwrap_or_default());
            let tls = trust::Identity::load(&dir)?;
            *receiver.trust.lock().unwrap() = trust::Trust::load(&dir)?;
            let receiver = Arc::new(receiver);
            app.manage(Desktop {
                config,
                fingerprint: trust::fingerprint(&tls.certificate),
                server_error: serve(receiver.clone(), tls),
                receiver,
            });

            let show = MenuItem::with_id(app, "show", "Show Swipe Backup", true, None::<&str>)?;
            let quit = MenuItem::with_id(app, "quit", "Quit", true, None::<&str>)?;
            let menu = Menu::with_items(app, &[&show, &quit])?;
            TrayIconBuilder::new()
                .icon(app.default_window_icon().unwrap().clone())
                .tooltip("Swipe Backup")
                .menu(&menu)
                .on_menu_event(|app, event| match event.id.as_ref() {
                    "show" => {
                        if let Some(window) = app.get_webview_window("main") {
                            let _ = window.show();
                            let _ = window.unminimize();
                            let _ = window.set_focus();
                        }
                    }
                    "quit" => app.exit(0),
                    _ => {}
                })
                .build(app)?;
            Ok(())
        })
        .on_window_event(|window, event| {
            if let WindowEvent::CloseRequested { api, .. } = event {
                api.prevent_close();
                let _ = window.hide();
            }
        })
        .invoke_handler(tauri::generate_handler![
            snapshot,
            set_layout,
            revoke,
            choose_folder,
            open_folder,
            open_releases
        ])
        .run(tauri::generate_context!())
        .expect("Could not start Swipe Backup");
}
