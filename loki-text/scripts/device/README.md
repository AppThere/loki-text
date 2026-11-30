# Testing Loki Text on an emulator

The JVM tests don't run `app/src/androidMain`: the file picker, document providers, windows the system ends and brings
back, and what goes into a backup. Run a change to any of those on an emulator. The Android Kotlin compile shows only
that it builds.

## What is here

- `testdrive/`: **Test Drive**, a storage provider that shows up in the file picker and misbehaves on request. It is a
  test tool, not part of the app. `build-testdrive.sh` builds it.
- `device.py`: functions to read and tap the screen by its accessibility labels, end and restore the app, steer the
  drive and read what it holds. It refuses any device that isn't an emulator.

## Set up

From `loki-text/`, with the Android SDK and a virtual device with a **Google APIs** image (`adb root` is needed, which
Google Play images refuse). `-read-only` throws away whatever the run changes, so a virtual device other work uses is
safe.

```sh
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}
$sdk/emulator/emulator -list-avds
$sdk/emulator/emulator -avd NAME -read-only -no-snapshot -no-window -no-audio -port 5580 &   # serial emulator-5580
ABIS="x86_64" VARIANT=Release scripts/build-android.sh
scripts/device/build-testdrive.sh
$sdk/platform-tools/adb -s emulator-5580 wait-for-device          # then wait for getprop sys.boot_completed to be 1
$sdk/platform-tools/adb -s emulator-5580 install -r app/build/outputs/apk/release/app-release.apk
$sdk/platform-tools/adb -s emulator-5580 install -r build/testdrive/testdrive.apk
```

Stop it with `adb -s emulator-5580 emu kill`.

## Drive it

```sh
cd scripts/device
python3 - <<'PY'
from device import *
root(); mode('ok'); launch()
tap('Blank document'); focus_page(); typing('alpha bravo')
tap('Save')
tap('Show roots'); tap('Test Drive'); tap('SAVE'); time.sleep(6)   # the picker, the first time
print(drive_text('Untitled.docx'))
mode('readonly'); typing(' charlie'); tap('Save'); wait('Not saved'); show(); shot('refused')
PY
```

`show()` prints every label on screen; `shot(name)` saves a screenshot (`LOKI_SHOTS` says where). Set `ANDROID_SERIAL`
for another emulator.

## The drive's modes

| `mode(…)` | Reading | Writing |
|---|---|---|
| `ok` | works | works |
| `offline` | fails | fails |
| `readonly` | works | fails, and the file is untouched |
| `stallread` | waits until the mode changes | works |
| `stallwrite` | works | waits until the mode changes |
| `cutwrite` | works | the file keeps the first 100 bytes, and the writer is not told |
| `cutonce` | works | like `cutwrite` once, then `ok` |

A stalled request carries on in the drive **even after the app has been stopped**, in whatever mode comes next. Leaving
`stallwrite` for `ok` then lets it open the file, which empties it. To end a stall with the file untouched, go to
`offline` first.

## Sequences worth running after a change to saving

Check what the app says, `drive_text(…)` and `app_files()` after each.

- A save that fails (`readonly`), `force_stop()`, then reopening from Recent with the drive `offline`.
- `force_stop()` during `stallwrite`, ended each of the two ways above.
- A save during `cutonce` (the earlier contents come back) and during `cutwrite` (they can't).
- Two windows on one file: give it up in one while the other's save is stalled.
- `end_and_return(…)` with the drive `stallread`, then `offline`, then `ok`.
- A backup: `bmgr enable true`, `bmgr transport com.android.localtransport/.LocalTransport`,
  `bmgr backupnow com.appthere.loki.text`, then list
  `/data/data/com.android.localtransport/files/1/_full/com.appthere.loki.text` as a tar.

Test Drive is simpler than a real cloud provider. A pass here doesn't show how one behaves, or how a real phone does.
