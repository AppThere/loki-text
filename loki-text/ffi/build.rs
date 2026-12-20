//! On Android, the engine library is linked for 16 KB memory pages, which Google Play requires of 64-bit native code
//! in apps that target Android 15 or later. NDK r28 and later link that way by default; older ones, and hosts that link
//! with their own clang (`scripts/build-android.sh` on an aarch64 Linux machine), need the flags. With 16 KB alignment
//! the library still loads on devices with 4 KB pages.

fn main() {
    println!("cargo::rerun-if-changed=build.rs");
    if std::env::var("CARGO_CFG_TARGET_OS").as_deref() == Ok("android") {
        for arg in ["-Wl,-z,max-page-size=16384", "-Wl,-z,common-page-size=16384"] {
            println!("cargo::rustc-link-arg-cdylib={arg}");
        }
    }
}
