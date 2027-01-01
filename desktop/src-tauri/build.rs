use std::{env, fs, path::PathBuf};

fn main() {
    tauri_build::build();
    // Bundle the APK with the executable, so moving the app never exposes a directory.
    let apk = "../../mobile/android/app/build/outputs/apk/debug/app-debug.apk";
    println!("cargo:rerun-if-changed={apk}");
    let target = PathBuf::from(env::var_os("OUT_DIR").unwrap()).join("SwipeBackup.apk");
    if std::path::Path::new(apk).is_file() {
        fs::copy(apk, target).expect("Failed to bundle Android APK");
    } else {
        println!("cargo:warning=No APK available. Run npm run apk in mobile before packaging.");
        fs::write(target, []).unwrap();
    }
}
