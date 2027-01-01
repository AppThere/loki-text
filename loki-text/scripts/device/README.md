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

## Check it

`python3 check.py`, from `scripts/device` with the app and Test Drive installed, runs the checks the JVM tests can't
make: Back (asks; Cancel keeps the window; Don't save closes it and keeps nothing; with nothing unsaved it goes home),
leaving (Home and a quick swipe in Recents keep the latest typing), and saving through Test Drive (a save that works,
one refused, one cut off). Each prints PASS or FAIL with why, and the script exits non-zero if any failed. Give words
to run only the checks whose names contain them: `python3 check.py back`. All of them take about four minutes.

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

## What Android does that the tests don't show

Each of these cost a run on the emulator to find.

- **Back with a page focused.** The first Back with the keyboard up only hides it. After that, Compose takes a Back key
  nothing else handles to clear the page's focus, so a Back the app wants must be taken before Compose sees it
  (`backFirst` in `MainActivity.kt`). That holds on Android 15 and earlier, where three-button navigation and the back
  gesture send the key, as `key('BACK')` does. On Android 16 the app, which targets API 36, gets no key: Back goes to
  the `OnBackPressedCallback` while it is on, and otherwise home with the predictive animation. That callback comes
  before the keyboard's own when it was turned on later, so it hides the keyboard itself (#210). Run the Back checks
  on an API 36 image and on an earlier one.
- **Leaving.** Home and another app pause the window, then stop it. Recents (API 36) doesn't even pause it: the launcher
  becomes the top window while the app stays resumed, and a swipe there ends the process with no further call
  (`swipe_away()`). What must happen on leaving goes in `onPause` and in `onTopResumedActivityChanged(false)` (#92).
- **The app's files.** A release build refuses `run-as`: reach `/data/data/com.appthere.loki.text` after `root()`, as
  `app_files()` and `recovery_copies()` do.

## Sequences worth running after a change to saving

Check what the app says, `drive_text(…)` and `app_files()` after each.

- A save that fails (`readonly`), `force_stop()`, then reopening from Recent with the drive `offline`.
- `force_stop()` during `stallwrite`, ended each of the two ways above.
- A save during `cutonce` (the earlier contents come back) and during `cutwrite` (they can't).
- Two windows on one file: give it up in one while the other's save is stalled.
- `end_and_return(…)` with the drive `stallread`, then `offline`, then `ok`.
- From `recovery_copies(clear=True)`, type, then `swipe_away()`, or `key('HOME')` and `force_stop()`: the next
  `launch()` offers the document, and Restore brings its text back. Time how soon after leaving `recovery_copies()`
  lists the copy: a swipe before that loses what was typed.
- A backup: `bmgr enable true`, `bmgr transport com.android.localtransport/.LocalTransport`,
  `bmgr backupnow com.appthere.loki.text`, then list
  `/data/data/com.android.localtransport/files/1/_full/com.appthere.loki.text` as a tar.

Test Drive is simpler than a real cloud provider. A pass here doesn't show how one behaves, or how a real phone does.
