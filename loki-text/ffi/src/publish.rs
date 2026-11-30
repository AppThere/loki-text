//! A save that isn't done until a copy reaches the user's file. On Android and iOS the engine writes a copy in the
//! app's storage and calls the document saved; the front end then copies that to the file the user picked, which can
//! fail. `loki.holdUnsaved`, straight after the engine's save, puts the document back to unsaved (so closing asks,
//! and recovery keeps its copy), and `loki.confirmSaved` takes that back once the user's file holds it.

use serde_json::{Value, json};
use wordcraft_doc::Document;
use wordcraft_engine::Session;

/// What a held save wrote, to tell whether the document has changed since.
struct Written {
    token: u64,
    document: u64,
    rev: u64,
    // Compared as well as the revision: a password, a table style and a list definition change with no new one.
    content: Document,
    password: Option<wordcraft_engine::Password>,
}

/// A session's latest held save. Saves to different files can be under way together; a newer hold replaces the older
/// one, whose confirmation then leaves the document unsaved.
#[derive(Default)]
pub(crate) struct Held {
    next: u64,
    written: Option<Written>,
}

/// Marks the active document unsaved, and answers `{token, keepsAll}`: the token for `loki.confirmSaved`, and whether
/// the engine had the document as saved. Only then can it be confirmed: a copy in a format that keeps less (plain text,
/// a page image) leaves it unsaved, and `keepsAll` false tells that apart from a change made while copying.
pub(crate) fn hold(held: &mut Held, session: &mut Session) -> Value {
    held.next = held.next.wrapping_add(1);
    let clean = !session.dirty;
    session.touch();
    held.written = clean.then(|| Written {
        token: held.next,
        document: session.document_id(),
        rev: session.rev(),
        content: session.doc.clone(),
        password: session.password.clone(),
    });
    json!({"token": held.next, "keepsAll": clean})
}

/// Marks the held document saved again: only if it is the one on screen and nothing has changed it since. Answers
/// `{saved}`.
pub(crate) fn confirm(held: &mut Held, session: &mut Session, params: &Value) -> Value {
    let token = params.get("token").and_then(Value::as_u64);
    let Some(written) = held.written.take_if(|w| Some(w.token) == token) else {
        return json!({"saved": false});
    };
    let saved = written.document == session.document_id()
        && written.rev == session.rev()
        && written.password == session.password
        && written.content == session.doc;
    if saved {
        session.dirty = false;
    }
    json!({"saved": saved})
}
