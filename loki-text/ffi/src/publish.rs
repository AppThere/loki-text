//! A save that isn't done until a copy reaches the user's file. On Android and iOS the engine writes a copy in the
//! app's storage and calls the document saved; the front end then copies that to the file the user picked, which can
//! fail. `loki.holdUnsaved`, straight after the engine's save, puts the document back to unsaved (so closing asks,
//! and recovery keeps its copy), and `loki.confirmSaved` takes that back once the user's file holds it.

use serde_json::{Value, json};
use wordcraft_engine::Session;

/// Marks the active document unsaved, and answers what `loki.confirmSaved` needs: `{document, rev, clean}`, where
/// `clean` is whether the engine had it as saved (a copy in a format that keeps less leaves it unsaved).
pub(crate) fn hold(session: &mut Session) -> Value {
    let clean = !session.dirty;
    session.touch();
    json!({"document": session.document_id(), "rev": session.rev(), "clean": clean})
}

/// Marks the document saved again, as the engine had it: only the one that was held, and only if nothing has changed
/// it since. Answers `{saved}`.
pub(crate) fn confirm(session: &mut Session, held: &Value) -> Value {
    let number = |k: &str| held.get(k).and_then(Value::as_u64);
    let saved = held.get("clean").and_then(Value::as_bool) == Some(true)
        && number("document") == Some(session.document_id())
        && number("rev") == Some(session.rev());
    if saved {
        session.dirty = false;
    }
    json!({"saved": saved})
}
