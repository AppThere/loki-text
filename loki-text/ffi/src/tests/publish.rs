//! `loki.holdUnsaved` and `loki.confirmSaved`: a save that still has to be copied to the user's file.

use serde_json::{Value, json};

use super::{LokiSession, call, loki_session_free, loki_session_new};

fn run(s: *mut LokiSession, command: &str, params: Value) -> Value {
    let r = call(s, "engine.execute", Some(&json!({"command": command, "params": params}).to_string()));
    assert_eq!(r["ok"], true, "{command}: {r}");
    r["result"].clone()
}

fn dirty(s: *mut LokiSession) -> bool {
    run(s, "file.info", json!({}))["dirty"].as_bool().unwrap()
}

fn hold(s: *mut LokiSession) -> Value {
    let r = call(s, "loki.holdUnsaved", None);
    assert_eq!(r["ok"], true, "{r}");
    r["result"].clone()
}

fn confirm(s: *mut LokiSession, held: &Value) {
    let r = call(s, "loki.confirmSaved", Some(&held.to_string()));
    assert_eq!(r["ok"], true, "{r}");
}

/// A session whose document the engine has just written to a file of its own, as it does before the copy.
fn saved_to_staging(name: &str) -> (*mut LokiSession, std::path::PathBuf) {
    let path = std::env::temp_dir().join(format!("loki-publish-{}-{name}", std::process::id()));
    let s = loki_session_new();
    run(s, "text.insert", json!({"text": "Draft"}));
    run(s, "file.saveAs", json!({"path": path.to_str().unwrap()}));
    (s, path)
}

fn done(s: *mut LokiSession, path: std::path::PathBuf) {
    let _ = std::fs::remove_file(path);
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

#[test]
fn a_held_save_is_unsaved_until_it_is_confirmed() {
    let (s, path) = saved_to_staging("held.docx");
    let held = hold(s);
    assert_eq!(held["keepsAll"], true, "{held}");
    assert!(dirty(s), "not saved until the user's file holds it");
    confirm(s, &held);
    assert!(!dirty(s));
    done(s, path);
}

#[test]
fn an_edit_made_while_copying_is_not_taken_as_saved() {
    let (s, path) = saved_to_staging("edited.docx");
    let held = hold(s);
    run(s, "text.insert", json!({"text": " and more"}));
    confirm(s, &held);
    assert!(dirty(s));
    done(s, path);
}

/// Saving plain text over a document that isn't one is a copy: the engine leaves it unsaved, and so must confirming.
/// The hold says so, so that the app can tell it from a change made on the way.
#[test]
fn confirming_a_copy_in_a_lossy_format_does_not_mark_the_document_saved() {
    let (s, path) = saved_to_staging("lossy.docx");
    run(s, "text.insert", json!({"text": " unsaved"}));
    let copy = path.with_extension("txt");
    run(s, "file.save", json!({"path": copy.to_str().unwrap()}));
    let held = hold(s);
    assert_eq!(held["keepsAll"], false, "{held}");
    confirm(s, &held);
    assert!(dirty(s));
    let _ = std::fs::remove_file(copy);
    done(s, path);
}

#[test]
fn confirming_nonsense_changes_nothing() {
    let (s, path) = saved_to_staging("nonsense.docx");
    run(s, "text.insert", json!({"text": "x"}));
    hold(s);
    for held in [json!({}), json!({"token": 99}), json!({"token": "1"}), json!({"clean": true})] {
        confirm(s, &held);
        assert!(dirty(s), "{held}");
    }
    done(s, path);
}

/// Some commands change what a save would write without a new revision: confirming must see the change itself.
#[test]
fn a_change_without_a_new_revision_is_not_taken_as_saved() {
    for (command, params) in
        [("file.encrypt", json!({"password": "correct horse battery"})), ("table.newStyle", json!({"name": "Mine", "apply": false}))]
    {
        let (s, path) = saved_to_staging("norev.docx");
        let held = hold(s);
        run(s, command, params);
        confirm(s, &held);
        assert!(dirty(s), "{command}");
        done(s, path);
    }
}

/// Ticks recovery in `sessions` for `time`, as the app does.
fn tick_for(sessions: &[*mut LokiSession], time: std::time::Duration) {
    let start = std::time::Instant::now();
    while start.elapsed() < time {
        for s in sessions {
            call(*s, "loki.recoveryTick", None);
        }
        std::thread::sleep(std::time::Duration::from_millis(50));
    }
}

/// The recovery copies a later run finds in `dir`.
fn offered(dir: &std::path::Path) -> usize {
    let next = loki_session_new();
    call(next, "loki.enableRecovery", Some(&json!({"dir": dir.to_str().unwrap()}).to_string()));
    let mut count = 0;
    for _ in 0..40 {
        call(next, "loki.recoveryTick", None);
        // Refused while the worker is busy: asked again on the next turn.
        call(next, "engine.execute", Some(r#"{"command":"file.recover","params":{"refresh":true}}"#));
        std::thread::sleep(std::time::Duration::from_millis(25));
        count = run(next, "file.recover", json!({}))["documents"].as_array().map_or(0, Vec::len);
    }
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(next) };
    count
}

/// Takes the engine's ten seconds before a first recovery copy, once for both sessions.
#[test]
fn recovery_keeps_a_held_save_and_lets_a_confirmed_one_go() {
    let root = std::env::temp_dir().join(format!("loki-publish-recovery-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&root);
    let dirs = [root.join("held"), root.join("confirmed")];
    let saves: Vec<_> = dirs
        .iter()
        .zip(["recover-held.docx", "recover-confirmed.docx"])
        .map(|(dir, name)| {
            let (s, path) = saved_to_staging(name);
            let r = call(s, "loki.enableRecovery", Some(&json!({"dir": dir.to_str().unwrap()}).to_string()));
            assert_eq!(r["ok"], true, "{r}");
            (s, path, hold(s))
        })
        .collect();
    let sessions: Vec<_> = saves.iter().map(|(s, ..)| *s).collect();
    tick_for(&sessions, std::time::Duration::from_secs(11));
    confirm(saves[1].0, &saves[1].2);
    tick_for(&sessions, std::time::Duration::from_secs(1));
    for (s, path, _) in saves {
        done(s, path);
    }
    assert_eq!(offered(&dirs[0]), 1, "the copy of a save that never got there is kept");
    assert_eq!(offered(&dirs[1]), 0, "a saved document needs none");
    let _ = std::fs::remove_dir_all(&root);
}

/// Two saves under way together: the first to arrive says nothing about the document once a later one has started.
#[test]
fn confirming_an_earlier_save_does_not_mark_the_document_saved() {
    let (s, path) = saved_to_staging("two.docx");
    let first = hold(s);
    let other = path.with_extension("2.docx");
    run(s, "file.saveAs", json!({"path": other.to_str().unwrap()}));
    let second = hold(s);
    confirm(s, &first);
    assert!(dirty(s));
    confirm(s, &second);
    assert!(!dirty(s), "the later one still counts");
    let _ = std::fs::remove_file(other);
    done(s, path);
}

/// Markdown Source keeps what is typed apart from the document until the view is left.
#[test]
fn markdown_source_typed_while_copying_is_not_taken_as_saved() {
    let path = std::env::temp_dir().join(format!("loki-publish-{}-source.md", std::process::id()));
    std::fs::write(&path, "Draft").unwrap();
    let s = loki_session_new();
    run(s, "file.open", json!({"path": path.to_str().unwrap()}));
    // Loki Text refuses to turn the view on (it has no editor for it yet), so the engine is asked directly.
    // SAFETY: from `loki_session_new`, not freed yet.
    let on = unsafe { (*s).inner.session.run("view.markdownSource", &json!({"value": true})) };
    assert!(on.is_ok(), "{on:?}");
    run(s, "file.save", json!({}));
    assert!(!dirty(s), "the engine has it as saved");
    let held = hold(s);
    run(s, "view.markdownSourceText", json!({"text": "Draft, and typed while copying"}));
    confirm(s, &held);
    assert!(dirty(s));
    done(s, path);
}

/// Leaving the app, the system may end it with no warning: what is unsaved is copied at once, not ten seconds on.
/// A document with a password gets no copy, as at any other time.
#[test]
fn copying_now_keeps_unsaved_work_without_waiting() {
    let root = std::env::temp_dir().join(format!("loki-publish-copy-now-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&root);
    let dirs = [root.join("plain"), root.join("password")];
    for (dir, password) in dirs.iter().zip([false, true]) {
        let s = loki_session_new();
        let r = call(s, "loki.enableRecovery", Some(&json!({"dir": dir.to_str().unwrap()}).to_string()));
        assert_eq!(r["ok"], true, "{r}");
        if password {
            run(s, "file.encrypt", json!({"password": "correct horse battery"}));
        }
        run(s, "text.insert", json!({"text": "Typed just before leaving"}));
        let r = call(s, "loki.recoveryCopyNow", None);
        assert_eq!(r["ok"], true, "{r}");
        // Ended, as the system may: nothing more is ticked or tidied.
        // SAFETY: from `loki_session_new`, freed once.
        unsafe { loki_session_free(s) };
    }
    assert_eq!(offered(&dirs[0]), 1, "the unsaved document is offered at the next start");
    assert_eq!(offered(&dirs[1]), 0, "one with a password is not copied");
    let _ = std::fs::remove_dir_all(&root);
}

/// Changes given up ("Don't save") before their first copy stay given up: closing the window right after, which
/// copies what is unsaved at once, must not bring them back at the next start.
#[test]
fn given_up_changes_are_not_copied_on_leaving() {
    let dir = std::env::temp_dir().join(format!("loki-publish-given-up-{}", std::process::id()));
    let _ = std::fs::remove_dir_all(&dir);
    let s = loki_session_new();
    let r = call(s, "loki.enableRecovery", Some(&json!({"dir": dir.to_str().unwrap()}).to_string()));
    assert_eq!(r["ok"], true, "{r}");
    run(s, "text.insert", json!({"text": "Given up"}));
    assert_eq!(call(s, "loki.recoveryDiscard", None)["ok"], true);
    assert_eq!(call(s, "loki.recoveryCopyNow", None)["ok"], true);
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
    assert_eq!(offered(&dir), 0);
    let _ = std::fs::remove_dir_all(&dir);
}
