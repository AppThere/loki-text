"""
The Android checks the JVM tests can't make: Back, leaving the app, and saving through a document provider, on an
emulator (README.md says how to set one up). Run after a change to `app/src/androidMain`, to how files are opened or
saved there, or to what happens on leaving:

    python3 check.py            # every check
    python3 check.py back home  # those whose names contain a word given

Each check starts from a stopped app with no recovery copies. It prints PASS or FAIL with why, and the script exits
non-zero if any failed. Needs the app and Test Drive installed (README.md).
"""

import io
import sys
import time
import zipfile

from device import (DRIVE, PKG, adb, crashes, focus_page, force_stop, has, hide_keyboard, key, keyboard_shown, launch,
                    mode, recovery_copies, root, swipe_away, tap, tasks, typing, wait, drive_bytes, drive_text)


class Failed(Exception):
    pass


def expect(condition, why):
    if not condition:
        raise Failed(why)


def within(seconds, condition):
    """Whether [condition] holds before [seconds] are up."""
    end = time.time() + seconds
    while time.time() < end:
        if condition():
            return True
        time.sleep(0.2)
    return condition()


def fresh(typed=None):
    """A stopped app with no recovery copies, started again on a blank document, with [typed] typed into it."""
    force_stop()
    recovery_copies(clear=True)
    launch()
    tap('Blank document')
    if typed:
        focus_page()
        typing(typed)


def words(n):
    return within(5, lambda: has(f'{n} word'))


# --- Back

def back_asks_and_cancel_keeps_the_window():
    fresh('back cancel')
    expect(keyboard_shown(), 'the keyboard is not up after typing')
    hide_keyboard()
    expect(not keyboard_shown(), 'Back did not hide the keyboard')
    expect(not has('Save changes?'), 'hiding the keyboard asked')
    key('BACK')
    expect(within(3, lambda: has('Save changes?')), 'Back did not ask')
    tap('Cancel')
    expect(tasks() and not has('Save changes?'), 'Cancel did not keep the window')


def back_dont_save_closes_and_keeps_nothing():
    fresh('given up')
    hide_keyboard()
    key('BACK')
    expect(within(3, lambda: has('Save changes?')), 'Back did not ask')
    tap("Don't save")
    expect(within(5, lambda: not tasks()), "Don't save left the window open, or in Recents")
    expect(not recovery_copies(), "a recovery copy of what was given up is left")
    launch()
    expect(not has('Unsaved documents'), 'what was given up is offered at the next start')


def back_with_nothing_unsaved_goes_home():
    fresh()
    key('BACK')
    expect(not has('Save changes?'), 'Back asked about a document with nothing unsaved')
    focus = adb('shell', 'dumpsys', 'window')
    expect(PKG not in next((l for l in focus.splitlines() if 'mCurrentFocus' in l), ''), 'the window is still in front')


# --- leaving

def leaving(leave):
    """Types, leaves with [leave], and checks the typing is copied at once and comes back at the next start."""
    fresh('kept words')
    leave()
    # Well inside the ten seconds after which the engine would copy it anyway.
    expect(within(2, recovery_copies), 'no recovery copy two seconds after leaving')
    force_stop()  # As Android may, with no warning.
    launch()
    expect(has('Unsaved documents'), 'the document is not offered at the next start')
    tap('Restore')
    expect(words(2), 'the restored document does not have the two words typed')


def home_keeps_the_latest_typing():
    leaving(lambda: key('HOME'))


def a_swipe_in_recents_keeps_the_latest_typing():
    leaving(swipe_away)


# --- saving through a document provider (Test Drive)

def save_to_drive(name):
    """Save, and in the picker the first time: Test Drive, the file [name]."""
    tap('Save')
    wait('SAVE')
    if not has('Files from Test Drive'):
        tap('Show roots')
        tap('Test Drive')
    # The suggested name (Document1.docx, …, since untitled windows are numbered); the drive was emptied, so it is the
    # only .docx on screen.
    tap('.docx', exact=False)
    key('MOVE_END')
    for _ in range(20):
        key('DEL')
    typing(name)
    tap('SAVE')


def same_text(a, b):
    return a.strip().lower() == b.strip().lower()


def saving_through_a_provider():
    adb('shell', f'rm -rf {DRIVE}/files/docs')
    mode('ok')
    fresh('alpha bravo')
    save_to_drive('check.docx')
    expect(within(15, lambda: same_text(drive_text('check.docx'), 'alpha bravo')), f'saved: the file holds {drive_text("check.docx")!r}')
    saved = drive_text('check.docx')

    mode('readonly')
    typing(' charlie')
    tap('Save')
    expect(within(15, lambda: has('Not saved')), 'a refused save did not say Not saved')
    expect(drive_text('check.docx') == saved, 'a refused save changed the file')
    tap('OK')

    mode('cutonce')
    tap('Save')
    expect(within(15, lambda: has('still holds what it held before')), 'a save cut off once did not say the file is as it was')
    expect(drive_text('check.docx') == saved, 'a save cut off once left the file changed')
    tap('OK')

    mode('ok')
    tap('Save')
    expect(within(15, lambda: same_text(drive_text('check.docx'), 'alpha bravo charlie')), 'the next save did not get to the file')


def drive_has(name, text):
    """Whether the drive's .odt [name] holds [text] (an OpenDocument file is a zip with its text in content.xml)."""
    data = drive_bytes(name)
    if data is None:
        return False
    try:
        return text in zipfile.ZipFile(io.BytesIO(data)).read('content.xml').decode()
    except (zipfile.BadZipFile, KeyError):
        return False


def exporting_a_copy_keeps_the_document():
    """File › Export a Copy (#102) writes the copy through the provider and leaves the document its own file and its
    unsaved changes: the next Save goes to the document's file, not the copy."""
    adb('shell', f'rm -rf {DRIVE}/files/docs')
    mode('ok')
    fresh('alpha bravo')
    save_to_drive('own.docx')
    expect(within(15, lambda: same_text(drive_text('own.docx'), 'alpha bravo')), f'saved: the file holds {drive_text("own.docx")!r}')
    typing(' charlie')

    tap('Menu')
    tap('Export a Copy…')
    tap('OpenDocument text (.odt)')
    wait('SAVE')
    if not has('Files from Test Drive'):
        tap('Show roots')
        tap('Test Drive')
    tap('SAVE')
    expect(within(15, lambda: drive_has('own.odt', 'charlie')), 'the copy did not reach the drive with the latest text')
    expect(same_text(drive_text('own.docx'), 'alpha bravo'), f'the copy changed the document\'s file: {drive_text("own.docx")!r}')

    tap('Save')
    expect(within(15, lambda: same_text(drive_text('own.docx'), 'alpha bravo charlie')),
           f'Save after the copy did not go to the document\'s own file: {drive_text("own.docx")!r}')


CHECKS = [
    back_asks_and_cancel_keeps_the_window,
    back_dont_save_closes_and_keeps_nothing,
    back_with_nothing_unsaved_goes_home,
    home_keeps_the_latest_typing,
    a_swipe_in_recents_keeps_the_latest_typing,
    saving_through_a_provider,
    exporting_a_copy_keeps_the_document,
]


def main(words_given):
    for package in (PKG, 'dev.testdrive'):
        if not adb('shell', 'pm', 'path', package).strip():
            sys.exit(f'{package} is not installed: see README.md')
    root()
    # An emulator has a hardware keyboard, with which Android may keep the one on screen down.
    adb('shell', 'settings', 'put', 'secure', 'show_ime_with_hard_keyboard', '1')
    adb('logcat', '-b', 'crash', '-c')
    chosen = [c for c in CHECKS if not words_given or any(w in c.__name__ for w in words_given)]
    failed = []
    for check in chosen:
        name = check.__name__.replace('_', ' ')
        try:
            check()
            print(f'PASS  {name}', flush=True)
        except (Failed, SystemExit) as e:
            # A wait or tap that gives up exits; here that is this check's failure, and the others still run.
            failed.append(name)
            print(f'FAIL  {name}: {e}', flush=True)
    force_stop()
    mode('ok')
    found = crashes()
    if found:
        print('FAIL  the app crashed:', *found[:5], sep='\n  ')
    print(f'{len(chosen) - len(failed)} of {len(chosen)} checks passed' + ('; the app crashed' if found else ''))
    sys.exit(1 if failed or found else 0)


if __name__ == '__main__':
    main(sys.argv[1:])
