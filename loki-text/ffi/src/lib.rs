//! C ABI over the WordCraft engine, for Loki Text's Kotlin Multiplatform front end.
//!
//! The surface is small on purpose. Everything the UI does is a command or a control-protocol
//! method (`docs/control-protocol.md`), so one JSON call covers it:
//!
//! * [`loki_session_new`] / [`loki_session_free`]: an in-process editing session.
//! * [`loki_call`]: `method` + JSON `params` in, `{"ok":true,"result":…}` or
//!   `{"ok":false,"error":"…"}` out (free with [`loki_string_free`]).
//! * [`loki_render_page`]: one page as straight-alpha RGBA8 (free with [`loki_buffer_free`]).
//!
//! Never crash: every entry point catches panics and reports them as errors; null and non-UTF-8
//! arguments are errors, not UB. The one `unsafe` area is this file's pointer handling.
#![deny(clippy::unwrap_used, clippy::expect_used, clippy::panic, clippy::unimplemented, clippy::todo, clippy::unreachable)]

use std::ffi::{CStr, CString, c_char};
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::ptr;
use std::sync::{Arc, Weak};

use serde_json::{Value, json};
use wordcraft_layout::DocLayout;
use wordcraft_mcp::{Backend, Headless};

mod dialogs;
mod embedded;
// The desktop front end's reading of comment and change times, shared so both show the same time: the UTC time a
// document keeps wins and shows in the user's zone (chrono's local zone), and a time without one shows as written.
#[path = "../../../crates/ui-egui/src/local_time.rs"]
mod local_time;
mod plurals;
mod pointer;
mod publish;
mod state;
mod zotero;

/// Opaque to C. One per open window/document tab.
pub struct LokiSession {
    inner: Headless,
    /// Where the undo history stood when a drag's preview began (`loki.preview`): the next preview and
    /// `loki.endPreview` take back every step since, and nothing before it.
    preview: Option<u64>,
    /// The layout `loki.layoutId` last saw, and the number it gave it. Held weakly: its address isn't reused while this
    /// remembers it, and the layout itself can be let go.
    layout_seen: (Weak<DocLayout>, u64),
    /// What the last strip drew over its page's paper, for the next one (see [`SliceLayers`]).
    slice_layers: Option<SliceLayers>,
    /// The Zotero command in flight, if one is (see `zotero`).
    zotero: zotero::ZoteroLink,
    /// The save waiting to reach the user's file, if one is (see `publish`).
    held: publish::Held,
}

/// A page's layers, kept from strip to strip: building them takes the whole page, which in a reflowing view is the
/// whole document. They belong to one layout, page and set of display options (dimming changes without a new layout).
struct SliceLayers {
    /// Held weakly, like `layout_seen`: its address isn't reused while this remembers it.
    layout: Weak<DocLayout>,
    page: u32,
    display: String,
    layers: wordcraft_render::PageLayers,
}

/// Takes back the preview in the document, if there is one: the steps recorded since it began, and no others.
fn end_preview(session: &mut LokiSession) {
    if let Some(mark) = session.preview.take() {
        session.inner.session.revert_since(mark);
    }
}

/// Largest page bitmap `loki_render_page` returns (width × height, pixels): 8192² ≈ 256 MiB of RGBA.
const MAX_PIXELS: u64 = 8192 * 8192;

fn reply(v: Value) -> *mut c_char {
    // JSON text never contains NUL, but fall back to a fixed error rather than panic.
    CString::new(v.to_string()).or_else(|_| CString::new(r#"{"ok":false,"error":"reply contained NUL"}"#)).map_or(ptr::null_mut(), CString::into_raw)
}

fn err(msg: impl Into<String>) -> *mut c_char {
    reply(json!({"ok": false, "error": msg.into()}))
}

/// The reply to a command the engine refused: its words, and for a document that has a password a `code` as well
/// (`passwordRequired` when none was given, `wrongPassword` when it was not the right one), so the app asks for it, or
/// asks again, without reading the words. The engine's own checks decide; every other refusal has no code.
fn refused(msg: String) -> *mut c_char {
    let code = if wordcraft_engine::io::needs_password(&msg) {
        Some("passwordRequired")
    } else if wordcraft_engine::io::wrong_password(&msg) {
        Some("wrongPassword")
    } else {
        None
    };
    match code {
        Some(code) => reply(json!({"ok": false, "error": msg, "code": code})),
        None => err(msg),
    }
}

/// Borrow a C string as UTF-8. `None` for null or invalid UTF-8.
///
/// # Safety
/// `p` is null or points to a NUL-terminated string valid for the call.
unsafe fn str_arg<'a>(p: *const c_char) -> Option<&'a str> {
    if p.is_null() {
        return None;
    }
    // SAFETY: non-null and NUL-terminated per the caller's contract.
    unsafe { CStr::from_ptr(p) }.to_str().ok()
}

/// Create a session holding a blank document. Free with [`loki_session_free`]. Null on failure.
#[unsafe(no_mangle)]
pub extern "C" fn loki_session_new() -> *mut LokiSession {
    catch_unwind(|| {
        Box::into_raw(Box::new(LokiSession {
            inner: Headless::default(),
            preview: None,
            layout_seen: (Weak::new(), 0),
            slice_layers: None,
            zotero: Default::default(),
            held: Default::default(),
        }))
    })
    .unwrap_or(ptr::null_mut())
}

/// Free a session. Null is ignored. The pointer must not be used afterwards.
///
/// # Safety
/// `s` is null or came from [`loki_session_new`] and has not been freed.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn loki_session_free(s: *mut LokiSession) {
    if s.is_null() {
        return;
    }
    // SAFETY: from `Box::into_raw` in `loki_session_new`, freed once (caller's contract).
    let mut b = unsafe { Box::from_raw(s) };
    // A clean close removes the recovery copies of documents that were saved or closed; a dirty document keeps its own.
    drop(catch_unwind(AssertUnwindSafe(move || {
        b.inner.session.finish_recovery();
        drop(b);
    })));
}

/// Call a control-protocol method (`engine.execute`, `engine.commands`, `document.inspect`,
/// `render.page`, …). `params_json` may be null for `{}`. Returns a JSON string to free with
/// [`loki_string_free`]; null only if allocation failed.
///
/// # Safety
/// `s` came from [`loki_session_new`] and is not used concurrently; `method` and `params_json`
/// are null or NUL-terminated.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn loki_call(s: *mut LokiSession, method: *const c_char, params_json: *const c_char) -> *mut c_char {
    // SAFETY: caller's contract.
    let (Some(session), Some(method)) = (unsafe { s.as_mut() }, unsafe { str_arg(method) }) else {
        return err("null session or method");
    };
    // SAFETY: caller's contract.
    let params = match unsafe { str_arg(params_json) } {
        None if params_json.is_null() => json!({}),
        None => return err("params are not UTF-8"),
        Some(t) => match serde_json::from_str::<Value>(t) {
            Ok(v) => v,
            Err(e) => return err(format!("bad params JSON: {e}")),
        },
    };
    // Checked before any method runs a command: `engine.execute`, the protocol's `command`, a drag's `loki.preview`, and
    // a command called by its own id all reach the engine.
    let (command, command_params) = match method {
        "engine.execute" | "command" | "loki.preview" => {
            (params.get("command").and_then(Value::as_str).unwrap_or_default(), params.get("params").unwrap_or(&Value::Null))
        }
        other => (other, &params),
    };
    if let Some(why) = unsupported(command, command_params) {
        return err(why);
    }
    if method == "loki.selection" {
        return match catch_unwind(AssertUnwindSafe(|| selection_geometry(&mut session.inner.session))) {
            Ok(v) => reply(json!({"ok": true, "result": v})),
            Err(_) => err("internal error (panic caught) reading the selection"),
        };
    }
    if method == "loki.holdUnsaved" || method == "loki.confirmSaved" {
        let (held, sess) = (&mut session.held, &mut session.inner.session);
        let hold = method == "loki.holdUnsaved";
        return match catch_unwind(AssertUnwindSafe(|| if hold { publish::hold(held, sess) } else { publish::confirm(held, sess, &params) })) {
            Ok(v) => reply(json!({"ok": true, "result": v})),
            Err(_) => err("internal error (panic caught) saving"),
        };
    }
    if method == "loki.pluralTable" {
        return match catch_unwind(AssertUnwindSafe(|| plurals::table(&params))) {
            Ok(v) => reply(json!({"ok": true, "result": v})),
            Err(_) => err("internal error (panic caught) reading plural rules"),
        };
    }
    if method == "engine.execute" || method == "command" {
        // The front end's own commands, as the egui app has them: the engine doesn't know Zotero.
        if let Some(name) = params.get("command").and_then(Value::as_str).and_then(|c| c.strip_prefix(zotero::PREFIX)) {
            let (link, sess) = (&mut session.zotero, &session.inner.session);
            let inner = params.get("params").unwrap_or(&Value::Null);
            return match catch_unwind(AssertUnwindSafe(|| zotero::command(link, sess, name, inner))) {
                Ok(Ok(v)) => reply(json!({"ok": true, "result": v})),
                Ok(Err(e)) => err(e),
                Err(_) => err("internal error (panic caught) talking to Zotero"),
            };
        }
    }
    if method == "loki.zoteroPoll" {
        let (link, sess) = (&mut session.zotero, &mut session.inner.session);
        return match catch_unwind(AssertUnwindSafe(|| zotero::poll(link, sess))) {
            Ok(v) => reply(json!({"ok": true, "result": v})),
            Err(_) => {
                session.zotero.abort();
                err("internal error (panic caught) answering Zotero")
            }
        };
    }
    if method == "loki.layoutId" {
        // Strips of one picture of the pages are drawn at different times: the app draws more only while this holds.
        let (sess, seen) = (&mut session.inner.session, &mut session.layout_seen);
        return match catch_unwind(AssertUnwindSafe(|| {
            let now = sess.layout();
            if !ptr::eq(seen.0.as_ptr(), Arc::as_ptr(&now)) {
                *seen = (Arc::downgrade(&now), seen.1.wrapping_add(1));
            }
            seen.1
        })) {
            Ok(v) => reply(json!({"ok": true, "result": v})),
            Err(_) => err("internal error (panic caught) laying out the pages"),
        };
    }
    if method == "loki.pages" {
        // Each page's size in points, so the app can make room for all of them and draw only the ones in view; the
        // colour its paper is drawn, for the places of pages not drawn yet; and whether the app's screen paper tint goes
        // over it: not over Read Mode's own sepia or inverse, nor dark pages.
        let sess = &mut session.inner.session;
        return match catch_unwind(AssertUnwindSafe(|| {
            let layout = sess.layout();
            let opts = render_options(sess);
            let c = opts.paper_of(&sess.doc);
            let v = &sess.view;
            let tint = !opts.dark && !(v.read_mode && v.read_page_color != wordcraft_engine::cmd::view::ReadPageColor::None);
            let paper = format!("{:02X}{:02X}{:02X}", c.0, c.1, c.2);
            layout.pages.iter().map(|p| json!({"w": p.w, "h": p.h, "paper": paper, "screenTint": tint})).collect::<Vec<_>>()
        })) {
            Ok(v) => reply(json!({"ok": true, "result": v})),
            Err(_) => err("internal error (panic caught) laying out the pages"),
        };
    }
    if matches!(method, "loki.hit" | "loki.tableSpot" | "loki.changeAt" | "loki.linkAt") {
        // What is under a pointer (see `pointer`): read-only, so no undo step and no dirty flag.
        let sess = &mut session.inner.session;
        return match catch_unwind(AssertUnwindSafe(|| match method {
            "loki.hit" => pointer::hit(sess, &params),
            "loki.changeAt" => pointer::change_at(sess, &params),
            "loki.linkAt" => pointer::link_at(sess, &params),
            _ => pointer::table_spot(sess, &params),
        })) {
            Ok(v) => reply(json!({"ok": true, "result": v})),
            Err(_) => err("internal error (panic caught) hit-testing the page"),
        };
    }
    if matches!(method, "loki.dropCap" | "loki.paraLines" | "loki.dateFormats") {
        // What the app's Drop Cap, Tabs, Borders and Shading, and Date and Time dialogs open with (see `dialogs`).
        let sess = &session.inner.session;
        return match catch_unwind(AssertUnwindSafe(|| match method {
            "loki.dropCap" => dialogs::drop_cap(sess),
            "loki.paraLines" => dialogs::para_lines(sess),
            _ => dialogs::date_formats(&params),
        })) {
            Ok(v) => reply(json!({"ok": true, "result": v})),
            Err(_) => err("internal error (panic caught) reading a dialog's values"),
        };
    }
    if method == "loki.runSteps" {
        // A dialog that changes more than one thing is one Undo (see `dialogs`).
        return match catch_unwind(AssertUnwindSafe(|| dialogs::run_steps(&mut session.inner, &params))) {
            Ok(Ok(v)) => reply(json!({"ok": true, "result": v})),
            Ok(Err(e)) => err(e),
            Err(_) => err("internal error (panic caught) running a dialog's commands"),
        };
    }
    if method == "loki.commandState" {
        return match catch_unwind(AssertUnwindSafe(|| state::command_state(&mut session.inner.session))) {
            Ok(v) => reply(json!({"ok": true, "result": v})),
            Err(_) => err("internal error (panic caught) reading command state"),
        };
    }
    if method == "loki.openEmbeddedWith" {
        return match catch_unwind(AssertUnwindSafe(|| embedded::open_with(&session.inner.session))) {
            Ok(Ok(v)) => reply(json!({"ok": true, "result": v})),
            Ok(Err(e)) => err(e),
            Err(_) => err("internal error (panic caught) opening an embedded file"),
        };
    }
    if method == "loki.speechVoice" {
        // A front end with a voice of its own (Android's text-to-speech) reads the sentences itself: the player then holds
        // each one, playing, until the front end moves it on (`readAloud.next`) or stops it, instead of reaching for a
        // speech program the platform doesn't have.
        let own = params.get("own").and_then(Value::as_bool).unwrap_or(true);
        session.inner.session.read_aloud.backend =
            if own { wordcraft_engine::speech::Backend::Hold } else { wordcraft_engine::speech::Backend::System };
        return reply(json!({"ok": true, "result": null}));
    }
    if method == "loki.preview" || method == "loki.endPreview" {
        // A drag shown as it goes (a table's column border, its move handle): each `loki.preview` takes back the last one
        // and runs the command afresh from where the drag began, so the pages show the real result; `loki.endPreview`
        // takes back the last one before the drag's own command runs. Only a step the preview made is ever undone: a
        // command that changed nothing leaves nothing to take back.
        let done = catch_unwind(AssertUnwindSafe(|| -> Result<Value, String> {
            end_preview(session);
            if method == "loki.endPreview" {
                return Ok(Value::Null);
            }
            // The preview is a step of its own: it must not join the typing before it, or taking it back takes that too.
            session.inner.session.close_typing();
            let mark = session.inner.session.undo_mark();
            let result = session.inner.call("engine.execute", params.clone());
            let applied = session.inner.session.undo_mark() != mark;
            if applied {
                session.preview = Some(mark);
            }
            Ok(json!({"applied": applied, "result": result?}))
        }));
        return match done {
            Ok(Ok(v)) => reply(json!({"ok": true, "result": v})),
            Ok(Err(e)) => err(e),
            Err(_) => err("internal error (panic caught) in a preview"),
        };
    }
    if method.starts_with("loki.recovery") || method == "loki.enableRecovery" {
        // Local recovery (see docs/recovery.md): the engine keeps a copy of unsaved work in a folder this front end
        // names, from `tick`s it is given; the front end lists and restores copies with `file.recover`.
        let sess = &mut session.inner.session;
        let done = catch_unwind(AssertUnwindSafe(|| -> Result<(), String> {
            match method {
                "loki.enableRecovery" => {
                    let dir = params.get("dir").and_then(Value::as_str).filter(|d| !d.is_empty()).ok_or("dir is required")?;
                    sess.enable_recovery(std::path::PathBuf::from(dir), std::sync::Arc::new(|| {}))
                }
                "loki.recoveryTick" => {
                    sess.recovery_tick();
                    Ok(())
                }
                // The window is out of sight, and the system may end the app without warning.
                "loki.recoveryCopyNow" => {
                    sess.recovery_copy_now();
                    Ok(())
                }
                // The user gave up the document's unsaved changes: its copy goes with them.
                "loki.recoveryDiscard" => {
                    sess.discard_recovery_copy();
                    Ok(())
                }
                other => Err(format!("unknown method {other}")),
            }
        }));
        return match done {
            Ok(Ok(())) => reply(json!({"ok": true, "result": null})),
            Ok(Err(e)) => err(e),
            Err(_) => err("internal error (panic caught) in recovery"),
        };
    }
    if method == "loki.uiRequests" {
        // What commands asked the front end to do since the last call (open a dialog or a picker,
        // switch the interface theme, close the window), oldest first. Reading them clears them.
        let requests = std::mem::take(&mut session.inner.session.ui_requests);
        return reply(json!({"ok": true, "result": requests}));
    }
    if method == "loki.viewport" {
        // Reflowing views (Web Layout, Read Mode) wrap to the window; the engine keeps these
        // transient numbers on the session's view and offers no command to set them.
        let dim = |k: &str| params.get(k).and_then(Value::as_f64).filter(|v| v.is_finite()).map(|v| v.clamp(144.0, 20_000.0) as f32);
        let v = &mut session.inner.session.view;
        if let Some(w) = dim("width") {
            v.web_width = w;
            v.read_width = w;
        }
        if let Some(h) = dim("height") {
            v.read_height = h;
        }
        return reply(json!({"ok": true, "result": null}));
    }
    // Times the engine lists as written, which this adds the local reading of; only for the document on screen.
    let local_times = command == "review.comments" && params.get("doc").is_none_or(Value::is_null);
    let command = command.to_owned();
    match catch_unwind(AssertUnwindSafe(|| session.inner.call(method, params))) {
        Ok(Ok(mut result)) => {
            if method == "engine.commands"
                && let Some(list) = result.as_array_mut()
            {
                list.extend(zotero::command_list());
            }
            if local_times {
                add_local_times(&session.inner.session.doc, &mut result);
            }
            add_shown_times(&command, &mut result);
            reply(json!({"ok": true, "result": result}))
        }
        Ok(Err(e)) => refused(e),
        Err(_) => err("internal error (panic caught); the document may have been restored"),
    }
}

/// Gives each comment that `review.comments` lists its time as the user reads it (`when`, `YYYY-MM-DD HH:MM` in local
/// time, empty when it has no date), read as the desktop front end reads it: the engine lists only the time as written.
fn add_local_times(doc: &wordcraft_doc::Document, list: &mut Value) {
    for entry in list.as_array_mut().into_iter().flatten() {
        let when = entry.get("id").and_then(Value::as_u64).and_then(|id| u32::try_from(id).ok()).and_then(|id| doc.comments.get(&id));
        if let (Some(c), Some(o)) = (when, entry.as_object_mut()) {
            o.insert("when".into(), json!(local_time::comment_time(c)));
        }
    }
}

/// Gives the recovery copies `file.recover` lists (`when`) and the properties `file.info` reports (`createdWhen`,
/// `modifiedWhen`) their times as the user reads them, beside the UTC ones the engine keeps (#275). A time without a zone
/// gets none: the app shows it as written.
fn add_shown_times(command: &str, result: &mut Value) {
    let show = |of: &mut Value, time: &str, shown: &str| {
        if let (Some(t), Some(o)) = (of.get(time).and_then(Value::as_str).and_then(|t| stamp_in(&chrono::Local, t)), of.as_object_mut()) {
            o.insert(shown.into(), json!(t));
        }
    };
    match command {
        "file.recover" => {
            for copy in result.get_mut("documents").and_then(Value::as_array_mut).into_iter().flatten() {
                show(copy, "savedAt", "when");
            }
        }
        "file.info" => {
            if let Some(p) = result.get_mut("properties") {
                show(p, "created", "createdWhen");
                show(p, "modified", "modifiedWhen");
            }
        }
        _ => {}
    }
}

/// An ISO-8601 time as `YYYY-MM-DD HH:MM` in the zone `tz`; `None` unless it says which zone it is in itself.
fn stamp_in<Z: chrono::TimeZone>(tz: &Z, iso: &str) -> Option<String> {
    let t = chrono::DateTime::parse_from_rfc3339(iso).ok()?;
    Some(t.with_timezone(tz).naive_local().format("%Y-%m-%d %H:%M").to_string())
}

/// Why Loki Text refuses a command the engine itself would run (its id and params): it asks for something this app
/// does not do, and reporting success would hide that.
pub(crate) fn unsupported(command: &str, params: &Value) -> Option<&'static str> {
    use wordcraft_engine::cmd::view::TextSmoothing;
    // While it is on the engine refuses every edit to the page, and there is no editor here for its text (#135).
    if command == "view.markdownSource" {
        return Some("Loki Text has no editor for Markdown Source yet. Edit the page instead; saving a .md file writes Markdown.");
    }
    let smoothing = || params.get("value").cloned().and_then(|v| serde_json::from_value::<TextSmoothing>(v).ok());
    (command == "view.textSmoothing" && smoothing() == Some(TextSmoothing::Subpixel)).then_some(
        "Loki Text doesn't draw subpixel text: its pages are pictures the screen scales and turns, which would fringe the letters with colour. Choose system or grayscale.",
    )
}

/// What the selection from `a` to `b` shades, by page: the cells chosen in a table (an empty one too), the pieces of a
/// column selection, else its text and the whole table rows in it. As upstream's `selection_page_rects`
/// (`crates/ui-egui/src/canvas.rs`, change the two together), but for a selected object, whose box stays. The first box
/// is where the selection starts and the last where it ends: the app puts the handles there.
fn selected_rects(
    sess: &wordcraft_engine::Session,
    l: &wordcraft_layout::DocLayout,
    a: &wordcraft_doc::Pos,
    b: &wordcraft_doc::Pos,
) -> Vec<(usize, wordcraft_geom::Rect)> {
    use wordcraft_engine::cmd::table_mouse;
    let (doc, hint) = (&sess.doc, sess.page_hint);
    if let Some(range) = sess.cell_range() {
        table_mouse::cell_rects(l, doc, range)
    } else if let Some(pieces) = sess.column_segments() {
        pieces.iter().flat_map(|(from, to)| l.selection_rects(doc, from, to, hint)).collect()
    } else if sess.sel.is_collapsed() {
        Vec::new()
    } else {
        // The engine lists the cells of whole rows after all the text, so the boxes at the two ends are put back there.
        let mut boxes = table_mouse::selection_rects(l, doc, a, b, hint);
        let text = l.selection_rects(doc, a, b, hint);
        let at = |boxes: &[(usize, wordcraft_geom::Rect)], end: Option<&(usize, wordcraft_geom::Rect)>| {
            let (page, r) = end?;
            let mid = wordcraft_geom::Point::new(r.x + r.w / 2.0, r.y + r.h / 2.0);
            boxes.iter().position(|(pg, b)| pg == page && b.contains(mid))
        };
        if let Some(i) = at(&boxes, text.last()) {
            let end = boxes.remove(i);
            boxes.push(end);
        }
        if let Some(i) = at(&boxes, text.first()) {
            let start = boxes.remove(i);
            boxes.insert(0, start);
        }
        boxes
    }
}

/// Where the caret and selection are drawn, in points from each page's top-left: `caret` is
/// `{page, x, top, height, width}` (null when the focus has no place on a page) and `rects` the
/// selection's `{page, x, y, w, h}` boxes (empty for a caret); `collapsed` says it holds no text. Handled here rather than by the
/// engine because the engine's replies carry positions, not geometry.
fn selection_geometry(sess: &mut wordcraft_engine::Session) -> Value {
    let (focus, hint) = (sess.sel.focus.clone(), sess.page_hint);
    let collapsed = sess.sel.is_collapsed();
    // Read before the layout is borrowed: the selection's ends, and the object it holds (if it is one).
    let (a, b) = sess.sel.ordered();
    let picked = wordcraft_engine::cmd::objects::selected(sess);
    // Whether the caret is in a page's header or footer ("header" / "footer"), else null.
    let hf = match focus.story {
        wordcraft_doc::StoryRef::Part(id) => sess.doc.parts.get(&id).and_then(|p| match p.kind {
            wordcraft_doc::PartKind::Header => Some("header"),
            wordcraft_doc::PartKind::Footer => Some("footer"),
            _ => None,
        }),
        wordcraft_doc::StoryRef::Body => None,
    };
    let l = sess.layout();
    let caret = l.caret_on(&focus, hint).map(|c| json!({"page": c.page, "x": c.x, "top": c.top, "height": c.height, "width": c.width}));
    let rects: Vec<Value> =
        selected_rects(sess, &l, &a, &b).into_iter().map(|(pg, r)| json!({"page": pg, "x": r.x, "y": r.y, "w": r.w, "h": r.h})).collect();
    // The selected picture, shape or text box, when the selection is exactly that object: its frame (page
    // points, before rotation), the turn about its centre, and whether it floats (an inline one is moved by the text).
    // `movable` and `sizeOnly` say what a resize may send, as upstream's `movable` and `size_only` do
    // (`crates/ui-egui/src/objects.rs`): one in a table cell takes no new place, and a chart or SmartArt only a size.
    let object = if a.story == b.story && a.path == b.path && b.off == a.off + wordcraft_doc::para::OBJ.len_utf8() {
        picked.and_then(|(pos, o)| {
            let hit = l.object(&pos, hint)?;
            let kind = if hit.text_box.is_some() {
                "textBox"
            } else if matches!(o, wordcraft_doc::para::InlineObject::Image { .. }) {
                "image"
            } else if matches!(o, wordcraft_doc::para::InlineObject::Shape { .. }) {
                "shape"
            } else {
                "object"
            };
            let movable = pos.path.depth() == 0 && (pos.story == wordcraft_doc::StoryRef::Body || hf.is_some());
            let size_only =
                matches!(&o, wordcraft_doc::para::InlineObject::Graphic { graphic, .. } if graphic.chart.is_some() || graphic.smart_art.is_some());
            let r = hit.rect;
            let finite = [r.x, r.y, r.w, r.h, hit.spin.deg].iter().all(|n| n.is_finite());
            // A connector is dragged by its two ends, not framed: where they are (page points).
            let ends = match &o {
                wordcraft_doc::para::InlineObject::Shape { kind, float, .. } if kind.is_connector() => {
                    let (s, e) = wordcraft_doc::connector::ends(r.x, r.y, r.w, r.h, float.flip_h, float.flip_v);
                    json!([{"x": s.0, "y": s.1}, {"x": e.0, "y": e.1}])
                }
                _ => Value::Null,
            };
            finite.then(|| json!({"page": hit.page, "x": r.x, "y": r.y, "w": r.w, "h": r.h, "rotation": hit.spin.deg, "floating": hit.floating(), "movable": movable, "sizeOnly": size_only, "kind": kind, "ends": ends}))
        })
    } else {
        None
    };
    json!({"caret": caret, "rects": rects, "pages": l.pages.len(), "object": object, "hf": hf, "collapsed": collapsed})
}

/// How the session's view draws its pages: formatting marks (Show/Hide ¶ and the always-shown
/// ones), markup, ink, the dark page and Read Mode's paper, and the body dimmed while a header or
/// footer is edited, built from the same view state as the egui front end builds them.
///
/// Page text is drawn the way upstream's `ScreenText::PLATFORM` (`crates/ui-egui/src/screen_text.rs`) draws it:
/// baselines snapped to the pixel grid, macOS's default smoothing there, light hinting on Linux and the BSDs. Left
/// out: the system's own text settings, which egui does not read yet either, and subpixel (LCD) edges, whatever
/// Screen Text Smoothing says: these pages are bitmaps Compose scales and, on phones, turns, which would fringe them
/// with colour, so `subpixel` is refused (`unsupported`) and `system` and `grayscale` both draw greyscale.
fn render_options(sess: &wordcraft_engine::Session) -> wordcraft_render::RenderOptions {
    use wordcraft_engine::cmd::view::ReadPageColor;
    let v = &sess.view;
    let mut opts = wordcraft_render::RenderOptions {
        baseline_snap: true,
        text_darkening: if cfg!(target_os = "macos") { 1.0 } else { 0.0 },
        // Unix desktops: Android and iOS are Unix too, but phones and tablets don't hint.
        hinting: cfg!(all(unix, not(any(target_os = "macos", target_os = "ios", target_os = "android")))),
        lcd: None,
        ..Default::default()
    };
    opts.display.marks = v.marks;
    opts.display.always = sess.prefs.marks;
    opts.display.placeholders = true;
    opts.display.markup = v.show_markup;
    // Ink Replay draws the ink stroke by stroke over pages without it.
    opts.display.hide_ink = v.hide_ink || v.draw.replay;
    opts.display.revisions = sess.prefs.markup.clone();
    // In Read Mode the Page color decides; elsewhere View › Dark Mode does.
    opts.dark = if v.read_mode { v.read_page_color == ReadPageColor::Inverse } else { v.dark_mode };
    opts.dark_paper = wordcraft_render::DARK_PAPER;
    if v.read_mode {
        let sepia = v.read_page_color == ReadPageColor::Sepia;
        opts.read_paper = Some(if sepia { wordcraft_render::SEPIA_PAPER } else { wordcraft_doc::props::Rgb::WHITE });
    }
    let in_header_footer = match sess.sel.focus.story {
        wordcraft_doc::StoryRef::Part(id) => {
            sess.doc.parts.get(&id).is_some_and(|p| matches!(p.kind, wordcraft_doc::PartKind::Header | wordcraft_doc::PartKind::Footer))
        }
        wordcraft_doc::StoryRef::Body => false,
    };
    opts.display.dim_body = in_header_footer;
    opts.display.dim_header = !in_header_footer;
    opts
}

/// Free a string returned by [`loki_call`]. Null is ignored.
///
/// # Safety
/// `p` is null or came from [`loki_call`] and has not been freed.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn loki_string_free(p: *mut c_char) {
    if !p.is_null() {
        // SAFETY: from `CString::into_raw` in `reply`, freed once.
        drop(unsafe { CString::from_raw(p) });
    }
}

/// Render page `page` (0-based) at `scale` pixels per point as straight-alpha RGBA8.
/// On success returns the buffer and sets `*width`, `*height`, `*pages` (total pages); the buffer
/// is `width * height * 4` bytes, freed with [`loki_buffer_free`]. Null on any failure.
///
/// # Safety
/// `s` is as for [`loki_call`]; `width`, `height`, `pages` are null or writable.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn loki_render_page(s: *mut LokiSession, page: u32, scale: f32, width: *mut u32, height: *mut u32, pages: *mut u32) -> *mut u8 {
    // SAFETY: caller's contract.
    let Some(session) = (unsafe { s.as_mut() }) else { return ptr::null_mut() };
    let scale = if scale.is_finite() { scale.clamp(0.1, 6.0) } else { 1.0 };
    let out = catch_unwind(AssertUnwindSafe(|| {
        let sess = &mut session.inner.session;
        let l = sess.layout();
        let pg = l.pages.get(usize::try_from(page).ok()?)?;
        let img = wordcraft_render::render_page(&sess.doc, pg, scale, &render_options(sess));
        if u64::from(img.width) * u64::from(img.height) > MAX_PIXELS {
            return None;
        }
        Some((img.to_straight(), img.width, img.height, u32::try_from(l.pages.len()).unwrap_or(u32::MAX)))
    }));
    let Ok(Some((px, w, h, n))) = out else { return ptr::null_mut() };
    // SAFETY: each out-pointer is null or writable (caller's contract).
    unsafe {
        if let Some(r) = width.as_mut() {
            *r = w;
        }
        if let Some(r) = height.as_mut() {
            *r = h;
        }
        if let Some(r) = pages.as_mut() {
            *r = n;
        }
    }
    Box::into_raw(px.into_boxed_slice()).cast::<u8>()
}

/// Render rows `top..top + rows` of page `page` at `scale` pixels per point, as [`loki_render_page`] draws it. The
/// strip ends where the page does, so `*height` can be less than `rows`. A page of any height can be drawn this way:
/// Web Layout is one page as tall as the document. Null when the strip would be empty, and on any failure.
///
/// # Safety
/// As for [`loki_render_page`].
#[unsafe(no_mangle)]
pub unsafe extern "C" fn loki_render_slice(
    s: *mut LokiSession,
    page: u32,
    scale: f32,
    top: u32,
    rows: u32,
    width: *mut u32,
    height: *mut u32,
    pages: *mut u32,
) -> *mut u8 {
    // SAFETY: caller's contract.
    let Some(session) = (unsafe { s.as_mut() }) else { return ptr::null_mut() };
    let scale = if scale.is_finite() { scale.clamp(0.1, 6.0) } else { 1.0 };
    let out = catch_unwind(AssertUnwindSafe(|| {
        let (sess, cache) = (&mut session.inner.session, &mut session.slice_layers);
        let l = sess.layout();
        let pg = l.pages.get(usize::try_from(page).ok()?)?;
        // The page's size in pixels, rounded as `loki_render_page` does, with no limit on its height.
        let w = ((pg.w * scale).ceil() as u32).clamp(1, wordcraft_render::MAX_SIDE);
        let full = (pg.h * scale).ceil() as u32;
        let h = rows.min(full.saturating_sub(top)).min(wordcraft_render::MAX_SIDE);
        if h == 0 || u64::from(w) * u64::from(h) > MAX_PIXELS {
            return None;
        }
        let view = kurbo::Affine::translate((0.0, -f64::from(top))) * kurbo::Affine::scale(f64::from(scale));
        let opts = render_options(sess);
        let display = format!("{:?}", opts.display);
        if cache.as_ref().is_some_and(|c| !ptr::eq(c.layout.as_ptr(), Arc::as_ptr(&l)) || c.page != page || c.display != display) {
            *cache = None;
        }
        let kept = cache.get_or_insert_with(|| SliceLayers {
            layout: Arc::downgrade(&l),
            page,
            display,
            layers: wordcraft_layout::display::page_layers(&sess.doc, pg, &opts.display),
        });
        let img = wordcraft_render::render_region_layers(&sess.doc, pg, &kept.layers, w, h, view, &opts);
        Some((img.to_straight(), img.width, img.height, u32::try_from(l.pages.len()).unwrap_or(u32::MAX)))
    }));
    let Ok(Some((px, w, h, n))) = out else { return ptr::null_mut() };
    // SAFETY: each out-pointer is null or writable (caller's contract).
    unsafe {
        if let Some(r) = width.as_mut() {
            *r = w;
        }
        if let Some(r) = height.as_mut() {
            *r = h;
        }
        if let Some(r) = pages.as_mut() {
            *r = n;
        }
    }
    Box::into_raw(px.into_boxed_slice()).cast::<u8>()
}

/// Free a buffer from [`loki_render_page`] or [`loki_render_slice`]; `len` is `width * height * 4`. Null is ignored.
///
/// # Safety
/// `p`/`len` are exactly what one of those returned, and not yet freed.
#[unsafe(no_mangle)]
pub unsafe extern "C" fn loki_buffer_free(p: *mut u8, len: usize) {
    if !p.is_null() {
        // SAFETY: a boxed slice of exactly `len` bytes made in `loki_render_page`.
        drop(unsafe { Box::from_raw(ptr::slice_from_raw_parts_mut(p, len)) });
    }
}

#[cfg(test)]
mod tests;
