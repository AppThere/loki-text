# Android release builds for Google Play

Google Play takes an Android App Bundle (`.aab`) signed with the developer's **upload key**. With Play App Signing,
which new apps use, Google re-signs what reaches phones with an app signing key it keeps; the upload key only proves
an upload came from you, and Play Console can replace it if it is lost.

What the build does:

- Targets Android 16 (API 36), which Play requires of new apps and updates since August 31, 2026.
- Links the engine library for 16 KB memory pages (`ffi/build.rs`), which Play requires of apps that target Android
  15 and later. `scripts/check-page-size.sh` checks a bundle or APK for it.
- Signs release builds with the upload key when `LOKI_UPLOAD_KEYSTORE` and the three variables below are set, and with
  the debug key otherwise, which Play refuses. `LOKI_REQUIRE_UPLOAD_KEY=1` makes a missing key an error.
- Takes its version code from `LOKI_VERSION_CODE` (1 when unset). Play takes each code once, each higher than the last.

## 1. Make the upload key (once)

With a JDK's `keytool`, on your own computer, not in this repository:

```sh
keytool -genkeypair -v -keystore loki-upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
```

It asks for a keystore password and your name and organisation, which go into the certificate. Keep the `.jks` file and
both passwords in your password manager. Never commit them.

## 2. Give it to GitHub (once)

In the repository's Settings › Secrets and variables › Actions, add these repository secrets. Only the workflow's
signing job reads them, and only when it is run by hand on `main`. They are not an environment's secrets because this
repository keeps environments for the Nightly signer alone (`packaging/nightly-release-tests.py` checks that). Anyone
who can push workflows to this repository could still read them, so give push access with that in mind; if the key
leaks, Play Console can replace it.

| Secret | Value |
|---|---|
| `LOKI_UPLOAD_KEYSTORE_BASE64` | the keystore as one line of base64: `base64 -w0 loki-upload.jks` (macOS: `base64 -i loki-upload.jks`) |
| `LOKI_UPLOAD_KEYSTORE_PASSWORD` | the keystore's password |
| `LOKI_UPLOAD_KEY_ALIAS` | the key's alias, `upload` above |
| `LOKI_UPLOAD_KEY_PASSWORD` | the key's password (the keystore's, unless you gave the key its own) |

## 3. Build a bundle

Actions › **Loki Text Android bundle** › Run workflow, on `main`. The run's version code is its run number, and the
bundle is kept as its artifact, `loki-text-android-<run number>`, for 30 days. The run's log shows the certificate's
SHA-256 fingerprint, which Play Console shows for the upload key under App integrity once the first bundle is uploaded.

The same build on your own computer, with the SDK and NDK:

```sh
export LOKI_UPLOAD_KEYSTORE=/path/to/loki-upload.jks LOKI_UPLOAD_KEY_ALIAS=upload
export LOKI_UPLOAD_KEYSTORE_PASSWORD=… LOKI_UPLOAD_KEY_PASSWORD=… LOKI_VERSION_CODE=…
ABIS="arm64-v8a x86_64" VARIANT=Release FORMAT=bundle LOKI_REQUIRE_UPLOAD_KEY=1 scripts/build-android.sh
scripts/check-page-size.sh app/build/outputs/bundle/release/app-release.aab
```

Pull requests that change the Android build, and every push to `main`, build the bundle with the debug key, as a check.
