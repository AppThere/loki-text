"""Drives Loki Text on an Android emulator: reads the screen by its accessibility labels, taps by label, and steers the
Test Drive. See README.md. It takes root, force-stops apps and deletes files, so it runs against emulators only."""
import io
import os
import re
import subprocess
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
import zipfile

SERIAL = os.environ.get('ANDROID_SERIAL', 'emulator-5580')
if not SERIAL.startswith('emulator-'):
    sys.exit(f'device.py runs against emulators only, not {SERIAL}')
SDK = os.environ.get('ANDROID_HOME', os.path.expanduser('~/Android/Sdk'))
ADB = [os.path.join(SDK, 'platform-tools', 'adb'), '-s', SERIAL]
SHOTS = os.environ.get('LOKI_SHOTS', os.path.join(tempfile.gettempdir(), 'loki-shots'))
PKG = 'com.appthere.loki.text'
DRIVE = '/data/data/dev.testdrive'


def adb(*args, timeout=60):
    return subprocess.run(ADB + list(args), capture_output=True, text=True, timeout=timeout, stdin=subprocess.DEVNULL).stdout


def adb_bytes(*args, timeout=60):
    return subprocess.run(ADB + list(args), capture_output=True, timeout=timeout, stdin=subprocess.DEVNULL).stdout


def root():
    """Needs an image without Google Play (a "Google APIs" one): the others refuse."""
    for _ in range(5):
        adb('root')
        adb('wait-for-device')
        if adb('shell', 'id', '-u').strip() == '0':
            return
        time.sleep(3)
    sys.exit('adb root failed: use a "Google APIs" system image')


# --- the screen

def nodes():
    """Each labelled thing on screen as (label, x, y). What is scrolled out of sight isn't there."""
    for _ in range(5):
        adb('shell', 'rm', '-f', '/sdcard/ui.xml')
        adb('shell', 'uiautomator', 'dump', '/sdcard/ui.xml')
        xml = adb('shell', 'cat', '/sdcard/ui.xml')
        if xml.startswith('<?xml'):
            found = []
            for node in ET.fromstring(xml.split('?>', 1)[1]).iter('node'):
                label = node.get('text') or node.get('content-desc')
                if label:
                    left, top, right, bottom = map(int, re.findall(r'\d+', node.get('bounds')))
                    found.append((label, (left + right) // 2, (top + bottom) // 2))
            return found
        time.sleep(1)
    return []


def show():
    print(' | '.join(label.replace('\n', ' ') for label, _, _ in nodes()))


def has(text):
    return any(text in label for label, _, _ in nodes())


def wait(text, seconds=40):
    end = time.time() + seconds
    while time.time() < end:
        if has(text):
            return
        time.sleep(1)
    show()
    sys.exit(f'timed out waiting for: {text}')


def tap(label, index=0, exact=True, seconds=20):
    """Taps the [index]th thing labelled [label] (-1: the last)."""
    end = time.time() + seconds
    while True:
        found = [n for n in nodes() if (n[0] == label if exact else label in n[0])]
        if -len(found) <= index < len(found):
            _, x, y = found[index]
            adb('shell', 'input', 'tap', str(x), str(y))
            time.sleep(1.2)
            return
        if time.time() > end:
            show()
            sys.exit(f'not found: {label}')
        time.sleep(1)


def screen_size():
    width, height = re.findall(r'(\d+)x(\d+)', adb('shell', 'wm', 'size'))[-1]
    return int(width), int(height)


def tap_at(across, down):
    """Taps at a fraction of the screen's width and height."""
    width, height = screen_size()
    adb('shell', 'input', 'tap', str(int(width * across)), str(int(height * down)))
    time.sleep(1)


def focus_page():
    """Taps the first line of an open document, which takes typing, and waits for the keyboard."""
    tap_at(0.5, 0.22)
    time.sleep(2)


def scroll_down():
    width, height = screen_size()
    adb('shell', 'input', 'swipe', str(width // 2), str(height * 4 // 5), str(width // 2), str(height // 5), '300')
    time.sleep(2)


def typing(text):
    adb('shell', 'input', 'text', text.replace(' ', '%s'))
    time.sleep(1)


def key(name):
    adb('shell', 'input', 'keyevent', name)
    time.sleep(1)


def keyboard_shown():
    return 'mInputShown=true' in adb('shell', 'dumpsys', 'input_method')


def hide_keyboard():
    """Back, as a user hides the keyboard, if it is up: with it down, Back would go to the app."""
    if keyboard_shown():
        key('BACK')


def shot(name):
    os.makedirs(SHOTS, exist_ok=True)
    path = os.path.join(SHOTS, name + '.png')
    with open(path, 'wb') as out:
        out.write(adb_bytes('exec-out', 'screencap', '-p'))
    print(path)


# --- the app and its windows

def launch(seconds=8):
    adb('shell', 'am', 'start', '-n', PKG + '/.MainActivity')
    time.sleep(seconds)


def force_stop():
    """Ends the app and forgets its windows' state."""
    adb('shell', 'am', 'force-stop', PKG)
    time.sleep(2)


def tasks():
    """The ids of the app's windows."""
    activities = adb('shell', 'dumpsys', 'activity', 'activities')
    return sorted(set(re.findall(r'ActivityRecord\{\S+ u0 ' + re.escape(PKG) + r'/\.MainActivity t(\d+)\}', activities)))


def end_and_return(task_label):
    """
    As Android does short of memory: ends the backgrounded process, keeping its windows' saved state, and comes back to
    the window whose title in the app switcher contains [task_label]. With more than one window, give a label only one has.
    """
    key('KEYCODE_HOME')
    time.sleep(4)
    before = adb('shell', 'pidof', PKG).strip()
    adb('shell', 'am', 'kill', PKG)
    time.sleep(3)
    print('process before:', before, ' after kill:', adb('shell', 'pidof', PKG).strip() or 'gone')
    key('KEYCODE_APP_SWITCH')
    time.sleep(3)
    tap(task_label, exact=False)
    time.sleep(4)


def swipe_away():
    """
    As a user ending the app from Recents: opens Recents and swipes the window in front away. Android pauses the window
    when Recents opens, then ends the process with no stop.
    """
    key('KEYCODE_APP_SWITCH')
    time.sleep(2)
    w, h = screen_size()
    adb('shell', 'input', 'swipe', str(w // 2), str(int(h * 0.5)), str(w // 2), str(int(h * 0.05)), '200')
    time.sleep(3)


def recovery_copies(clear=False):
    """
    The app's recovery copies, a folder per document; with [clear], removes them all first. Needs root(): a release
    build refuses run-as.
    """
    folder = f'/data/data/{PKG}/files/recovery'
    if clear:
        adb('shell', f'rm -rf {folder}/*')
    return adb('shell', f'ls {folder} 2>/dev/null').split()


def app_files(pattern='documents save-backups recovery'):
    """The app's private copies, as paths under its files folder."""
    return adb('shell', f'cd /data/data/{PKG}/files 2>/dev/null && find {pattern} -type f 2>/dev/null')


def crashes():
    return [line for line in adb('logcat', '-d', '-b', 'crash').splitlines() if PKG in line]


# --- the Test Drive

MODES = ('ok', 'offline', 'readonly', 'stallwrite', 'stallread', 'cutwrite', 'cutonce')


def mode(name):
    assert name in MODES, f'unknown mode {name}: one of {MODES}'
    # The drive's own user must own what root makes here, or it can't write.
    adb('shell', f'mkdir -p {DRIVE}/files; echo {name} > {DRIVE}/files/mode; '
                 f'chown -R $(stat -c %u:%g {DRIVE}) {DRIVE}/files; restorecon -R {DRIVE}/files')


def drive_bytes(name):
    """What the drive's file holds, or None when there is none."""
    path = f'{DRIVE}/files/docs/{name}'
    if adb('shell', f'test -f {path} && echo yes').strip() != 'yes':
        return None
    return adb_bytes('exec-out', 'cat', path)


def drive_text(name):
    """The text of a .docx on the drive, or what is wrong with it."""
    data = drive_bytes(name)
    if data is None:
        return '<missing>'
    try:
        xml = zipfile.ZipFile(io.BytesIO(data)).read('word/document.xml').decode()
    except (zipfile.BadZipFile, KeyError):
        return f'<not a whole docx: {len(data)} bytes>'
    return ''.join(re.findall(r'<w:t(?: [^>]*)?>([^<]*)</w:t>', xml))
