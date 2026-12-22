//! Embedded object files for Loki Text: inspecting whether the selected picture carries a saveable
//! or openable file, and handing a safe copy to the system's app chooser (`loki.openEmbeddedWith`).
//!
//! Security rules match WordCraft's desktop front end (`crates/ui-egui/src/open_with.rs`):
//! only macro-free document/text kinds whose content matches their name can be opened in another
//! app, written into a fresh user-private temporary folder (and marked ZoneId=3 on Windows), and
//! handed to the system's explicit app chooser (`OpenURI.OpenFile` with `ask=true` on Linux,
//! `OpenWith.exe` on Windows). Elsewhere, or for any other kind of file, the user saves a copy
//! instead (`object.saveEmbedded`).

use std::path::{Path, PathBuf};

use serde_json::{Value, json};
use wordcraft_engine::Session;
use wordcraft_engine::cmd::objects::{EmbeddedFile, embedded_file};

/// Whether this platform has a system app chooser Loki Text can hand a file to.
pub(crate) const AVAILABLE: bool = cfg!(any(target_os = "linux", windows));

/// Macro-free kinds of embedded file Open With… may hand to an app chooser.
const OPENABLE: [&str; 6] = ["xlsx", "docx", "pptx", "csv", "rtf", "txt"];

/// Whether `name` holding `bytes` is safe to offer in Open With…: plain filename of a kind in
/// [`OPENABLE`] whose content matches that kind and contains no macro or OpenDocument markers.
pub(crate) fn openable(name: &str, bytes: &[u8]) -> bool {
    if name.is_empty() || name.starts_with('.') || name.contains(['/', '\\', ':']) {
        return false;
    }
    let Some(ext) = Path::new(name).extension().and_then(|e| e.to_str()) else {
        return false;
    };
    let ext = ext.to_ascii_lowercase();
    if !OPENABLE.contains(&ext.as_str()) {
        return false;
    }
    match ext.as_str() {
        "xlsx" | "docx" | "pptx" => is_macro_free_package(&ext, bytes),
        "rtf" => bytes.starts_with(b"{\\rtf"),
        "csv" | "txt" => is_plain_text(bytes),
        _ => false,
    }
}

/// An Office Open XML package matching `ext`, with no macro or OpenDocument markers.
fn is_macro_free_package(ext: &str, bytes: &[u8]) -> bool {
    const REFUSED: [&[u8]; 5] = [b"vbaProject", b"vbaData", b"macrosheets", b"macroEnabled", b"META-INF/manifest.xml"];
    let has = |needle: &[u8]| bytes.windows(needle.len()).any(|w| w == needle);
    bytes.starts_with(b"PK\x03\x04") && !REFUSED.iter().any(|m| has(m)) && main_part_is(ext, bytes) == Some(true)
}

/// Checks that the package's root `officeDocument` relationship exists and declares the expected
/// main content type for `ext`, with no duplicate entries, path traversal, or OpenDocument markers.
fn main_part_is(ext: &str, bytes: &[u8]) -> Option<bool> {
    const MAX_PART: u64 = 4 * 1024 * 1024;
    let expected = match ext {
        "docx" => "application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml",
        "xlsx" => "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml",
        "pptx" => "application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml",
        _ => return None,
    };
    let mut zip = craft_zip::Archive::open(bytes, craft_zip::Limits { max_entries: 20_000, max_total_bytes: 2 * MAX_PART }).ok()?;
    let foreign = |name: &str| {
        let name = name.to_ascii_lowercase();
        name == "mimetype" || name.starts_with("meta-inf/") || name.starts_with("basic/")
    };
    if zip.has_duplicate_names() || zip.has_traversal_component() || zip.names().any(|n| foreign(&n)) {
        return None;
    }
    let mut xml = |name: &str| {
        let part = zip.read(name, MAX_PART).ok()??;
        craft_xml::Options { doctype: craft_xml::Doctype::Reject, ..craft_xml::Options::local().strict() }.parse(&part).ok()
    };
    let rels = xml("_rels/.rels")?;
    let types = xml("[Content_Types].xml")?;
    let mut mains = rels.children("Relationship").filter(|r| r.attr("Type").is_some_and(|t| t.ends_with("/officeDocument")));
    let (main, None) = (mains.next()?, mains.next()) else { return None };
    if main.attr("TargetMode").is_some_and(|m| m.eq_ignore_ascii_case("External")) {
        return None;
    }
    let target = main.attr("Target")?;
    let part = target.strip_prefix('/').unwrap_or(target);
    if !zip.contains(part) {
        return None;
    }
    let declared = |element: &'static str, key: &'static str, value: &str| -> Vec<&str> {
        let same = |e: &&craft_xml::El| e.attr(key).is_some_and(|k| k.trim_start_matches('/').eq_ignore_ascii_case(value));
        types.children(element).filter(same).map(|e| e.attr("ContentType").unwrap_or_default()).collect()
    };
    let mut kinds = declared("Override", "PartName", part);
    if kinds.is_empty() {
        kinds = declared("Default", "Extension", Path::new(part).extension()?.to_str()?);
    }
    Some(!kinds.is_empty() && kinds.iter().all(|k| k.eq_ignore_ascii_case(expected)))
}

/// Plain text (UTF-8 or UTF-16 with BOM), rejecting NUL bytes and SYLK (`ID;`) spreadsheets.
fn is_plain_text(bytes: &[u8]) -> bool {
    if bytes.starts_with(&[0xFF, 0xFE]) || bytes.starts_with(&[0xFE, 0xFF]) {
        return true;
    }
    let start = bytes.strip_prefix(b"\xEF\xBB\xBF").unwrap_or(bytes).trim_ascii_start();
    !bytes.contains(&0) && !start.get(..3).is_some_and(|s| s.eq_ignore_ascii_case(b"ID;"))
}

/// What `loki.commandState` reports under `picture.embeddedFile` (null when none is saveable).
pub(crate) fn state(sess: &Session) -> Value {
    let Ok(file) = embedded_file(sess) else {
        return Value::Null;
    };
    let is_openable = openable(&file.name, &file.bytes);
    json!({
        "name": file.name,
        "part": file.part,
        "openable": is_openable,
        "canOpenWith": AVAILABLE && is_openable,
    })
}

/// Why Open With… refuses `file` here, or `None` when it may proceed.
pub(crate) fn open_with_refusal(file: &EmbeddedFile) -> Option<&'static str> {
    if !AVAILABLE {
        return Some("Opening embedded files isn't available on this system yet. Save a copy instead.");
    }
    if !openable(&file.name, &file.bytes) {
        return Some("This kind of file can only be saved, not opened from the document.");
    }
    None
}

/// Writes `bytes` as `name` inside a fresh user-private directory under `root`.
pub(crate) fn write_copy(root: &Path, name: &str, bytes: &[u8]) -> std::io::Result<PathBuf> {
    use std::sync::atomic::{AtomicU64, Ordering};
    static NEXT: AtomicU64 = AtomicU64::new(0);
    let stamp = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_nanos()).unwrap_or_default();
    let n = NEXT.fetch_add(1, Ordering::Relaxed);
    let dir = root.join(format!("loki-embedded-{}-{stamp}-{n}", std::process::id()));
    #[cfg(unix)]
    let builder = {
        let mut builder = std::fs::DirBuilder::new();
        std::os::unix::fs::DirBuilderExt::mode(&mut builder, 0o700);
        builder
    };
    #[cfg(not(unix))]
    let builder = std::fs::DirBuilder::new();
    builder.create(&dir)?;
    let path = dir.join(name);
    let mut file = std::fs::OpenOptions::new().write(true).create_new(true).open(&path)?;
    if cfg!(windows) {
        mark_from_internet(&path)?;
    }
    std::io::Write::write_all(&mut file, bytes)?;
    Ok(path)
}

/// Windows Zone.Identifier stream marking the extracted file as Zone 3 (Internet).
const FROM_THE_INTERNET: &str = "[ZoneTransfer]\r\nZoneId=3\r\n";

fn mark_from_internet(path: &Path) -> std::io::Result<()> {
    let mut stream = path.as_os_str().to_owned();
    stream.push(":Zone.Identifier");
    std::fs::write(stream, FROM_THE_INTERNET)
}

/// `loki.openEmbeddedWith`: validates the selected embedded object's file, writes a private
/// temporary copy, and launches the system app chooser in the background.
pub(crate) fn open_with(sess: &Session) -> Result<Value, String> {
    let file = embedded_file(sess).map_err(|why| why.to_string())?;
    if let Some(why) = open_with_refusal(&file) {
        return Err(why.to_string());
    }
    let path = write_copy(&std::env::temp_dir(), &file.name, &file.bytes).map_err(|e| format!("Couldn't make a copy to open: {e}"))?;
    let name = file.name.clone();
    std::thread::Builder::new()
        .name("loki-open-with".into())
        .spawn(move || {
            let _ = show_chooser(&path);
        })
        .map_err(|e| format!("Couldn't start the app chooser: {e}"))?;
    Ok(json!({"choosing": true, "name": name}))
}

#[cfg(target_os = "linux")]
fn show_chooser(path: &Path) -> Result<(), String> {
    use std::collections::HashMap;
    use std::sync::atomic::{AtomicU64, Ordering};
    use zbus::MatchRule;
    use zbus::message::Type;
    use zbus::zvariant::{Fd, OwnedObjectPath, OwnedValue, Value as ZValue};
    const PORTAL: &str = "org.freedesktop.portal.Desktop";
    static NEXT: AtomicU64 = AtomicU64::new(0);
    let error = |e: zbus::Error| e.to_string();
    let file = std::fs::File::open(path).map_err(|e| e.to_string())?;
    let connection = zbus::blocking::Connection::session().map_err(error)?;
    let sender = connection.unique_name().map(|n| n.as_str().trim_start_matches(':').replace('.', "_")).ok_or("no name on the session bus")?;
    let token = format!("loki{}_{}", std::process::id(), NEXT.fetch_add(1, Ordering::Relaxed));
    let incoming = zbus::blocking::MessageIterator::from(&connection);
    let bus = zbus::blocking::fdo::DBusProxy::new(&connection).map_err(error)?;
    let requests = format!("/org/freedesktop/portal/desktop/request/{sender}");
    let response = MatchRule::builder()
        .msg_type(Type::Signal)
        .interface("org.freedesktop.portal.Request")
        .and_then(|b| b.member("Response"))
        .and_then(|b| b.path_namespace(requests.as_str()))
        .map_err(error)?
        .build();
    let portal_left = MatchRule::builder()
        .msg_type(Type::Signal)
        .sender("org.freedesktop.DBus")
        .and_then(|b| b.interface("org.freedesktop.DBus"))
        .and_then(|b| b.member("NameOwnerChanged"))
        .and_then(|b| b.arg(0, PORTAL))
        .map_err(error)?
        .build();
    bus.add_match_rule(response).map_err(|e| e.to_string())?;
    bus.add_match_rule(portal_left).map_err(|e| e.to_string())?;
    let options: HashMap<&str, ZValue> = HashMap::from([("ask", ZValue::from(true)), ("handle_token", ZValue::from(token.as_str()))]);
    let reply = connection
        .call_method(
            Some(PORTAL),
            "/org/freedesktop/portal/desktop",
            Some("org.freedesktop.portal.OpenURI"),
            "OpenFile",
            &("", Fd::from(&file), options),
        )
        .map_err(error)?;
    let request: OwnedObjectPath = reply.body().deserialize().map_err(error)?;
    for message in incoming {
        let message = message.map_err(error)?;
        let header = message.header();
        if header.message_type() != Type::Signal {
            continue;
        }
        match (header.interface().map(|i| i.as_str()), header.member().map(|m| m.as_str())) {
            (Some("org.freedesktop.portal.Request"), Some("Response")) if header.path().map(|p| p.as_str()) == Some(request.as_str()) => {
                let (code, _): (u32, HashMap<String, OwnedValue>) = message.body().deserialize().map_err(error)?;
                return match code {
                    0 | 1 => Ok(()),
                    _ => Err("the system app chooser couldn't open this file".into()),
                };
            }
            (Some("org.freedesktop.DBus"), Some("NameOwnerChanged")) => {
                if let Ok((name, _, new_owner)) = message.body().deserialize::<(String, String, String)>()
                    && name == PORTAL
                    && new_owner.is_empty()
                {
                    return Err("the desktop portal stopped before answering".into());
                }
            }
            _ => {}
        }
    }
    Err("the portal closed without answering".into())
}

#[cfg(windows)]
fn show_chooser(path: &Path) -> Result<(), String> {
    let root = std::env::var_os("SystemRoot").unwrap_or_else(|| "C:\\Windows".into());
    let chooser = Path::new(&root).join("System32").join("OpenWith.exe");
    std::process::Command::new(chooser).arg(path).spawn().map(|_| ()).map_err(|e| e.to_string())
}

#[cfg(not(any(target_os = "linux", windows)))]
fn show_chooser(_path: &Path) -> Result<(), String> {
    Err("this system has no app chooser Loki Text can use".into())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn openable_accepts_plain_text_and_rtf_and_rejects_unsafe_files() {
        assert!(openable("notes.txt", b"hello world"));
        assert!(openable("table.csv", b"a,b\n1,2\n"));
        assert!(openable("doc.rtf", b"{\\rtf1 hello}"));
        assert!(!openable("sheet.csv", b"ID;PWXL\nE\n"), "SYLK formulas are refused");
        assert!(!openable("fake.txt", b"PK\x03\x04\x00binary"), "NUL bytes are refused");
        assert!(!openable("script.exe", b"MZ"), "executables are refused");
        assert!(!openable("macro.xlsm", b"PK\x03\x04"), "macro-enabled formats are refused");
        assert!(!openable("../escape.txt", b"hello"), "path traversal names are refused");
        assert!(!openable(".hidden.txt", b"hello"), "hidden filenames are refused");
    }

    #[test]
    fn write_copy_writes_into_fresh_private_folder() {
        let root = std::env::temp_dir().join(format!("loki-embedded-test-{}", std::process::id()));
        let _ = std::fs::create_dir_all(&root);
        let p = write_copy(&root, "notes.txt", b"embedded bytes").ok();
        assert!(p.is_some());
        if let Some(path) = p {
            assert_eq!(std::fs::read(&path).ok().as_deref(), Some(&b"embedded bytes"[..]));
            let _ = std::fs::remove_dir_all(path.parent().unwrap_or(&root));
        }
        let _ = std::fs::remove_dir_all(&root);
    }
}
