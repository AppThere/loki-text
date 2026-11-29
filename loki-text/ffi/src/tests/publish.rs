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
#[test]
fn confirming_a_copy_in_a_lossy_format_does_not_mark_the_document_saved() {
    let (s, path) = saved_to_staging("lossy.docx");
    run(s, "text.insert", json!({"text": " unsaved"}));
    let copy = path.with_extension("txt");
    run(s, "file.save", json!({"path": copy.to_str().unwrap()}));
    let held = hold(s);
    confirm(s, &held);
    assert!(dirty(s));
    let _ = std::fs::remove_file(copy);
    done(s, path);
}

#[test]
fn confirming_nonsense_changes_nothing() {
    let (s, path) = saved_to_staging("nonsense.docx");
    run(s, "text.insert", json!({"text": "x"}));
    for held in [json!({}), json!({"clean": true}), json!({"clean": true, "document": 99, "rev": 0}), json!({"clean": "yes"})] {
        confirm(s, &held);
        assert!(dirty(s), "{held}");
    }
    done(s, path);
}
