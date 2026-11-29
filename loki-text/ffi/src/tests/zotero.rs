//! `ui.zotero.*` against a fake Zotero on a loopback port.

use std::net::TcpListener;
use std::time::Duration;

use serde_json::{Value, json};
use wordcraft_zotero::wire;

use super::{LokiSession, call, loki_session_free, loki_session_new};

/// A fake Zotero making `calls`; returns its port and, once joined, the replies it got.
fn fake_zotero(calls: Vec<Value>) -> (u16, std::thread::JoinHandle<Vec<String>>) {
    let l = TcpListener::bind("127.0.0.1:0").unwrap();
    let port = l.local_addr().unwrap().port();
    let h = std::thread::spawn(move || {
        let (mut s, _) = l.accept().unwrap();
        let _command = wire::read_frame(&mut s).unwrap().unwrap();
        let mut replies = Vec::new();
        for (txid, c) in (1u32..).zip(calls) {
            wire::write_frame(&mut s, txid, &serde_json::to_vec(&c).unwrap()).unwrap();
            replies.push(String::from_utf8(wire::read_frame(&mut s).unwrap().unwrap().payload).unwrap());
        }
        replies
    });
    (port, h)
}

fn execute(s: *mut LokiSession, command: &str, params: Value) -> Value {
    call(s, "engine.execute", Some(&json!({"command": command, "params": params}).to_string()))
}

/// Poll as the app does until `done` accepts a reply; also says whether any poll changed the document.
fn poll_until(s: *mut LokiSession, done: impl Fn(&Value) -> bool) -> (Value, bool) {
    let mut changed = false;
    for _ in 0..500 {
        let r = call(s, "loki.zoteroPoll", None);
        assert_eq!(r["ok"], true, "{r}");
        changed |= r["result"]["changed"] == true;
        if done(&r["result"]) {
            return (r["result"].clone(), changed);
        }
        std::thread::sleep(Duration::from_millis(10));
    }
    panic!("timed out");
}

fn body(s: *mut LokiSession) -> String {
    call(s, "document.inspect", None)["result"].to_string()
}

#[test]
fn a_citation_session_with_a_question_is_one_undo_step() {
    let (port, server) = fake_zotero(vec![
        json!(["Application_getActiveDocument", [3]]),
        json!(["Document_insertField", [1, "ReferenceMark", 0]]),
        json!(["Field_setCode", [1, 1, "ITEM CSL_CITATION {}"]]),
        json!(["Document_displayAlert", [1, "Keep going?", 1, 2]]),
        json!(["Field_setText", [1, 1, "{\\rtf (Doe, {\\i 2020})}", true]]),
        json!(["Document_complete", [1]]),
    ]);
    let s = loki_session_new();
    execute(s, "text.insert", json!({"text": "Cite: "}));
    let r = execute(s, "ui.zotero.addEditCitation", json!({"port": port}));
    assert_eq!(r["result"], json!({"started": "addEditCitation"}), "{r}");
    assert_eq!(execute(s, "ui.zotero.refresh", json!({"port": port}))["ok"], false, "one session at a time");

    let (asked, _) = poll_until(s, |p| !p["question"].is_null());
    assert_eq!(asked["question"], json!({"text": "Keep going?", "buttons": 2}));
    assert_eq!(execute(s, "ui.zotero.status", json!({}))["result"]["waitingForAnswer"], "Keep going?");
    assert_eq!(execute(s, "ui.zotero.answer", json!({"button": 7}))["ok"], false);
    assert_eq!(execute(s, "ui.zotero.answer", json!({"button": 1}))["result"], json!({"answered": 1}));

    let (ended, changed) = poll_until(s, |p| p["busy"].is_null());
    assert!(changed);
    assert_eq!(ended["ended"]["completed"], true, "{ended}");
    assert!(call(s, "loki.zoteroPoll", None)["result"]["ended"].is_null(), "the end is reported once");
    assert_eq!(server.join().unwrap().get(3).map(String::as_str), Some("1"));
    assert!(body(s).contains("(Doe, "), "{}", body(s));
    assert_eq!(execute(s, "ui.zotero.answer", json!({"button": 1}))["ok"], false);

    execute(s, "edit.undo", json!({}));
    assert!(body(s).contains("Cite: ") && !body(s).contains("Doe"), "{}", body(s));
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

#[test]
fn phones_and_tablets_say_there_is_no_zotero_there() {
    for os in ["android", "ios"] {
        let why = crate::zotero::unavailable(os).unwrap();
        assert!(why.contains("Zotero") && why.contains("computer"), "{why}");
    }
    for os in ["linux", "macos", "windows"] {
        assert_eq!(crate::zotero::unavailable(os), None);
    }
}

#[test]
fn no_zotero_running_is_reported_by_the_poll() {
    let port = TcpListener::bind("127.0.0.1:0").unwrap().local_addr().unwrap().port();
    let s = loki_session_new();
    assert_eq!(execute(s, "ui.zotero.refresh", json!({"port": port}))["ok"], true);
    let (end, changed) = poll_until(s, |p| p["busy"].is_null());
    assert!(!changed);
    assert!(end["ended"]["error"].as_str().is_some_and(|e| e.contains("isn't running")), "{end}");
    assert_eq!(execute(s, "ui.zotero.status", json!({}))["result"]["last"], end["ended"]);
    assert_eq!(execute(s, "ui.zotero.nope", json!({}))["ok"], false);
    assert_eq!(execute(s, "ui.zotero.refresh", json!({"port": 70000}))["ok"], false);
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

#[test]
fn a_pending_citation_does_not_land_in_a_replacement_document() {
    let (port, server) = fake_zotero(vec![
        json!(["Application_getActiveDocument", [3]]),
        json!(["Document_insertField", [1, "ReferenceMark", 0]]),
        json!(["Document_complete", [1]]),
    ]);
    let s = loki_session_new();
    execute(s, "ui.zotero.addEditCitation", json!({"port": port}));
    let r = execute(s, "file.new", json!({"template": "blank"}));
    assert_eq!(r["ok"], true, "{r}");
    let before = body(s);
    let (_, changed) = poll_until(s, |p| p["busy"].is_null());
    assert!(!changed);
    assert!(server.join().unwrap().iter().all(|r| r.starts_with("ERR:")));
    assert_eq!(body(s), before);
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

#[test]
fn the_command_list_has_zotero_on_the_citations_tab() {
    let s = loki_session_new();
    let commands = call(s, "engine.commands", None)["result"].clone();
    for command in wordcraft_zotero::Command::ALL {
        let id = format!("ui.zotero.{}", command.wire_name());
        let found = commands.as_array().unwrap().iter().find(|c| c["id"] == id.as_str()).unwrap_or_else(|| panic!("{id} is not listed"));
        assert!(found["location"].as_str().unwrap().starts_with("Citations › "), "{found}");
    }
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

#[test]
fn the_end_of_a_command_asks_for_a_redraw_for_the_caret_it_moves() {
    let (port, server) = fake_zotero(vec![
        json!(["Application_getActiveDocument", [3]]),
        json!(["Document_insertField", [1, "ReferenceMark", 0]]),
        // Holds the command here, so that completing it comes in a poll with no edit of its own.
        json!(["Document_displayAlert", [1, "Finish?", 1, 0]]),
        json!(["Document_complete", [1]]),
    ]);
    let s = loki_session_new();
    execute(s, "ui.zotero.addEditCitation", json!({"port": port}));
    poll_until(s, |p| !p["question"].is_null());
    execute(s, "ui.zotero.answer", json!({"button": 1}));
    let (_, changed) = poll_until(s, |p| p["busy"].is_null());
    assert!(changed);
    server.join().unwrap();
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}
