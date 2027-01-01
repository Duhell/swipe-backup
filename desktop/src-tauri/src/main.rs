#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod receiver;

use receiver::{Receipt, Receiver};
use serde::Serialize;
use std::{
    collections::VecDeque,
    fs,
    io::Write,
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
    server_error: Arc<Mutex<Option<String>>>,
}

#[derive(Serialize)]
struct Snapshot {
    address: Option<String>,
    error: Option<String>,
    pin: String,
    paired: bool,
    installer: bool,
    folder: PathBuf,
    recent: VecDeque<Receipt>,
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
    Snapshot {
        address: address(),
        error,
        pin: receiver.pin.clone(),
        installer: receiver::has_installer(),
        paired: *receiver.paired.lock().unwrap(),
        folder,
        recent: receiver.recent.lock().unwrap().clone(),
    }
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

fn serve(receiver: Arc<Receiver>) -> Arc<Mutex<Option<String>>> {
    let error = Arc::new(Mutex::new(None));
    let status = error.clone();
    tauri::async_runtime::spawn(async move {
        let result = async {
            let listener = tokio::net::TcpListener::bind(("0.0.0.0", port())).await?;
            let service = receiver::routes(receiver)
                .into_make_service_with_connect_info::<std::net::SocketAddr>();
            axum::serve(listener, service).await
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
            let receiver = Arc::new(Receiver::new(folder));
            app.manage(Desktop {
                config,
                server_error: serve(receiver.clone()),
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
            choose_folder,
            open_folder
        ])
        .run(tauri::generate_context!())
        .expect("Could not start Swipe Backup");
}
