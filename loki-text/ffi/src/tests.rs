use std::ffi::{CStr, CString};

use super::*;
use serde_json::json;

fn call(s: *mut LokiSession, method: &str, params: Option<&str>) -> Value {
    let m = CString::new(method).unwrap();
    let p = params.map(|p| CString::new(p).unwrap());
    // SAFETY: valid session and NUL-terminated strings.
    let out = unsafe { loki_call(s, m.as_ptr(), p.as_ref().map_or(ptr::null(), |p| p.as_ptr())) };
    assert!(!out.is_null());
    // SAFETY: just returned by `loki_call`.
    let v = serde_json::from_str(unsafe { CStr::from_ptr(out) }.to_str().unwrap()).unwrap();
    unsafe { loki_string_free(out) };
    v
}

#[test]
fn type_inspect_render_roundtrip() {
    let s = loki_session_new();
    let r = call(s, "engine.execute", Some(r#"{"command":"text.insert","params":{"text":"Hello"}}"#));
    assert_eq!(r["ok"], true, "{r}");
    let r = call(s, "document.inspect", None);
    assert!(r["result"].to_string().contains("Hello"));
    let (mut w, mut h, mut n) = (0, 0, 0);
    // SAFETY: valid session and out-pointers.
    let px = unsafe { loki_render_page(s, 0, 1.0, &mut w, &mut h, &mut n) };
    assert!(!px.is_null() && w > 0 && h > 0 && n >= 1);
    unsafe { loki_buffer_free(px, w as usize * h as usize * 4) };
    unsafe { loki_session_free(s) };
}

#[test]
fn hostile_arguments_are_errors_not_crashes() {
    let s = loki_session_new();
    assert_eq!(call(s, "engine.execute", Some("not json"))["ok"], false);
    assert_eq!(call(s, "no.such.method", None)["ok"], false);
    // Dialog reads take whatever they are given: a language that isn't a string is English.
    assert_eq!(call(s, "loki.dateFormats", Some(r#"{"language":5}"#))["result"]["language"], "en-US");
    assert_eq!(call(s, "loki.dateFormats", Some(r#"{"language":"p"}"#))["result"]["language"], "en-US");
    // SAFETY: null arguments are part of the contract.
    unsafe {
        let out = loki_call(ptr::null_mut(), ptr::null(), ptr::null());
        assert!(!out.is_null());
        loki_string_free(out);
        assert!(loki_render_page(s, u32::MAX, f32::NAN, ptr::null_mut(), ptr::null_mut(), ptr::null_mut()).is_null());
        loki_session_free(ptr::null_mut());
        loki_buffer_free(ptr::null_mut(), 0);
        loki_session_free(s);
    }
}

/// A document with a password: the reply to opening it says why in a `code`, so the app asks for the password, or
/// asks again, without reading the engine's words. A failure that is neither has no code.
#[test]
fn opening_a_protected_document_says_why_in_a_code() {
    let dir = std::env::temp_dir().join(format!("loki-ffi-password-{}", std::process::id()));
    std::fs::create_dir_all(&dir).unwrap();
    let path = dir.join("secret.docx");
    let path_text = path.to_str().unwrap();
    let open = |s, params: Value| call(s, "engine.execute", Some(&json!({"command": "file.open", "params": params}).to_string()));

    let writer = loki_session_new();
    call(writer, "engine.execute", Some(r#"{"command":"text.insert","params":{"text":"Hello"}}"#));
    let saved = call(
        writer,
        "engine.execute",
        Some(&json!({"command": "file.saveAs", "params": {"path": path_text, "password": "open sesame"}}).to_string()),
    );
    assert_eq!(saved["ok"], true, "{saved}");
    unsafe { loki_session_free(writer) };

    let s = loki_session_new();
    let none = open(s, json!({"path": path_text}));
    assert_eq!((none["ok"].clone(), none["code"].clone()), (json!(false), json!("passwordRequired")), "{none}");
    let wrong = open(s, json!({"path": path_text, "password": "open sesame!"}));
    assert_eq!((wrong["ok"].clone(), wrong["code"].clone()), (json!(false), json!("wrongPassword")), "{wrong}");
    // The words stay as the engine says them: the code is added to the reply, not instead of it.
    assert!(none["error"].as_str().is_some_and(|e| !e.is_empty()) && wrong["error"].as_str().is_some_and(|e| !e.is_empty()));
    let right = open(s, json!({"path": path_text, "password": "open sesame"}));
    assert_eq!(right["ok"], true, "{right}");
    assert!(right.get("code").is_none(), "{right}");
    // Any other refusal is just its words.
    let missing = open(s, json!({"path": dir.join("no-such-file.docx").to_str().unwrap()}));
    assert_eq!(missing["ok"], false, "{missing}");
    assert!(missing.get("code").is_none(), "{missing}");
    unsafe { loki_session_free(s) };
    let _ = std::fs::remove_dir_all(&dir);
}

/// Which document is open: the app names an untitled one by it, so it stays through edits and changes with a new one.
#[test]
fn command_state_says_which_document_is_open() {
    let s = loki_session_new();
    let document = |s| call(s, "loki.commandState", None)["result"]["document"].as_u64();
    let first = document(s);
    assert!(first.is_some(), "{}", call(s, "loki.commandState", None));
    call(s, "engine.execute", Some(r#"{"command":"text.insert","params":{"text":"Draft"}}"#));
    assert_eq!(document(s), first, "the same document after an edit");
    call(s, "engine.execute", Some(r#"{"command":"file.new"}"#));
    assert_ne!(document(s), first, "a new document");
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

/// The caret's list level (#288), which Change List Level ticks: none outside a list, and one undo step to change.
#[test]
fn command_state_says_the_carets_list_level() {
    let s = loki_session_new();
    let run = |cmd: &str, params: &str| {
        let r = call(s, "engine.execute", Some(&format!(r#"{{"command":"{cmd}","params":{params}}}"#)));
        assert_eq!(r["ok"], true, "{cmd}: {r}");
    };
    let level = || call(s, "loki.commandState", None)["result"]["layout"]["listLevel"].clone();
    run("text.insert", r#"{"text":"An item"}"#);
    assert_eq!(level(), Value::Null, "not in a list");
    run("para.bullets", "{}");
    assert_eq!(level(), 0);
    run("para.listLevel", r#"{"level":3}"#);
    assert_eq!(level(), 3);
    run("edit.undo", "{}");
    assert_eq!(level(), 0, "one undo step");
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

#[test]
fn command_state_says_whether_the_insert_key_switches_overtype() {
    let s = loki_session_new();
    let insert = |s| call(s, "loki.commandState", None)["result"]["insertKeyOvertype"].as_bool();
    assert_eq!(insert(s), Some(false));
    call(s, "engine.execute", Some(r#"{"command":"file.options","params":{"insertKeyOvertype":true}}"#));
    assert_eq!(insert(s), Some(true));
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

#[test]
fn command_state_reports_disabled_commands_and_toggles() {
    let s = loki_session_new();
    let r = call(s, "loki.commandState", None);
    assert_eq!(r["ok"], true, "{r}");
    let st = &r["result"];
    // Nothing is selected, so Cut can't run; it says why.
    assert!(st["disabled"]["edit.cut"].as_str().is_some_and(|w| !w.is_empty()), "{st}");
    assert!(st["disabled"].get("format.bold").is_none());
    let on = |st: &Value, id: &str| st["on"].as_array().is_some_and(|a| a.iter().any(|v| v == id));
    assert!(on(st, "para.alignLeft") && on(st, "view.printLayout") && !on(st, "format.bold"), "{st}");

    call(s, "engine.execute", Some(r#"{"command":"format.bold"}"#));
    call(s, "engine.execute", Some(r#"{"command":"para.alignCenter"}"#));
    call(s, "engine.execute", Some(r#"{"command":"view.webLayout"}"#));
    let st = &call(s, "loki.commandState", None)["result"];
    assert!(on(st, "format.bold") && on(st, "para.alignCenter") && !on(st, "para.alignLeft"), "{st}");
    assert!(on(st, "view.webLayout") && !on(st, "view.printLayout"), "{st}");
    // A toggle's button says it is off as well as on: so every toggle is listed, on or not, and nothing else is.
    let toggles: Vec<&str> = st["toggles"].as_array().unwrap().iter().filter_map(Value::as_str).collect();
    assert!(st["on"].as_array().unwrap().iter().all(|id| toggles.contains(&id.as_str().unwrap())), "{st}");
    assert!(toggles.contains(&"format.italic") && !toggles.contains(&"edit.undo"), "{st}");
    unsafe { loki_session_free(s) };
}

#[test]
fn command_state_reports_the_layout_at_the_caret() {
    let s = loki_session_new();
    let layout = |s| call(s, "loki.commandState", None)["result"]["layout"].clone();
    let l = layout(s);
    // A new document: portrait, one column, no indent or spacing set.
    assert_eq!(l["landscape"], false, "{l}");
    assert_eq!(l["columns"], "one", "{l}");
    assert!(l["indentLeft"].is_number() && l["spaceAfter"].is_number(), "{l}");

    call(s, "engine.execute", Some(r#"{"command":"layout.orientation","params":{"value":"landscape"}}"#));
    call(s, "engine.execute", Some(r#"{"command":"layout.columns","params":{"count":2}}"#));
    call(s, "engine.execute", Some(r#"{"command":"layout.margins","params":{"preset":"narrow"}}"#));
    call(s, "engine.execute", Some(r#"{"command":"para.indents","params":{"left":36}}"#));
    call(s, "engine.execute", Some(r#"{"command":"para.spacing","params":{"after":12}}"#));
    let l = layout(s);
    assert_eq!(l["landscape"], true, "{l}");
    assert_eq!(l["columns"], "two", "{l}");
    assert_eq!(l["margins"], "narrow", "{l}");
    assert_eq!(l["indentLeft"], 36.0, "{l}");
    assert_eq!(l["spaceAfter"], 12.0, "{l}");
    unsafe { loki_session_free(s) };
}

#[test]
fn insert_ribbon_menus_send_params_the_engine_accepts() {
    let s = loki_session_new();
    let run = |cmd: &str, params: &str| {
        let req = format!(r#"{{"command":"{cmd}","params":{params}}}"#);
        call(s, "engine.execute", Some(&req))
    };
    for (cmd, params) in [
        ("insert.table", r#"{"rows":3,"cols":3}"#),
        ("insert.header", r#"{"preset":"blankThree"}"#),
        ("insert.footer", r#"{"preset":"title"}"#),
        ("insert.pageNumber", r#"{"position":"bottom","align":"center"}"#),
        ("insert.symbol", r#"{"char":"©"}"#),
        ("insert.shape", r#"{"kind":"heart"}"#),
    ] {
        let r = run(cmd, params);
        assert!(r.get("error").is_none(), "{cmd}: {r}");
    }
    unsafe { loki_session_free(s) };
}

#[test]
fn command_state_names_the_contextual_tabs_of_the_selection() {
    let s = loki_session_new();
    let tabs = |s| call(s, "loki.commandState", None)["result"]["contextual"].clone();
    assert_eq!(tabs(s), serde_json::json!([]));
    call(s, "engine.execute", Some(r#"{"command":"insert.table","params":{"rows":2,"cols":2}}"#));
    let t = tabs(s);
    assert!(t.as_array().is_some_and(|a| a.iter().any(|x| x == "Table Layout")), "{t}");
    unsafe { loki_session_free(s) };
}

#[test]
fn command_state_reports_the_caret_table() {
    let s = loki_session_new();
    let state = |s| call(s, "loki.commandState", None)["result"].clone();
    let run = |s, req: &str| {
        let r = call(s, "engine.execute", Some(req));
        assert!(r.get("error").is_none(), "{req}: {r}");
    };
    assert!(state(s)["table"].is_null());
    run(s, r#"{"command":"insert.table","params":{"rows":2,"cols":2}}"#);
    let t = state(s)["table"].clone();
    assert_eq!(t["cellAlign"], "topLeft", "{t}");
    assert!(t["styles"].as_array().is_some_and(|a| !a.is_empty()), "{t}");
    assert!(t["columnWidth"].as_f64().is_some_and(|w| w > 0.0), "{t}");
    assert_eq!(t["columns"], 2, "{t}");
    assert_eq!(t["align"], "left", "{t}");
    assert_eq!(t["allowBreak"], true, "{t}");
    assert!(t["cellMargins"].as_array().is_some_and(|m| m.len() == 4), "{t}");
    let banded = t["look"]["bandedRows"].as_bool().unwrap_or(false);

    run(s, r#"{"command":"table.cellAlign","params":{"value":"bottomRight"}}"#);
    run(s, &format!(r#"{{"command":"table.look","params":{{"bandedRows":{}}}}}"#, !banded));
    run(s, r#"{"command":"table.rowHeight","params":{"height":30,"rule":"exact"}}"#);
    run(s, r#"{"command":"table.repeatHeader","params":{}}"#);
    run(s, r#"{"command":"table.altText","params":{"title":"Prices","text":"Prices by year"}}"#);
    let st = state(s);
    let t = &st["table"];
    assert_eq!(t["cellAlign"], "bottomRight", "{t}");
    assert_eq!(t["look"]["bandedRows"], !banded, "{t}");
    assert_eq!(t["rowHeight"], 30.0, "{t}");
    assert_eq!(t["exact"], true, "{t}");
    let on = st["on"].as_array().cloned().unwrap_or_default();
    assert!(on.iter().any(|x| x == "table.repeatHeader"), "{st}");
    assert_eq!(t["altTitle"], "Prices", "{t}");
    assert_eq!(t["altText"], "Prices by year", "{t}");
    unsafe { loki_session_free(s) };
}

#[test]
fn table_menus_send_params_the_engine_accepts() {
    let s = loki_session_new();
    call(s, "engine.execute", Some(r#"{"command":"insert.table","params":{"rows":2,"cols":2}}"#));
    let style = call(s, "loki.commandState", None)["result"]["table"]["styles"][0]["id"].clone();
    let mut reqs = vec![
        format!(r#"{{"command":"table.style","params":{{"style":{style}}}}}"#),
        r#"{"command":"table.shading","params":{"color":"FFC000"}}"#.to_string(),
        r#"{"command":"table.shading","params":{"color":null}}"#.to_string(),
        r#"{"command":"table.columnWidth","params":{"width":90}}"#.to_string(),
        r#"{"command":"table.rowHeight","params":{"height":20,"rule":"atLeast"}}"#.to_string(),
    ];
    for kind in ["all", "outside", "inside", "top", "bottom", "left", "right", "none"] {
        reqs.push(format!(r#"{{"command":"table.borders","params":{{"kind":"{kind}"}}}}"#));
    }
    for mode in ["contents", "window", "fixed"] {
        reqs.push(format!(r#"{{"command":"table.autofit","params":{{"mode":"{mode}"}}}}"#));
    }
    // Convert to Text removes the table, so it goes last.
    reqs.push(r#"{"command":"table.toText","params":{"separator":"tab"}}"#.to_string());
    for req in reqs {
        let r = call(s, "engine.execute", Some(&req));
        assert!(r.get("error").is_none(), "{req}: {r}");
    }
    unsafe { loki_session_free(s) };
}

#[test]
fn table_dialogs_send_params_the_engine_accepts() {
    let s = loki_session_new();
    call(s, "engine.execute", Some(r#"{"command":"insert.table","params":{"rows":3,"cols":2}}"#));
    for req in [
        r#"{"command":"table.split","params":{"columns":3,"rows":1,"mergeFirst":true}}"#,
        r#"{"command":"table.sort","params":{"column":0,"descending":true,"header":false}}"#,
        r#"{"command":"table.formula","params":{"formula":"=SUM(LEFT)"}}"#,
        r#"{"command":"table.altText","params":{"title":"","text":""}}"#,
        r#"{"command":"table.cellMargins","params":{"top":0,"left":7.2,"bottom":0,"right":7.2}}"#,
        r#"{"command":"table.properties","params":{"align":"center","width":300,"indent":0,"rowHeight":20,"rowHeightRule":"atLeast","allowBreak":false,"headerRow":true,"columnWidth":100,"cellWidth":100,"valign":"center"}}"#,
        r#"{"command":"table.properties","params":{"width":null,"rowHeight":null,"cellWidth":null}}"#,
    ] {
        let r = call(s, "engine.execute", Some(req));
        assert!(r.get("error").is_none(), "{req}: {r}");
    }
    unsafe { loki_session_free(s) };
}

#[test]
fn draw_table_from_page_points_makes_a_table() {
    let s = loki_session_new();
    let tabs = |s| call(s, "loki.commandState", None)["result"]["contextual"].clone();
    // The pen's stroke as the page reports it: a rectangle in page points on the first page.
    let r = call(s, "engine.execute", Some(r#"{"command":"table.draw","params":{"page":0,"x0":100,"y0":100,"x1":400,"y1":220}}"#));
    assert!(r.get("error").is_none(), "{r}");
    let t = tabs(s);
    assert!(t.as_array().is_some_and(|a| a.iter().any(|x| x == "Table Layout")), "{t}");
    unsafe { loki_session_free(s) };
}

/// A 4×4 red PNG, for picture commands.
const PNG: &str = "iVBORw0KGgoAAAANSUhEUgAAAAQAAAAECAYAAACp8Z5+AAAAEklEQVR4nGM4YaPxHxkzkC4AAJdYIrFAMbGxAAAAAElFTkSuQmCC";

#[test]
fn command_state_reports_the_selected_picture() {
    let s = loki_session_new();
    let state = |s| call(s, "loki.commandState", None)["result"].clone();
    assert!(state(s)["picture"].is_null());
    let req = format!(r#"{{"command":"insert.picture","params":{{"data":"{PNG}","width":144}}}}"#);
    let r = call(s, "engine.execute", Some(&req));
    assert!(r.get("error").is_none(), "{r}");
    let st = state(s);
    assert!(st["contextual"].as_array().is_some_and(|a| a.iter().any(|x| x == "Picture Format")), "{st}");
    let p = &st["picture"];
    assert_eq!(p["width"], 144.0, "{p}");
    assert_eq!(p["height"], 144.0, "{p}");
    assert_eq!(p["crop"], serde_json::json!([0.0, 0.0, 0.0, 0.0]), "{p}");
    let r = call(s, "engine.execute", Some(r#"{"command":"picture.altText","params":{"text":"A red square","title":"Red","decorative":false}}"#));
    assert!(r.get("error").is_none(), "{r}");
    assert_eq!(st["arrange"]["wrap"], "inline", "{st}");
    let r = call(s, "engine.execute", Some(r#"{"command":"arrange.wrap","params":{"wrap":"square"}}"#));
    assert!(r.get("error").is_none(), "{r}");
    assert_eq!(state(s)["arrange"]["wrap"], "square");
    let p = state(s)["picture"].clone();
    assert_eq!(p["alt"], "A red square", "{p}");
    assert_eq!(p["title"], "Red", "{p}");
    unsafe { loki_session_free(s) };
}

#[test]
fn picture_format_menus_send_params_the_engine_accepts() {
    let s = loki_session_new();
    let req = format!(r#"{{"command":"insert.picture","params":{{"data":"{PNG}","width":144}}}}"#);
    call(s, "engine.execute", Some(&req));
    for req in [
        r#"{"command":"picture.corrections","params":{"brightness":20,"contrast":-20}}"#,
        r#"{"command":"picture.corrections","params":{"sharpen":40}}"#,
        r#"{"command":"picture.color","params":{"mode":"saturation","saturation":200}}"#,
        r#"{"command":"picture.color","params":{"mode":"grayscale"}}"#,
        r#"{"command":"picture.color","params":{"mode":"sepia"}}"#,
        r#"{"command":"picture.color","params":{"mode":"washout"}}"#,
        r#"{"command":"picture.color","params":{"mode":"blackAndWhite"}}"#,
        r#"{"command":"picture.effects","params":{"effect":"blur"}}"#,
        r#"{"command":"picture.effects","params":{"effect":"none"}}"#,
        r#"{"command":"picture.transparency","params":{"percent":50}}"#,
        r#"{"command":"picture.style","params":{"style":"rounded"}}"#,
        r#"{"command":"picture.border","params":{"width":4,"color":"2060D0"}}"#,
        r#"{"command":"picture.size","params":{"width":108,"lockAspect":true}}"#,
        r#"{"command":"picture.size","params":{"original":true}}"#,
        r#"{"command":"picture.crop","params":{"left":0.1,"top":0,"right":0.1,"bottom":0}}"#,
        r#"{"command":"picture.removeBackground","params":{}}"#,
        r#"{"command":"picture.compress","params":{}}"#,
        r#"{"command":"picture.reset","params":{}}"#,
        r#"{"command":"picture.iconColor","params":{"color":"2060D0"}}"#,
        r#"{"command":"arrange.wrap","params":{"wrap":"tight"}}"#,
        r#"{"command":"arrange.position","params":{"preset":"middleCenter"}}"#,
        r#"{"command":"arrange.moveWithText","params":{"value":false}}"#,
        r#"{"command":"arrange.rotate","params":{"direction":"right"}}"#,
        r#"{"command":"arrange.rotate","params":{"direction":"flipHorizontal"}}"#,
        r#"{"command":"arrange.align","params":{"value":"center"}}"#,
        r#"{"command":"arrange.bringForward","params":{}}"#,
        r#"{"command":"arrange.wrap","params":{"wrap":"inline"}}"#,
    ] {
        let r = call(s, "engine.execute", Some(req));
        assert!(r.get("error").is_none(), "{req}: {r}");
    }
    unsafe { loki_session_free(s) };
}

#[test]
fn engine_shortcuts_reach_the_commands_people_expect() {
    // Loki Text takes each chord from the first command (in engine.commands order) that lists it.
    let s = loki_session_new();
    let cmds = call(s, "engine.commands", None)["result"].clone();
    let first = |chord: &str| {
        cmds.as_array().into_iter().flatten().find_map(|c| {
            let id = c["id"].as_str()?;
            let listed = c["shortcut"].as_str()?.split(" / ").any(|x| x.trim() == chord);
            (listed && !id.starts_with("ui.")).then(|| id.to_string())
        })
    };
    for (chord, id) in [
        ("Mod+O", "file.open"),
        ("Mod+N", "file.new"),
        ("Mod+S", "file.save"),
        ("Mod+P", "file.print"),
        ("Mod+Z", "edit.undo"),
        ("Mod+Y", "edit.redo"),
        ("Mod+B", "format.bold"),
    ] {
        assert_eq!(first(chord).as_deref(), Some(id), "{chord}");
    }
    unsafe { loki_session_free(s) };
}

#[test]
fn command_state_names_the_style_at_the_caret() {
    let s = loki_session_new();
    let style = |s| call(s, "loki.commandState", None)["result"]["styleAt"].clone();
    call(s, "engine.execute", Some(r#"{"command":"text.insert","params":{"text":"Title"}}"#));
    assert_eq!(style(s)["paragraph"], "Normal");
    assert!(style(s)["character"].is_null());
    let r = call(s, "engine.execute", Some(r#"{"command":"styles.apply","params":{"style":"Heading1"}}"#));
    assert!(r.get("error").is_none(), "{r}");
    assert_eq!(style(s)["paragraph"], "Heading1");
    unsafe { loki_session_free(s) };
}

#[test]
fn review_and_references_menus_send_params_the_engine_accepts() {
    let s = loki_session_new();
    call(s, "engine.execute", Some(r#"{"command":"text.insert","params":{"text":"Hello"}}"#));
    for (cmd, params) in
        [("readAloud.speed", r#"{"value":1.25}"#), ("references.toc", r#"{"levels":3}"#), ("review.newComment", r#"{"text":"Check this"}"#)]
    {
        let req = format!(r#"{{"command":"{cmd}","params":{params}}}"#);
        let r = call(s, "engine.execute", Some(&req));
        assert!(r.get("error").is_none(), "{cmd}: {r}");
    }
    unsafe { loki_session_free(s) };
}

#[test]
fn grabbing_an_end_keeps_the_selection_and_moves_the_other_side() {
    let s = loki_session_new();
    let run = |cmd: &str, params: &str| call(s, "engine.execute", Some(&format!(r#"{{"command":"{cmd}","params":{params}}}"#)));
    run("text.insert", r#"{"text":"alpha beta gamma"}"#);
    let r = run("select.word", "{}");
    assert!(r.get("error").is_none(), "{r}");
    let before = call(s, "loki.selection", None)["result"]["rects"].clone();
    assert!(before.as_array().is_some_and(|a| !a.is_empty()), "select.word selected nothing: {before}");
    for end in ["start", "end"] {
        let r = run("select.grabEnd", &format!(r#"{{"end":"{end}"}}"#));
        assert!(r.get("error").is_none(), "{end}: {r}");
        let after = call(s, "loki.selection", None)["result"]["rects"].clone();
        assert_eq!(before, after, "grabbing the {end} must not change what is selected");
    }
    let bad = run("select.grabEnd", r#"{"end":"middle"}"#);
    assert!(bad.get("error").is_some(), "{bad}");
    unsafe { loki_session_free(s) };
}

/// What is highlighted is what is selected (#49): one column of a table, or a block of text, not the text that runs
/// from its first corner to its last.
#[test]
fn a_column_or_a_block_highlights_only_itself() {
    let s = loki_session_new();
    let run = |cmd: &str, params: &str| {
        let r = call(s, "engine.execute", Some(&format!(r#"{{"command":"{cmd}","params":{params}}}"#)));
        assert!(r.get("error").is_none(), "{cmd}: {r}");
        r
    };
    let rects = || call(s, "loki.selection", None)["result"]["rects"].as_array().cloned().unwrap_or_default();
    let num = |r: &Value, k: &str| r[k].as_f64().unwrap();

    for _ in 0..3 {
        run("text.insert", r#"{"text":"alpha beta gamma delta"}"#);
        run("text.newParagraph", "{}");
    }
    // A narrow block over the first two lines.
    let caret = |cmd: &str| {
        run(cmd, "{}");
        call(s, "loki.selection", None)["result"]["caret"].clone()
    };
    let top = caret("caret.docStart");
    let (x, y, line) = (num(&top, "x"), num(&top, "top"), num(&top, "height"));
    let (left, right) = (x + 20.0, x + 60.0);
    run(
        "select.column",
        &json!({"from": {"page": 0, "x": left, "y": y + line / 2.0}, "to": {"page": 0, "x": right, "y": y + line * 1.5}}).to_string(),
    );
    let block = rects();
    assert!(block.len() >= 2, "a piece of each line: {block:?}");
    let slack = line; // the corners fall between characters
    assert!(block.iter().all(|r| num(r, "x") > left - slack && num(r, "x") + num(r, "w") < right + slack), "{block:?}");

    run("caret.docEnd", "{}");
    run("insert.table", r#"{"rows":3,"cols":3}"#);
    run("table.selectColumn", "{}");
    let column = rects();
    assert_eq!(column.len(), 3, "a cell of each row: {column:?}");
    assert!(column.iter().all(|r| num(r, "x") == num(&column[0], "x") && num(r, "w") > 0.0), "{column:?}");

    // One empty cell holds no text, and is still shown.
    run("table.selectCell", "{}");
    assert_eq!(rects().len(), 1, "the cell");

    // Across the table: the boxes start with the first text and end with the last, where the handles go.
    run("caret.docEnd", "{}");
    run("text.insert", r#"{"text":"after the table"}"#);
    run("select.all", r#"{"whole":true}"#);
    let all = rects();
    let tops: Vec<f64> = all.iter().map(|r| num(r, "y")).collect();
    assert!(tops.iter().all(|y| *y >= tops[0] && *y <= tops[tops.len() - 1]), "{all:?}");
    unsafe { loki_session_free(s) };
}

#[test]
fn shape_format_menus_send_params_the_engine_accepts() {
    let s = loki_session_new();
    let run = |cmd: &str, params: &str| call(s, "engine.execute", Some(&format!(r#"{{"command":"{cmd}","params":{params}}}"#)));
    let r = run("insert.shape", r#"{"kind":"rectangle"}"#);
    assert!(r.get("error").is_none(), "{r}");
    for (cmd, params) in [
        ("shape.change", r#"{"kind":"roundedRectangle"}"#),
        ("shape.change", r#"{"kind":"heart"}"#),
        ("shape.fill", r#"{"color":"FF0000"}"#),
        ("shape.fill", r#"{"color":null}"#),
        ("shape.outline", r#"{"color":"000000","width":2.25}"#),
        ("shape.outline", r#"{"color":null,"width":1.0}"#),
        ("shape.effects", r#"{"shadow":"offsetBottomRight"}"#),
        ("shape.effects", r#"{"shadow":null}"#),
        ("shape.effects", r#"{"glow":10}"#),
        ("shape.effects", r#"{"softEdge":2.5}"#),
        ("object.altText", r#"{"text":"A box","title":"Box"}"#),
    ] {
        let r = run(cmd, params);
        assert!(r.get("error").is_none(), "{cmd} {params}: {r}");
    }
    unsafe { loki_session_free(s) };
}

#[test]
fn equation_gallery_templates_insert_into_an_equation() {
    let s = loki_session_new();
    let run = |cmd: &str, params: &str| call(s, "engine.execute", Some(&format!(r#"{{"command":"{cmd}","params":{params}}}"#)));
    let g = run("equation.gallery", "{}");
    let t = g["result"]["structures"][0]["sections"][0]["templates"][0]["id"].as_str().unwrap_or_default().to_string();
    assert!(!t.is_empty(), "no template in the gallery: {g}");
    let ch = g["result"]["symbols"][0]["chars"].as_str().unwrap_or_default().chars().next();
    assert!(ch.is_some(), "no symbol in the gallery: {g}");
    let r = run("insert.equation", r#"{"linear":"x"}"#);
    assert!(r.get("error").is_none(), "{r}");
    let r = run("equation.insertStructure", &format!(r#"{{"id":"{t}"}}"#));
    assert!(r.get("error").is_none(), "{t}: {r}");
    let r = run("equation.insertSymbol", &format!(r#"{{"char":"{}"}}"#, ch.unwrap_or('+')));
    assert!(r.get("error").is_none(), "{r}");
    for (cmd, params) in [
        ("equation.convert", r#"{"to":"linear"}"#),
        ("equation.convert", r#"{"to":"professional"}"#),
        ("equation.inputFormat", r#"{"format":"latex"}"#),
    ] {
        let r = run(cmd, params);
        assert!(r.get("error").is_none(), "{cmd}: {r}");
    }
    unsafe { loki_session_free(s) };
}

#[test]
fn chart_smartart_and_outline_menus_send_params_the_engine_accepts() {
    let s = loki_session_new();
    let run = |cmd: &str, params: &str| call(s, "engine.execute", Some(&format!(r#"{{"command":"{cmd}","params":{params}}}"#)));
    let ok = |cmd: &str, params: &str| {
        let r = run(cmd, params);
        assert!(r.get("error").is_none(), "{cmd} {params}: {r}");
    };
    // Outline levels: a number, or "body".
    run("text.insert", r#"{"text":"Heading"}"#);
    for level in ["1", "3", "\"body\""] {
        ok("outline.level", &format!(r#"{{"level":{level}}}"#));
    }
    // Show Level works in Outline view only.
    let off = run("outline.showLevel", r#"{"level":2}"#);
    assert!(off.get("error").is_some(), "showLevel outside Outline view must be refused: {off}");
    ok("view.outline", "{}");
    for level in ["2", "\"all\""] {
        ok("outline.showLevel", &format!(r#"{{"level":{level}}}"#));
    }
    ok("view.printLayout", "{}");
    // A chart: type, title (set and cleared), legend.
    ok("insert.chart", r#"{"type":"column"}"#);
    for (cmd, params) in [
        ("chart.type", r#"{"type":"pie"}"#),
        ("chart.title", r#"{"text":"Sales"}"#),
        ("chart.title", r#"{"text":null}"#),
        ("chart.legend", r#"{"pos":"bottom"}"#),
        ("chart.legend", r#"{"pos":"none"}"#),
    ] {
        ok(cmd, params);
    }
    // A SmartArt graphic: layout and colours.
    ok("insert.smartArt", r#"{"layout":"process"}"#);
    ok("smartArt.layout", r#"{"layout":"venn"}"#);
    ok("smartArt.colors", r#"{"variant":"colorful"}"#);
    unsafe { loki_session_free(s) };
}

#[test]
fn the_context_menu_engine_calls_take_the_params_the_menu_sends() {
    let s = loki_session_new();
    let run = |cmd: &str, params: &str| call(s, "engine.execute", Some(&format!(r#"{{"command":"{cmd}","params":{params}}}"#)));
    run("text.insert", r#"{"text":"The quick brown fox"}"#);
    // What the menu asks the engine at the caret: both replies are parsed by the app, so null is a valid answer.
    for cmd in ["review.suggestions", "review.thesaurus"] {
        let r = run(cmd, "{}");
        assert!(r.get("error").is_none(), "{cmd}: {r}");
    }
    // The synonym step: select the word, then type over it as raw text.
    for (cmd, params) in [
        ("select.word", "{}"),
        ("text.insert", r#"{"text":"fast","raw":true}"#),
        // The insert collapsed the selection; Copy needs something selected.
        ("select.word", "{}"),
        ("edit.copy", "{}"),
        ("edit.pasteText", "{}"),
        ("edit.pasteMerge", "{}"),
    ] {
        let r = run(cmd, params);
        assert!(r.get("error").is_none(), "{cmd} {params}: {r}");
    }
    unsafe { loki_session_free(s) };
}

#[test]
fn a_selected_object_reports_its_frame_and_can_be_picked_by_point() {
    let s = loki_session_new();
    let run = |cmd: &str, params: &str| call(s, "engine.execute", Some(&format!(r#"{{"command":"{cmd}","params":{params}}}"#)));
    let object = |s| call(s, "loki.selection", None)["result"]["object"].clone();
    // Typed text alone: nothing is an object.
    run("text.insert", r#"{"text":"Some text"}"#);
    assert!(object(s).is_null(), "{}", object(s));
    // A shape just inserted is selected: its frame is reported, in points.
    let r = run("insert.shape", r#"{"kind":"rectangle","width":120,"height":60}"#);
    assert!(r.get("error").is_none(), "{r}");
    let o = object(s);
    assert_eq!(o["kind"], "shape", "{o}");
    let (x, y, w, h) =
        (o["x"].as_f64().unwrap_or(-1.0), o["y"].as_f64().unwrap_or(-1.0), o["w"].as_f64().unwrap_or(0.0), o["h"].as_f64().unwrap_or(0.0));
    assert!((w - 120.0).abs() < 0.5 && (h - 60.0).abs() < 0.5, "{o}");
    // Moving the caret away drops the frame; picking the object by a point inside it brings it back.
    run("select.collapse", r#"{"end":true}"#);
    assert!(object(s).is_null());
    let page = o["page"].as_u64().unwrap_or(0);
    let hit = run("select.objectAt", &format!(r#"{{"page":{page},"x":{},"y":{}}}"#, x + w / 2.0, y + h / 2.0));
    assert_eq!(hit["result"]["selected"], true, "{hit}");
    assert_eq!(object(s)["kind"], "shape");
    // A point far from any object picks nothing, and hostile numbers are errors, not crashes.
    run("select.collapse", r#"{"end":true}"#);
    let miss = run("select.objectAt", &format!(r#"{{"page":{page},"x":{},"y":{}}}"#, x + w + 300.0, y + h + 300.0));
    assert_eq!(miss["result"]["selected"], false, "{miss}");
    assert!(run("select.objectAt", r#"{"page":0,"x":"a","y":1}"#).get("error").is_some());
    assert!(run("select.objectAt", r#"{"page":99999999999,"x":1,"y":1}"#).get("error").is_none());
    unsafe { loki_session_free(s) };
}

/// What a resize of the selected object may send (#277): the engine refuses a place for an object in a table cell, and
/// `arrange.bounds` for a chart, so the frame says which it is.
#[test]
fn a_selected_object_says_what_a_resize_may_send() {
    let s = loki_session_new();
    let run = |cmd: &str, params: &str| call(s, "engine.execute", Some(&format!(r#"{{"command":"{cmd}","params":{params}}}"#)));
    let object = || call(s, "loki.selection", None)["result"]["object"].clone();
    let shape = r#"{"kind":"rectangle","width":60,"height":30}"#;
    run("insert.shape", shape);
    run("arrange.wrap", r#"{"wrap":"square"}"#);
    let o = object();
    assert!(o["floating"] == true && o["movable"] == true && o["sizeOnly"] == false, "in the text: {o}");
    run("select.collapse", r#"{"end":true}"#);

    run("insert.chart", r#"{"type":"column","width":200,"height":120}"#);
    let o = object();
    assert_eq!(o["sizeOnly"], true, "a chart: {o}");
    assert_eq!(run("arrange.bounds", r#"{"width":240}"#)["ok"], false, "Move or Resize refuses a chart");
    let sized = run("picture.size", r#"{"width":240,"lockAspect":false}"#);
    assert_eq!(sized["ok"], true, "{sized}");
    assert!(object()["w"].as_f64().unwrap() > o["w"].as_f64().unwrap(), "{}", object());

    run("select.all", "{}");
    run("edit.delete", "{}");
    run("insert.table", r#"{"rows":2,"cols":2}"#);
    run("insert.shape", shape);
    run("arrange.wrap", r#"{"wrap":"square"}"#);
    let o = object();
    assert!(o["floating"] == true && o["movable"] == false && o["sizeOnly"] == false, "in a table cell: {o}");
    assert_eq!(run("arrange.bounds", r#"{"page":0,"x":100,"y":100,"width":80}"#)["ok"], false, "a place is refused there");
    let sized = run("arrange.bounds", r#"{"width":80}"#);
    assert_eq!(sized["ok"], true, "{sized}");
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

#[test]
fn a_header_or_footer_is_entered_by_point_and_left_again() {
    let s = loki_session_new();
    let run = |cmd: &str, params: &str| call(s, "engine.execute", Some(&format!(r#"{{"command":"{cmd}","params":{params}}}"#)));
    let hf = |s| call(s, "loki.selection", None)["result"]["hf"].clone();
    let tabs = |s| call(s, "loki.commandState", None)["result"]["contextual"].clone();
    let has_tab = |s| tabs(s).as_array().is_some_and(|a| a.iter().any(|t| t == "Header & Footer"));
    run("text.insert", r#"{"text":"Body text"}"#);
    run("view.printLayout", "{}");
    assert!(hf(s).is_null() && !has_tab(s));
    // Above the body: the header, created if the page had none; the ribbon gets its tab.
    let r = run("hf.enterAt", r#"{"page":0,"x":100,"y":20}"#);
    assert_eq!(r["result"]["entered"], "header", "{r}");
    assert_eq!(hf(s), "header");
    assert!(has_tab(s), "{}", tabs(s));
    // Closing puts the caret back in the body and drops the tab.
    let r = run("insert.closeHeader", "{}");
    assert!(r.get("error").is_none(), "{r}");
    assert!(hf(s).is_null() && !has_tab(s));
    // Below the body: the footer.
    let r = run("hf.enterAt", r#"{"page":0,"x":100,"y":780}"#);
    assert_eq!(r["result"]["entered"], "footer", "{r}");
    assert_eq!(hf(s), "footer");
    run("insert.closeHeader", "{}");
    // In the body, or in a view with no margins, nothing is entered.
    assert!(run("hf.enterAt", r#"{"page":0,"x":100,"y":300}"#)["result"]["entered"].is_null());
    run("view.webLayout", "{}");
    assert!(run("hf.enterAt", r#"{"page":0,"x":100,"y":20}"#)["result"]["entered"].is_null());
    assert!(hf(s).is_null());
    // Hostile input is an error or a no-op, never a crash.
    assert!(run("hf.enterAt", r#"{"page":0,"x":"a","y":1}"#).get("error").is_some());
    assert!(run("hf.enterAt", r#"{"page":99999999999,"x":1,"y":1}"#).get("error").is_none());
    unsafe { loki_session_free(s) };
}

/// The engine's command list as the Kotlin tests read it (`app/src/jvmTest/resources`). They check
/// that every command is reachable from the Compose UI against this copy, so it must follow the engine.
/// Shortcuts are left out: the engine picks them for the platform it is built for (`non_mac`), so a
/// Mac and Linux would each write a different file, and the Kotlin tests don't read them.
#[test]
fn kotlin_command_fixture_follows_the_engine() {
    let s = loki_session_new();
    let cmds = call(s, "engine.commands", None)["result"].clone();
    unsafe { loki_session_free(s) };
    let lines: Vec<String> = cmds
        .as_array()
        .into_iter()
        .flatten()
        .map(|c| {
            let mut c = c.clone();
            if let Some(o) = c.as_object_mut() {
                o.remove("shortcut");
            }
            serde_json::to_string(&c).unwrap()
        })
        .collect();
    let now = format!("[\n{}\n]\n", lines.join(",\n"));
    let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../app/src/jvmTest/resources/engine-commands.json");
    if std::env::var_os("LOKI_UPDATE_FIXTURES").is_some() {
        std::fs::create_dir_all(path.parent().unwrap()).unwrap();
        std::fs::write(&path, &now).unwrap();
    }
    let saved = std::fs::read_to_string(&path).unwrap_or_default();
    assert!(
        saved == now,
        "engine.commands changed: run `LOKI_UPDATE_FIXTURES=1 cargo test -p loki-ffi kotlin_command_fixture`, then `gradle :app:jvmTest`"
    );
}

#[test]
fn ui_requests_are_handed_over_once() {
    let s = loki_session_new();
    call(s, "loki.uiRequests", None);
    let r = call(s, "engine.execute", Some(r#"{"command":"view.interfaceTheme","params":{"value":"dark"}}"#));
    assert!(r.get("error").is_none(), "{r}");
    call(s, "engine.execute", Some(r#"{"command":"file.exportPdf","params":{}}"#));
    let got = call(s, "loki.uiRequests", None)["result"].clone();
    assert_eq!(got, serde_json::json!([{"interfaceTheme": "dark"}, {"open": "exportPdf"}]));
    assert_eq!(call(s, "loki.uiRequests", None)["result"], serde_json::json!([]));
    unsafe { loki_session_free(s) };
}

/// Page 0 rendered at 1 px per point, as raw RGBA.
fn page_pixels(s: *mut LokiSession) -> Vec<u8> {
    let (mut w, mut h, mut n) = (0u32, 0u32, 0u32);
    let buf = unsafe { loki_render_page(s, 0, 1.0, &mut w, &mut h, &mut n) };
    assert!(!buf.is_null());
    let len = (w * h * 4) as usize;
    let out = unsafe { std::slice::from_raw_parts(buf, len) }.to_vec();
    unsafe { loki_buffer_free(buf, len) };
    out
}

#[test]
fn show_hide_draws_formatting_marks_on_the_page() {
    // The page used to render with default options, so Show/Hide ¶ changed nothing on screen.
    let s = loki_session_new();
    call(s, "engine.execute", Some(r#"{"command":"text.insert","params":{"text":"Two words"}}"#));
    let plain = page_pixels(s);
    let r = call(s, "engine.execute", Some(r#"{"command":"view.marks","params":{}}"#));
    assert!(r.get("error").is_none(), "{r}");
    assert_ne!(page_pixels(s), plain, "a ¶ and a space dot should be drawn");
    call(s, "engine.execute", Some(r#"{"command":"view.marks","params":{}}"#));
    assert_eq!(page_pixels(s), plain);
    unsafe { loki_session_free(s) };
}

#[test]
fn dark_mode_darkens_the_page() {
    let s = loki_session_new();
    let light = page_pixels(s);
    call(s, "engine.execute", Some(r#"{"command":"view.darkMode","params":{}}"#));
    let dark = page_pixels(s);
    // The top-left pixel is paper: white before, dark after.
    assert_eq!(&light[..3], &[255, 255, 255]);
    assert!(dark[0] < 128, "{:?}", &dark[..4]);
    unsafe { loki_session_free(s) };
}

#[test]
fn layout_state_has_the_indents_the_ruler_drags() {
    let s = loki_session_new();
    call(s, "engine.execute", Some(r#"{"command":"para.indents","params":{"left":36,"firstLine":-18}}"#));
    let lay = call(s, "loki.commandState", None)["result"]["layout"].clone();
    assert_eq!(lay["indentLeft"], 36.0, "{lay}");
    assert_eq!(lay["firstLine"], -18.0, "{lay}");
    unsafe { loki_session_free(s) };
}

#[test]
fn paste_special_lists_formats_then_pastes_the_chosen_one() {
    // Loki Text asks for the formats with no `as`, shows them, then pastes with the one chosen.
    let s = loki_session_new();
    for req in [
        r#"{"command":"text.insert","params":{"text":"Bold words"}}"#,
        r#"{"command":"select.all","params":{}}"#,
        r#"{"command":"format.bold","params":{}}"#,
        r#"{"command":"edit.copy","params":{}}"#,
        r#"{"command":"caret.docEnd","params":{}}"#,
    ] {
        call(s, "engine.execute", Some(req));
    }
    let listed = call(s, "engine.execute", Some(r#"{"command":"edit.pasteSpecial","params":{}}"#))["result"].clone();
    let ids: Vec<&str> = listed["formats"].as_array().into_iter().flatten().filter_map(|f| f["id"].as_str()).collect();
    assert!(ids.contains(&"formatted") && ids.contains(&"text"), "{listed}");
    let r = call(s, "engine.execute", Some(r#"{"command":"edit.pasteSpecial","params":{"as":"text"}}"#));
    assert!(r.get("error").is_none(), "{r}");
    let text = call(s, "engine.execute", Some(r#"{"command":"select.all","params":{}}"#));
    assert!(text.get("error").is_none());
    let words = call(s, "engine.execute", Some(r#"{"command":"review.wordCount","params":{}}"#))["result"]["words"].clone();
    // "Bold wordsBold words": pasted straight after the copied text.
    assert_eq!(words, 3, "the copy was pasted once more");
    unsafe { loki_session_free(s) };
}

#[test]
fn pointer_hit_tests_report_positions_and_table_spots() {
    let s = loki_session_new();
    let run = |cmd: &str, params: &str| call(s, "engine.execute", Some(&format!(r#"{{"command":"{cmd}","params":{params}}}"#)));
    run("text.insert", r#"{"text":"Some text"}"#);
    // A point on the first line of text: a position and its line; no table, no text box.
    let r = call(s, "loki.hit", Some(r#"{"page":0,"x":80,"y":90}"#));
    assert_eq!(r["ok"], true, "{r}");
    assert!(r["result"]["pos"].is_object() && r["result"]["line"].is_object() && r["result"]["textBox"].is_null(), "{r}");
    assert!(call(s, "loki.tableSpot", Some(r#"{"page":0,"x":80,"y":90}"#))["result"]["kind"].is_null());
    // Draw a table, then a press on its left border grabs it for resizing.
    run("table.draw", r#"{"page":0,"x0":100,"y0":100,"x1":400,"y1":220}"#);
    let spot = |x: f64, y: f64| call(s, "loki.tableSpot", Some(&format!(r#"{{"page":0,"x":{x},"y":{y},"reach":4}}"#)))["result"].clone();
    assert_eq!(spot(100.0, 160.0)["kind"], "resize", "{}", spot(100.0, 160.0));
    assert_eq!(spot(90.0, 87.0)["kind"], "handle", "{}", spot(90.0, 87.0));
    assert_eq!(spot(300.0, 150.0)["kind"], serde_json::Value::Null);
    assert!(spot(600.0, 700.0)["kind"].is_null());
    // Hostile input is an empty answer, not a crash.
    for bad in [r#"{}"#, r#"{"page":"a","x":1,"y":1}"#, r#"{"page":99999999999,"x":1e300,"y":-1e300}"#, r#"{"page":0,"x":null,"y":1}"#] {
        for m in ["loki.hit", "loki.tableSpot", "loki.linkAt"] {
            assert_eq!(call(s, m, Some(bad))["ok"], true, "{m} {bad}");
        }
    }
    unsafe { loki_session_free(s) };
}

#[test]
fn recovery_needs_a_folder_and_then_reports_ready() {
    let s = loki_session_new();
    // Without a folder the engine has no recovery, and says so rather than pretending.
    assert_eq!(call(s, "loki.enableRecovery", Some("{}"))["ok"], false);
    let state = call(s, "engine.execute", Some(r#"{"command":"file.recover"}"#));
    assert_ne!(state["result"]["enabled"], true, "{state}");

    let dir = std::env::temp_dir().join(format!("loki-ffi-recovery-{}", std::process::id()));
    let params = json!({"dir": dir.to_str().unwrap()}).to_string();
    assert_eq!(call(s, "loki.enableRecovery", Some(&params))["ok"], true);
    // The worker scans the folder in the background; ticks take its answer in.
    let deadline = std::time::Instant::now() + std::time::Duration::from_secs(20);
    let ready = loop {
        assert_eq!(call(s, "loki.recoveryTick", None)["ok"], true);
        let r = call(s, "engine.execute", Some(r#"{"command":"file.recover"}"#));
        if r["result"]["enabled"] == true {
            assert!(r["result"]["documents"].as_array().is_some_and(|d| d.is_empty()), "{r}");
            break true;
        }
        if std::time::Instant::now() > deadline {
            break false;
        }
        std::thread::sleep(std::time::Duration::from_millis(50));
    };
    assert_eq!(call(s, "loki.recoveryDiscard", None)["ok"], true);
    // SAFETY: freed once.
    unsafe { loki_session_free(s) };
    let _ = std::fs::remove_dir_all(&dir);
    assert!(ready, "recovery never became ready");
}

/// Polls `done` until it holds; the engine's recovery worker answers in the background.
fn until(what: &str, mut done: impl FnMut() -> bool) {
    let deadline = std::time::Instant::now() + std::time::Duration::from_secs(40);
    while !done() {
        assert!(std::time::Instant::now() < deadline, "timed out waiting for {what}");
        std::thread::sleep(std::time::Duration::from_millis(100));
    }
}

/// Runs `file.recover` with `params` and returns the result.
fn recover(s: *mut LokiSession, params: Value) -> Value {
    let p = json!({"command": "file.recover", "params": params}).to_string();
    call(s, "engine.execute", Some(&p))
}

#[test]
fn unsaved_work_survives_the_session_and_can_be_restored() {
    let dir = std::env::temp_dir().join(format!("loki-ffi-recovery-e2e-{}", std::process::id()));
    let dir_params = json!({"dir": dir.to_str().unwrap()}).to_string();
    // A first run types and is ticked until a copy is on disk, then ends without saving.
    let a = loki_session_new();
    assert_eq!(call(a, "loki.enableRecovery", Some(&dir_params))["ok"], true);
    assert_eq!(call(a, "engine.execute", Some(r#"{"command":"text.insert","params":{"text":"Unsaved words worth keeping"}}"#))["ok"], true);
    let has_copy = || {
        std::fs::read_dir(dir.join("recovery"))
            .into_iter()
            .chain(std::fs::read_dir(&dir))
            .flatten()
            .flatten()
            .any(|e| e.path().is_dir() || e.path().is_file())
    };
    until("the first copy", || {
        call(a, "loki.recoveryTick", None);
        has_copy()
    });
    // SAFETY: freed once. A dirty document keeps its copy through a clean close.
    unsafe { loki_session_free(a) };

    // The next run lists it and restores it into its blank document.
    let b = loki_session_new();
    assert_eq!(call(b, "loki.enableRecovery", Some(&dir_params))["ok"], true);
    let mut id = String::new();
    until("the copy to be listed", || {
        call(b, "loki.recoveryTick", None);
        let r = recover(b, json!({}));
        match r["result"]["documents"].as_array().and_then(|d| d.first()) {
            Some(d) => {
                id = d["id"].as_str().unwrap_or_default().to_string();
                assert!(is_stamp(&d["when"]), "the time to show, in local time: {d}");
                true
            }
            None => false,
        }
    });
    assert_eq!(recover(b, json!({"restore": id}))["ok"], true);
    until("the copy to open", || {
        call(b, "loki.recoveryTick", None);
        call(b, "document.inspect", None)["result"].to_string().contains("Unsaved words worth keeping")
    });
    // SAFETY: freed once.
    unsafe { loki_session_free(b) };
    let _ = std::fs::remove_dir_all(&dir);
}

/// A time with a zone shows in the user's (#275), across midnight too; one without has nothing to convert it by.
#[test]
fn times_with_a_zone_show_in_the_users() {
    let new_york = chrono::FixedOffset::west_opt(5 * 3600).unwrap();
    assert_eq!(super::stamp_in(&new_york, "2027-01-01T07:47:12Z").as_deref(), Some("2027-01-01 02:47"));
    assert_eq!(super::stamp_in(&new_york, "2027-01-01T02:10:00.5Z").as_deref(), Some("2026-12-31 21:10"));
    for unzoned in ["2027-01-01T07:47:12", "2027-01-01", "yesterday", ""] {
        assert_eq!(super::stamp_in(&new_york, unzoned), None, "{unzoned:?}");
    }
}

/// `file.info` gives the document's times to show beside the ones it keeps; one it doesn't have stays away.
#[test]
fn info_carries_its_local_times() {
    let mut info = json!({"words": 3, "properties": {"created": "2027-01-01T07:47:12Z", "modified": ""}});
    super::add_shown_times("file.info", &mut info);
    let p = &info["properties"];
    assert!(is_stamp(&p["createdWhen"]), "{p}");
    assert_eq!(p["created"], "2027-01-01T07:47:12Z", "what the document keeps is left alone");
    assert!(p.get("modifiedWhen").is_none(), "{p}");
}

#[test]
fn a_preview_is_taken_back_and_never_undoes_earlier_work() {
    let s = loki_session_new();
    assert_eq!(call(s, "engine.execute", Some(r#"{"command":"text.insert","params":{"text":"Kept"}}"#))["ok"], true);
    let text = |s| call(s, "document.inspect", None)["result"].to_string();
    // A preview that changes the document is in it until the next one or the end.
    let p = call(s, "loki.preview", Some(r#"{"command":"text.insert","params":{"text":" shown"}}"#));
    assert_eq!(p["result"]["applied"], true, "{p}");
    assert!(text(s).contains("Kept shown"));
    // The next preview starts from where the drag began.
    call(s, "loki.preview", Some(r#"{"command":"text.insert","params":{"text":" again"}}"#));
    assert!(text(s).contains("Kept again") && !text(s).contains("shown"));
    assert_eq!(call(s, "loki.endPreview", None)["ok"], true);
    assert!(text(s).contains("Kept") && !text(s).contains("again"));
    // A preview that changes nothing leaves nothing to take back, so ending it can't undo the typing before it.
    let none = call(s, "loki.preview", Some(r#"{"command":"view.ruler","params":{}}"#));
    assert_eq!(none["result"]["applied"], false, "{none}");
    call(s, "loki.endPreview", None);
    call(s, "loki.endPreview", None);
    assert!(text(s).contains("Kept"), "earlier work survives");
    // SAFETY: freed once.
    unsafe { loki_session_free(s) };
}

#[test]
fn the_caret_paragraphs_tab_stops_reach_the_ruler() {
    let s = loki_session_new();
    call(s, "engine.execute", Some(r#"{"command":"para.tabs","params":{"set":[{"pos":72,"align":"center"}]}}"#));
    let st = call(s, "loki.commandState", None);
    let tabs = &st["result"]["layout"]["tabs"];
    assert_eq!(tabs[0]["pos"].as_f64(), Some(72.0), "{st}");
    // SAFETY: freed once.
    unsafe { loki_session_free(s) };
}

#[test]
fn a_front_end_voice_holds_each_sentence_until_moved_on() {
    let s = loki_session_new();
    call(s, "engine.execute", Some(r#"{"command":"text.insert","params":{"text":"One here. Two here."}}"#));
    assert_eq!(call(s, "loki.speechVoice", Some(r#"{"own":true}"#))["ok"], true);
    let r = call(s, "engine.execute", Some(r#"{"command":"review.readAloud"}"#));
    assert_eq!(r["result"]["state"], "playing", "{r}");
    assert_eq!(r["result"]["index"], 0);
    // Nothing speaks and nothing moves on until the front end says so.
    std::thread::sleep(std::time::Duration::from_millis(200));
    let st = call(s, "engine.execute", Some(r#"{"command":"readAloud.status"}"#));
    assert_eq!(st["result"]["index"], 0, "{st}");
    assert_eq!(st["result"]["error"], Value::Null, "{st}");
    let n = call(s, "engine.execute", Some(r#"{"command":"readAloud.next"}"#));
    assert_eq!(n["result"]["index"], 1, "{n}");
    call(s, "engine.execute", Some(r#"{"command":"readAloud.stop"}"#));
    // SAFETY: freed once.
    unsafe { loki_session_free(s) };
}

#[test]
fn a_selected_smart_art_reports_its_outline() {
    let s = loki_session_new();
    let r = call(
        s,
        "engine.execute",
        Some(r#"{"command":"insert.smartArt","params":{"layout":"process","items":["Plan",{"text":"Detail","level":1}]}}"#),
    );
    assert_eq!(r["ok"], true, "{r}");
    let st = call(s, "loki.commandState", None);
    let items = &st["result"]["smartArt"]["items"];
    assert_eq!(items[0]["text"], "Plan", "{st}");
    assert_eq!(items[1]["level"], 1, "{st}");
    // SAFETY: freed once.
    unsafe { loki_session_free(s) };
}

#[test]
fn dialog_reads_follow_the_document() {
    let s = loki_session_new();
    call(s, "engine.execute", Some(r#"{"command":"text.insert","params":{"text":"Once upon a time"}}"#));
    let cap = |s| call(s, "loki.dropCap", None)["result"].clone();
    assert_eq!(cap(s)["position"], "none");
    let r = call(s, "engine.execute", Some(r#"{"command":"insert.dropCap","params":{"position":"margin","lines":2,"distance":6}}"#));
    assert_eq!(r["ok"], true, "{r}");
    let now = cap(s);
    assert_eq!((now["position"].clone(), now["lines"].clone()), (serde_json::json!("margin"), serde_json::json!(2)), "{now}");
    assert!(now["distance"].as_f64().is_some_and(|d| d > 0.0), "{now}");
    // Any Portuguese tag reads the Brazilian list, with month names of its own.
    let pt = call(s, "loki.dateFormats", Some(r#"{"language":"pt-PT"}"#))["result"].clone();
    let en = call(s, "loki.dateFormats", None)["result"].clone();
    assert_eq!(pt["language"], "pt-BR");
    let samples = |v: &Value| {
        v["formats"].as_array().map(|a| a.iter().map(|f| f["sample"].as_str().unwrap_or("").to_string()).collect::<Vec<_>>()).unwrap_or_default()
    };
    assert!(samples(&en).iter().all(|x| !x.is_empty()) && !samples(&en).is_empty());
    assert_ne!(samples(&pt), samples(&en));
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

#[test]
fn paragraph_lines_read_what_the_tabs_and_borders_dialogs_open_with() {
    let s = loki_session_new();
    let run = |s, p: &str| {
        let r = call(s, "engine.execute", Some(p));
        assert_eq!(r["ok"], true, "{r}");
    };
    let lines = |s| call(s, "loki.paraLines", None)["result"].clone();
    run(s, r#"{"command":"text.insert","params":{"text":"Totals"}}"#);
    let plain = lines(s);
    assert_eq!(
        (plain["tabs"].clone(), plain["borders"]["bottom"].clone(), plain["shading"].clone()),
        (json!([]), json!(null), json!(null)),
        "{plain}"
    );
    run(s, r#"{"command":"para.tabs","params":{"set":[{"pos":216,"align":"decimal","leader":"middleDot"}],"default":18}}"#);
    run(s, r#"{"command":"para.borders","params":{"sides":{"bottom":{"style":"dotDash","width":1.5,"color":"FF0000"}}}}"#);
    run(s, r#"{"command":"para.shading","params":{"color":"00FF00","paragraph":true}}"#);
    let revision = call(s, "document.inspect", None)["result"].clone();
    let now = lines(s);
    assert_eq!(now["tabs"], json!([{"pos": 216.0, "align": "decimal", "leader": "middleDot"}]), "{now}");
    assert_eq!(now["defaultTab"], json!(18.0), "{now}");
    assert_eq!(now["borders"]["bottom"], json!({"style": "dotDash", "width": 1.5, "color": "FF0000"}), "{now}");
    assert_eq!((now["borders"]["top"].clone(), now["shading"].clone()), (json!(null), json!("00FF00")), "{now}");
    // Reading changes nothing: the one undo takes off the shading, the last thing done.
    assert_eq!(call(s, "document.inspect", None)["result"], revision);
    run(s, r#"{"command":"edit.undo"}"#);
    assert_eq!(lines(s)["shading"], json!(null));
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

#[test]
fn a_dialogs_commands_are_one_undo_step_or_none() {
    let s = loki_session_new();
    call(s, "engine.execute", Some(r#"{"command":"text.insert","params":{"text":"Totals"}}"#));
    let lines = |s| call(s, "loki.paraLines", None)["result"].clone();
    let text = |s| call(s, "document.inspect", None)["result"].to_string();
    let both = r#"{"steps":[{"command":"para.borders","params":{"kind":"outside"}},{"command":"para.shading","params":{"color":"00FF00","paragraph":true}}]}"#;
    let r = call(s, "loki.runSteps", Some(both));
    assert_eq!(r["ok"], true, "{r}");
    assert_eq!(lines(s)["shading"], json!("00FF00"));
    call(s, "engine.execute", Some(r#"{"command":"edit.undo"}"#));
    assert_eq!((lines(s)["shading"].clone(), lines(s)["borders"]["top"].clone()), (json!(null), json!(null)));
    assert!(text(s).contains("Totals"), "the typing before the dialog is a step of its own");
    // A step that fails takes the ones before it back.
    let r = call(
        s,
        "loki.runSteps",
        Some(r#"{"steps":[{"command":"para.shading","params":{"color":"FF0000","paragraph":true}},{"command":"no.such"}]}"#),
    );
    assert_eq!(r["ok"], false, "{r}");
    assert_eq!(lines(s)["shading"], json!(null));
    // A first step that changes nothing doesn't join the next one onto the typing.
    call(s, "loki.runSteps", Some(r#"{"steps":[{"command":"para.state"},{"command":"para.shading","params":{"color":"0000FF","paragraph":true}}]}"#));
    call(s, "engine.execute", Some(r#"{"command":"edit.undo"}"#));
    assert!(text(s).contains("Totals"));
    for bad in [None, Some(r#"{"steps":5}"#), Some(r#"{"steps":[{}]}"#)] {
        assert_eq!(call(s, "loki.runSteps", bad)["ok"], false, "{bad:?}");
    }
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

/// The app makes room for every page before drawing any: `loki.pages` gives each page's size, and it is the size
/// `loki_render_page` draws, also where sections differ.
#[test]
fn every_page_size_is_known_without_drawing_it() {
    let s = loki_session_new();
    let run = |command: &str, params: &str| {
        let r = call(s, "engine.execute", Some(&format!(r#"{{"command":"{command}","params":{params}}}"#)));
        assert_eq!(r["ok"], true, "{command}: {r}");
        r
    };
    run("text.insert", r#"{"text":"Portrait"}"#);
    run("layout.break", r#"{"kind":"nextPage"}"#);
    run("text.insert", r#"{"text":"Landscape"}"#);
    run("layout.orientation", r#"{"value":"landscape"}"#);
    let before = run("file.info", "{}")["result"].clone();

    let r = call(s, "loki.pages", None);
    assert_eq!(r["ok"], true, "{r}");
    let pages = r["result"].as_array().cloned().unwrap_or_default();
    assert_eq!(pages.len(), 2, "{r}");
    assert!(pages[0]["w"].as_f64() < pages[0]["h"].as_f64(), "the first is upright: {r}");
    assert!(pages[1]["w"].as_f64() > pages[1]["h"].as_f64(), "the second lies on its side: {r}");
    for (i, page) in pages.iter().enumerate() {
        let (mut w, mut h, mut n) = (0, 0, 0);
        // SAFETY: valid session and out-pointers.
        let px = unsafe { loki_render_page(s, i as u32, 1.5, &mut w, &mut h, &mut n) };
        assert!(!px.is_null());
        // SAFETY: from `loki_render_page` with these dimensions.
        unsafe { loki_buffer_free(px, w as usize * h as usize * 4) };
        let drawn = |k: &str| (page[k].as_f64().unwrap_or(0.0) * 1.5).ceil() as u32;
        assert_eq!((drawn("w"), drawn("h")), (w, h), "page {i}");
    }
    assert_eq!(run("file.info", "{}")["result"], before, "asking changes nothing");
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

/// Rows `top..top + rows` of a page as `loki_render_slice` draws them: (width, height, RGBA), or None.
fn slice(s: *mut LokiSession, page: u32, scale: f32, top: u32, rows: u32) -> Option<(u32, u32, Vec<u8>)> {
    let (mut w, mut h, mut n) = (0, 0, 0);
    // SAFETY: valid session and out-pointers.
    let px = unsafe { loki_render_slice(s, page, scale, top, rows, &mut w, &mut h, &mut n) };
    if px.is_null() {
        return None;
    }
    let len = w as usize * h as usize * 4;
    // SAFETY: the buffer is `len` bytes, and is freed once below.
    let bytes = unsafe { std::slice::from_raw_parts(px, len) }.to_vec();
    unsafe { loki_buffer_free(px, len) };
    Some((w, h, bytes))
}

/// Strips of 97 rows of the first page, which cut through lines of text, stack up to the page as `loki_render_page`
/// draws it. Returns the page's height in pixels.
fn assert_slices_stack(s: *mut LokiSession, scale: f32) -> u32 {
    let (mut w, mut h, mut n) = (0, 0, 0);
    // SAFETY: valid session and out-pointers.
    let px = unsafe { loki_render_page(s, 0, scale, &mut w, &mut h, &mut n) };
    assert!(!px.is_null());
    let len = w as usize * h as usize * 4;
    // SAFETY: the buffer is `len` bytes, and is freed once below.
    let whole = unsafe { std::slice::from_raw_parts(px, len) }.to_vec();
    unsafe { loki_buffer_free(px, len) };

    let mut stacked = Vec::new();
    let mut top = 0;
    // The last strip is whatever is left.
    while top < h {
        let (sw, sh, bytes) = slice(s, 0, scale, top, 97).unwrap_or_default();
        assert_eq!((sw, sh), (w, 97.min(h - top)), "at row {top}");
        stacked.extend(bytes);
        top += sh;
    }
    assert_eq!(stacked.len(), whole.len());
    let differing = stacked.iter().zip(&whole).filter(|(a, b)| a.abs_diff(**b) > 2).count();
    assert_eq!(differing, 0, "bytes that differ from the whole page");
    h
}

#[test]
fn a_pages_slices_stacked_are_the_page() {
    let s = loki_session_new();
    for i in 0..30 {
        call(s, "engine.execute", Some(&format!(r#"{{"command":"text.insert","params":{{"text":"Line {i} of the page to be cut into strips."}}}}"#)));
        call(s, "engine.execute", Some(r#"{"command":"text.newParagraph"}"#));
    }
    let scale = 1.5;
    let h = assert_slices_stack(s, scale);
    // Nothing is below the page, and no rows is nothing.
    assert!(slice(s, 0, scale, h, 97).is_none());
    assert!(slice(s, 0, scale, 0, 0).is_none());
    assert!(slice(s, u32::MAX, f32::NAN, u32::MAX, u32::MAX).is_none());
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

/// A very large letter reaches far above and below its baseline: each strip it crosses draws its part.
#[test]
fn a_very_large_letter_is_whole_across_slices() {
    let s = loki_session_new();
    for (command, params) in [("format.size", r#"{"size":500}"#), ("text.insert", r#"{"text":"lg"}"#)] {
        let r = call(s, "engine.execute", Some(&format!(r#"{{"command":"{command}","params":{params}}}"#)));
        assert_eq!(r["ok"], true, "{command}: {r}");
    }
    assert_slices_stack(s, 1.0);
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

/// Web Layout is one page as tall as the document, taller than one bitmap may be: its slices reach the end.
#[test]
fn the_end_of_a_long_web_page_is_drawn() {
    let s = loki_session_new();
    // Enough to be well past the height below whichever installed fonts the text is set in: line heights differ.
    for i in 0..480 {
        call(
            s,
            "engine.execute",
            Some(&format!(
                r#"{{"command":"text.insert","params":{{"text":"Paragraph {i} wraps over a few lines in a narrow window, again and again and again."}}}}"#
            )),
        );
        call(s, "engine.execute", Some(r#"{"command":"text.newParagraph"}"#));
    }
    call(s, "engine.execute", Some(r#"{"command":"view.webLayout"}"#));
    call(s, "loki.viewport", Some(r#"{"width":380,"height":700}"#));
    let page = call(s, "loki.pages", None)["result"][0].clone();
    let scale = 1.5;
    let rows = (page["h"].as_f64().unwrap_or(0.0) * f64::from(scale)).ceil() as u32;
    assert!(rows > 20_000, "taller than a bitmap may be: {rows}");
    // The last strip with text in it: the final paragraphs end just above the bottom of the page.
    let (_, h, bytes) = slice(s, 0, scale, rows - 600, 600).unwrap_or_default();
    assert_eq!(h, 600);
    let ink = bytes.as_chunks::<4>().0.iter().filter(|p| p[0] < 128).count();
    assert!(ink > 100, "dark pixels in the last strip: {ink}");
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

/// Strips drawn at different times belong together only if the layout is the same one: `loki.layoutId` says so.
#[test]
fn the_layout_id_moves_only_when_the_layout_does() {
    let s = loki_session_new();
    let id = || call(s, "loki.layoutId", None)["result"].as_u64();
    let first = id();
    assert!(first.is_some());
    call(s, "loki.pages", None);
    call(s, "engine.execute", Some(r#"{"command":"view.state"}"#));
    call(s, "engine.execute", Some(r#"{"command":"review.wordCount"}"#));
    assert_eq!(id(), first, "reading changes nothing");
    call(s, "engine.execute", Some(r#"{"command":"text.insert","params":{"text":"More."}}"#));
    let edited = id();
    assert_ne!(edited, first, "an edit lays the document out again");
    call(s, "engine.execute", Some(r#"{"command":"edit.undo"}"#));
    let undone = id();
    assert!(undone != edited && undone.is_some(), "so does taking it back");
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

/// What stands in for a page not drawn yet takes the paper's colour from `loki.pages`: it is the colour a strip has
/// where nothing is on it.
#[test]
fn each_page_says_what_colour_its_paper_is_drawn() {
    let s = loki_session_new();
    let run = |command: &str, params: &str| {
        let r = call(s, "engine.execute", Some(&format!(r#"{{"command":"{command}","params":{params}}}"#)));
        assert_eq!(r["ok"], true, "{command}: {r}");
    };
    let agrees = |when: &str| {
        let paper = call(s, "loki.pages", None)["result"][0]["paper"].as_str().unwrap_or_default().to_owned();
        let (_, _, px) = slice(s, 0, 1.0, 0, 8).unwrap_or_default();
        let drawn = px.get(..3).map(|c| format!("{:02X}{:02X}{:02X}", c[0], c[1], c[2])).unwrap_or_default();
        assert_eq!(paper, drawn, "{when}");
        paper
    };
    let white = agrees("as it opens");
    run("view.darkMode", "{}");
    assert_ne!(agrees("in dark mode"), white);
    run("view.darkMode", "{}");
    run("design.pageColor", r##"{"color":"#1F3864"}"##);
    assert_ne!(agrees("with a page colour"), white);
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

/// Strips drawn one after another may share work: each still shows the page as it is now, also after changes that
/// don't lay it out again, such as which of the body and the header is dimmed.
#[test]
fn strips_follow_every_change_to_how_the_page_looks() {
    let s = loki_session_new();
    for (command, params) in [
        ("text.insert", r#"{"text":"Body text under a header."}"#),
        ("insert.header", "{}"),
        ("text.insert", r#"{"text":"Header text."}"#),
        ("insert.closeHeader", "{}"),
        ("insert.header", "{}"),
        ("insert.closeHeader", "{}"),
        ("view.darkMode", "{}"),
        ("text.insert", r#"{"text":" And more."}"#),
        ("view.marks", "{}"),
        ("edit.undo", "{}"),
    ] {
        let r = call(s, "engine.execute", Some(&format!(r#"{{"command":"{command}","params":{params}}}"#)));
        assert_eq!(r["ok"], true, "{command}: {r}");
        assert_slices_stack(s, 1.0);
    }
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

/// The screen paper colour is the app's own tint: `loki.pages` says when it may lie over the pages. Read Mode's own
/// sepia or inverse takes its place, and dark pages take none.
#[test]
fn each_page_says_whether_the_screen_paper_tint_goes_over_it() {
    let s = loki_session_new();
    let run = |command: &str, params: &str| {
        let r = call(s, "engine.execute", Some(&format!(r#"{{"command":"{command}","params":{params}}}"#)));
        assert_eq!(r["ok"], true, "{command}: {r}");
    };
    let tinted = || call(s, "loki.pages", None)["result"][0]["screenTint"].as_bool();
    assert_eq!(tinted(), Some(true));
    run("view.darkMode", "{}");
    assert_eq!(tinted(), Some(false), "dark pages");
    // Read Mode takes its colour from its own setting: Dark Mode doesn't apply to it.
    run("view.readMode", "{}");
    assert_eq!(tinted(), Some(true), "Read Mode with no colour of its own");
    for colour in ["sepia", "inverse"] {
        run("view.readPageColor", &format!(r#"{{"value":"{colour}"}}"#));
        assert_eq!(tinted(), Some(false), "Read Mode in {colour}");
    }
    run("view.printLayout", "{}");
    run("view.darkMode", "{}");
    assert_eq!(tinted(), Some(true), "Read Mode's colour stays with Read Mode");
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

/// Cargo takes patches only from the workspace being built, so this one repeats the root's. An upstream sync that
/// moves the root's and not these builds the engine here against another revision, with nothing else saying so.
#[test]
fn this_workspaces_patches_are_the_roots() {
    let patches = |manifest: &str| {
        let path = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join(manifest);
        let text = std::fs::read_to_string(&path).unwrap();
        let lines: Vec<String> = text
            .lines()
            .skip_while(|l| l.trim() != "[patch.crates-io]")
            .skip(1)
            .take_while(|l| !l.starts_with('['))
            .filter(|l| !l.trim().is_empty() && !l.starts_with('#'))
            .map(str::to_string)
            .collect();
        assert!(!lines.is_empty(), "no patches in {}", path.display());
        lines
    };
    let root = patches("../../Cargo.toml");
    for patch in patches("../Cargo.toml") {
        assert!(root.contains(&patch), "loki-text/Cargo.toml has a patch the root Cargo.toml doesn't: {patch}");
    }
}

mod plurals;
mod publish;
mod zotero;

/// Loki Text never draws subpixel text (its pages are bitmaps Compose scales and turns), so Screen Text Smoothing's
/// `subpixel` is refused with the reason, directly and inside a dialog's steps, and the setting stays (#100).
#[test]
fn subpixel_text_smoothing_is_refused_with_the_reason() {
    let s = loki_session_new();
    let set = |value: &str| format!(r#"{{"command":"view.textSmoothing","params":{{"value":"{value}"}}}}"#);
    assert_eq!(call(s, "engine.execute", Some(&set("grayscale")))["ok"], true);
    let r = call(s, "engine.execute", Some(&set("subpixel")));
    assert_eq!(r["ok"], false);
    assert!(r["error"].as_str().unwrap_or_default().contains("subpixel"), "{r}");
    let steps = format!(r#"{{"steps":[{}]}}"#, set("subpixel"));
    assert_eq!(call(s, "loki.runSteps", Some(&steps))["ok"], false);
    // Every other way a command reaches the engine: a drag's preview, the protocol's `command`, and the id itself.
    assert_eq!(call(s, "loki.preview", Some(&set("subpixel")))["ok"], false);
    assert_eq!(call(s, "command", Some(&set("subpixel")))["ok"], false);
    assert_eq!(call(s, "view.textSmoothing", Some(r#"{"value":"subpixel"}"#))["ok"], false);
    // SAFETY: from `loki_session_new`, not freed yet.
    let smoothing = unsafe { (*s).inner.session.prefs.text_smoothing };
    assert_eq!(smoothing, wordcraft_engine::cmd::view::TextSmoothing::Grayscale);
    assert_eq!(call(s, "engine.execute", Some(&set("system")))["ok"], true);
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

/// Loki Text has no editor for Markdown Source, where the engine refuses every edit to the page: the view can't be
/// turned on, however it is asked for, and command state greys it out with the reason (#135). For a `.md` file, which
/// is the only kind the engine would do it for.
#[test]
fn markdown_source_is_refused_and_greyed_out() {
    let dir = std::env::temp_dir().join(format!("loki-ffi-markdown-{}", std::process::id()));
    std::fs::create_dir_all(&dir).unwrap();
    let path = dir.join("notes.md");
    std::fs::write(&path, "# Notes\n").unwrap();
    let s = loki_session_new();
    let opened = call(s, "engine.execute", Some(&json!({"command": "file.open", "params": {"path": path.to_str().unwrap()}}).to_string()));
    assert_eq!(opened["ok"], true, "{opened}");

    let state = call(s, "loki.commandState", None);
    let why = state["result"]["disabled"]["view.markdownSource"].as_str().unwrap_or_default().to_string();
    assert!(why.contains("Loki Text"), "{state}");

    let run = r#"{"command":"view.markdownSource"}"#;
    for (method, params) in [("engine.execute", run), ("command", run), ("loki.preview", run), ("view.markdownSource", "{}")] {
        let r = call(s, method, Some(params));
        assert_eq!((r["ok"].clone(), r["error"].clone()), (json!(false), json!(why)), "{method}: {r}");
    }
    assert_eq!(call(s, "loki.runSteps", Some(&format!(r#"{{"steps":[{run}]}}"#)))["ok"], false);
    // The page can still be typed on.
    let typed = call(s, "engine.execute", Some(r#"{"command":"text.insert","params":{"text":"More"}}"#));
    assert_eq!(typed["ok"], true, "{typed}");
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
    let _ = std::fs::remove_dir_all(&dir);
}

/// Pages never get subpixel edges, whatever Screen Text Smoothing has stored (#100): a choice loaded from elsewhere,
/// or upstream's egui rule that turns `subpixel` into LCD edges arriving in a merge, must not reach these bitmaps.
#[test]
fn pages_never_get_subpixel_edges_whatever_is_stored() {
    use wordcraft_engine::cmd::view::TextSmoothing;
    let mut sess = wordcraft_engine::Session::new(wordcraft_doc::Document::default());
    for choice in [TextSmoothing::System, TextSmoothing::Grayscale, TextSmoothing::Subpixel] {
        sess.prefs.text_smoothing = choice;
        assert_eq!(render_options(&sess).lcd, None, "{choice:?}");
    }
}

/// A time as the front end shows it: `YYYY-MM-DD HH:MM`.
fn is_stamp(v: &Value) -> bool {
    let shape = "dddd-dd-dd dd:dd";
    v.as_str()
        .is_some_and(|t| t.len() == shape.len() && t.chars().zip(shape.chars()).all(|(c, p)| if p == 'd' { c.is_ascii_digit() } else { c == p }))
}

/// `review.comments` gives each comment the time to show (#234): the one it was made at, in local time, not the UTC
/// time the document keeps beside it.
#[test]
fn comments_carry_their_local_time() {
    let s = loki_session_new();
    let run = |cmd: &str, params: &str| call(s, "engine.execute", Some(&format!(r#"{{"command":"{cmd}","params":{params}}}"#)));
    run("text.insert", r#"{"text":"Some text"}"#);
    run("edit.selectAll", "{}");
    assert_eq!(run("review.newComment", r#"{"text":"Check this"}"#)["ok"], true);
    let list = run("review.comments", "{}")["result"].clone();
    let first = &list[0];
    assert!(is_stamp(&first["when"]), "{list}");
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

/// `loki.changeAt` (#106): the tracked change under a page point, with its author and date, for the hover tip; nothing
/// on text that has no change.
#[test]
fn change_at_names_the_tracked_change_under_a_point() {
    let s = loki_session_new();
    let run = |cmd: &str, params: &str| call(s, "engine.execute", Some(&format!(r#"{{"command":"{cmd}","params":{params}}}"#)));
    run("review.trackChanges", r#"{"value":true}"#);
    run("text.insert", r#"{"text":"alpha"}"#);
    run("review.trackChanges", r#"{"value":false}"#);
    run("text.insert", r#"{"text":" plain"}"#);
    // The point a little right of the caret at [off], halfway down its line: on the character after it.
    let point_after = |off: u32| {
        run("caret.set", &format!(r#"{{"pos":{{"story":"body","path":[0],"off":{off}}}}}"#));
        let c = call(s, "loki.selection", None)["result"]["caret"].clone();
        let (x, y) = (c["x"].as_f64().unwrap() + 1.5, c["top"].as_f64().unwrap() + c["height"].as_f64().unwrap() / 2.0);
        call(s, "loki.changeAt", Some(&format!(r#"{{"page":{},"x":{x},"y":{y}}}"#, c["page"])))["result"].clone()
    };
    let inserted = point_after(2);
    assert_eq!(inserted["kind"], "inserted", "{inserted}");
    assert!(inserted["author"].is_string() && inserted["date"].is_string(), "{inserted}");
    assert!(is_stamp(&inserted["when"]), "the time to show, in local time: {inserted}");
    assert_eq!(point_after(8)["kind"], Value::Null, "plain text has no change");
    // With markup hidden the page marks nothing, so nothing is named.
    run("review.showMarkup", "{}");
    assert_eq!(point_after(2)["kind"], Value::Null, "markup hidden");
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

/// `loki.linkAt` (#276): where the link under a page point leads; only web and email addresses may go to the system, and
/// nothing counts beside the linked text.
#[test]
fn link_at_says_where_the_link_under_a_point_leads() {
    let s = loki_session_new();
    let run = |cmd: &str, params: &str| call(s, "engine.execute", Some(&format!(r#"{{"command":"{cmd}","params":{params}}}"#)));
    let at = |page: &Value, x: f64, y: f64| call(s, "loki.linkAt", Some(&format!(r#"{{"page":{page},"x":{x},"y":{y}}}"#)))["result"].clone();
    // The word "link" in "a link here", linked to [url]; then the point on its first letter.
    let linked_to = |url: &str| {
        run("select.all", "{}");
        run("text.insert", r#"{"text":"a link here"}"#);
        run("select.text", r#"{"text":"link"}"#);
        let made = run("insert.link", &json!({"url": url}).to_string());
        assert_eq!(made["ok"], true, "{made}");
        run("caret.set", r#"{"pos":{"story":"body","path":[0],"off":2}}"#);
        let c = call(s, "loki.selection", None)["result"]["caret"].clone();
        let (x, y) = (c["x"].as_f64().unwrap() + 1.5, c["top"].as_f64().unwrap() + c["height"].as_f64().unwrap() / 2.0);
        (c["page"].clone(), x, y)
    };
    let (page, x, y) = linked_to("https://example.com/a");
    assert_eq!(at(&page, x, y), json!({"kind": "url", "to": "https://example.com/a"}));
    assert_eq!(at(&page, x - 8.0, y)["kind"], Value::Null, "the plain text before it");
    assert_eq!(at(&page, x, y + 200.0)["kind"], Value::Null, "below it");
    let (page, x, y) = linked_to("#Here");
    assert_eq!(at(&page, x, y), json!({"kind": "bookmark", "to": "Here"}));
    let (page, x, y) = linked_to("file:///etc/passwd");
    assert_eq!(at(&page, x, y), json!({"kind": "refused"}));
    let (page, x, y) = linked_to("https://host:99999/");
    assert_eq!(at(&page, x, y), json!({"kind": "invalid"}));
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

/// `loki.linkAt` finds a linked shape's link with the caret in a text box too, where a click on the shape goes to the page.
#[test]
fn link_at_finds_a_shapes_link_from_inside_a_text_box() {
    let s = loki_session_new();
    let run = |cmd: &str, params: &str| {
        let r = call(s, "engine.execute", Some(&format!(r#"{{"command":"{cmd}","params":{params}}}"#)));
        assert_eq!(r["ok"], true, "{cmd}: {r}");
    };
    run("text.insert", r#"{"text":"Some text"}"#);
    run("insert.shape", r#"{"kind":"rectangle","width":80,"height":40}"#);
    run("arrange.bounds", r#"{"page":0,"x":300,"y":500}"#);
    run("insert.link", r#"{"url":"https://example.com/shape"}"#);
    let at = || call(s, "loki.linkAt", Some(r#"{"page":0,"x":340,"y":520}"#))["result"].clone();
    let link = json!({"kind": "url", "to": "https://example.com/shape"});
    assert_eq!(at(), link, "with the shape selected");
    run("caret.set", r#"{"pos":{"story":"body","path":[0],"off":0}}"#);
    run("insert.textBox", r#"{"text":"boxed","width":60,"height":30}"#);
    run("text.insert", r#"{"text":"more"}"#);
    assert_eq!(at(), link, "with the caret in the text box");
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

/// `loki.changeAt` looks in the story under the pointer, as a click there would, not only the caret's: a tracked
/// insertion in a footnote is named while the caret is in the body.
#[test]
fn change_at_looks_in_the_story_under_the_pointer() {
    let s = loki_session_new();
    let run = |cmd: &str, params: &str| call(s, "engine.execute", Some(&format!(r#"{{"command":"{cmd}","params":{params}}}"#)))["result"].clone();
    run("text.insert", r#"{"text":"Body text"}"#);
    let id = run("references.footnote", "{}")["id"].as_u64().unwrap();
    let in_note = |off: u32| format!(r#"{{"pos":{{"story":{{"part":{id}}},"path":[0],"off":{off}}}}}"#);
    run("caret.set", &in_note(0));
    run("review.trackChanges", r#"{"value":true}"#);
    run("text.insert", r#"{"text":"noted"}"#);
    run("review.trackChanges", r#"{"value":false}"#);
    // A point on the footnote's second character, found while the caret is there.
    run("caret.set", &in_note(1));
    let c = call(s, "loki.selection", None)["result"]["caret"].clone();
    let (x, y) = (c["x"].as_f64().unwrap() + 1.5, c["top"].as_f64().unwrap() + c["height"].as_f64().unwrap() / 2.0);
    run("caret.set", r#"{"pos":{"story":"body","path":[0],"off":1}}"#);
    let at = call(s, "loki.changeAt", Some(&format!(r#"{{"page":{},"x":{x},"y":{y}}}"#, c["page"])))["result"].clone();
    assert_eq!(at["kind"], "inserted", "{at}");
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}

#[test]
fn command_state_reports_radio_controls_and_open_embedded_refuses_without_selection() {
    let s = loki_session_new();
    let state = call(s, "loki.commandState", None)["result"].clone();
    assert_eq!(state["hasRadioControls"], json!(false), "{state}");
    let open = call(s, "loki.openEmbeddedWith", None);
    assert_eq!(open["ok"], json!(false), "{open}");
    assert!(open["error"].as_str().is_some_and(|e| !e.is_empty()), "{open}");
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
}
