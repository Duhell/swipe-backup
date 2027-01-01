use std::{env, fs, path::PathBuf};

fn main() {
    tauri_build::build();
    // Local builds use the Android debug build. A release must embed the exact published APK.
    println!("cargo:rerun-if-env-changed=SWIPE_BACKUP_APK");
    let override_path = env::var_os("SWIPE_BACKUP_APK");
    let apk = override_path
        .as_ref()
        .map(PathBuf::from)
        .unwrap_or_else(|| {
            PathBuf::from("../../mobile/android/app/build/outputs/apk/debug/app-debug.apk")
        });
    println!("cargo:rerun-if-changed={}", apk.display());
    let target = PathBuf::from(env::var_os("OUT_DIR").unwrap()).join("SwipeBackup.apk");
    if apk.is_file() || override_path.is_some() {
        let size = fs::copy(apk, target).expect("Failed to bundle Android APK");
        assert!(size > 0, "Cannot bundle an empty APK");
    } else {
        println!("cargo:warning=No APK available. Run npm run apk in mobile before packaging.");
        fs::write(target, []).unwrap();
    }
}
