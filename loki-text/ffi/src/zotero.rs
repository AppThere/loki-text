//! Zotero for this front end, as the egui app does it (`crates/ui-egui/src/zotero.rs`, `docs/zotero.md`).
//!
//! `engine.execute` takes `ui.zotero.<command>` (the six of [`Command`]), `ui.zotero.status`, and
//! `ui.zotero.answer {"button": n}`. A command runs on a background thread that holds the socket to
//! Zotero. A session isn't thread-safe, so each call Zotero makes waits there until the app asks for
//! it with `loki.zoteroPoll`, which answers it on the caller's thread. A question from Zotero
//! (`Document_displayAlert`) is held, and reported by the poll, until it is answered.

use std::sync::mpsc::{Receiver, Sender, TryRecvError, channel};
use std::time::{Duration, Instant};

use serde_json::{Value, json};
use wordcraft_engine::Session;
use wordcraft_zotero::{Bridge, Call, Command, Host, Outcome};

/// The ids this module answers.
pub(crate) const PREFIX: &str = "ui.zotero.";

/// `engine.commands`' entries for the six commands, in the desktop's Citations tab groups.
pub(crate) fn command_list() -> impl Iterator<Item = Value> {
    Command::ALL.into_iter().map(|command| {
        let (label, group) = match command {
            Command::AddEditCitation => ("Add/Edit Citation", "Citations"),
            Command::AddNote => ("Add Note", "Citations"),
            Command::AddEditBibliography => ("Add/Edit Bibliography", "Bibliography"),
            Command::Refresh => ("Refresh", "Document"),
            Command::SetDocPrefs => ("Document Preferences", "Document"),
            Command::RemoveCodes => ("Unlink Citations", "Document"),
        };
        json!({
            "id": format!("{PREFIX}{}", command.wire_name()),
            "label": label,
            "location": format!("Citations › {group}"),
            "mutates": true,
            "params": "{}",
        })
    })
}

/// Why Zotero's commands can't run on `os` (as `std::env::consts::OS` names it), if they can't: Zotero's
/// desktop app is what does the work, and there is none for phones and tablets.
pub(crate) fn unavailable(os: &str) -> Option<&'static str> {
    matches!(os, "android" | "ios").then_some("No Zotero on this device. Cite with Loki Text on a computer.")
}

/// Zotero sends its next call only once the last is answered, so a poll waits this long for it: a refresh of
/// many citations then doesn't take a poll for every call.
const NEXT_CALL: Duration = Duration::from_millis(5);
/// The longest one poll goes on answering, so the app's other work isn't held up.
const POLL_BUDGET: Duration = Duration::from_millis(50);

type Reply = Sender<Result<Value, String>>;

/// A question Zotero is waiting on. `buttons` is Zotero's kind: OK, OK/Cancel, Yes/No, Yes/No/Cancel (0–3).
struct Question {
    text: String,
    buttons: i64,
    reply: Reply,
}

/// The command in flight.
struct Running {
    command: Command,
    calls: Receiver<(Call, Reply)>,
    done: Receiver<Result<Outcome, String>>,
    /// The document the command started in; its calls are refused once another is open.
    document: u64,
    question: Option<Question>,
}

/// A session's Zotero connection.
#[derive(Default)]
pub(crate) struct ZoteroLink {
    bridge: Bridge,
    running: Option<Running>,
    /// How the last command ended.
    last: Option<Value>,
}

impl ZoteroLink {
    /// Gives up the command in flight: its thread's next call is refused, and another command can start.
    pub(crate) fn abort(&mut self) {
        self.running = None;
        self.bridge = Bridge::default();
    }
}

/// Collects what the bridge asks of the window.
#[derive(Default)]
struct PollHost {
    activate: bool,
}

impl Host for PollHost {
    fn alert(&mut self, text: &str, _icon: i64, _buttons: i64) -> i64 {
        // Questions are taken before the bridge sees them; this answers like Cancel.
        eprintln!("Zotero question not shown: {text:?}");
        0
    }
    fn activate(&mut self) {
        self.activate = true;
    }
}

/// `engine.execute` of `ui.zotero.<name>`.
pub(crate) fn command(link: &mut ZoteroLink, session: &Session, name: &str, params: &Value) -> Result<Value, String> {
    match name {
        "status" => Ok(status(link)),
        "answer" => answer(link, params),
        _ => {
            let Some(command) = Command::from_name(name) else {
                let names: Vec<&str> = Command::ALL.iter().map(|c| c.wire_name()).collect();
                return Err(format!("unknown Zotero command `{name}`; use one of {}", names.join(", ")));
            };
            start(link, session, command, params)
        }
    }
}

fn status(link: &ZoteroLink) -> Value {
    let running = link.running.as_ref();
    json!({
        "busy": running.map(|r| r.command.wire_name()),
        "waitingForAnswer": running.and_then(|r| r.question.as_ref()).map(|q| q.text.as_str()),
        "last": link.last,
    })
}

fn start(link: &mut ZoteroLink, session: &Session, command: Command, params: &Value) -> Result<Value, String> {
    if let Some(why) = unavailable(std::env::consts::OS) {
        return Err(why.into());
    }
    if let Some(r) = &link.running {
        return Err(format!("Zotero is still working on {}; finish in Zotero's window first", r.command.wire_name()));
    }
    let mut options = wordcraft_zotero::client::Options::default();
    if let Some(port) = params.get("port").filter(|p| !p.is_null()) {
        let port = port.as_u64().and_then(|p| u16::try_from(p).ok()).ok_or("`port` must be a port number")?;
        options.addr.set_port(port);
    }
    let (call_tx, calls) = channel::<(Call, Reply)>();
    let (done_tx, done) = channel();
    std::thread::Builder::new()
        .name("zotero".into())
        .spawn(move || {
            // A closed session drops the receivers: the call is refused and the command ends.
            let closed = || "Loki Text closed the document".to_string();
            let result = wordcraft_zotero::client::run_command(&options, command, &mut |call| {
                let (reply, answered) = channel();
                call_tx.send((call.clone(), reply)).map_err(|_| closed())?;
                answered.recv().map_err(|_| closed())?
            });
            // Nobody is left to tell when the session has closed.
            let _ = done_tx.send(result.map_err(|e| e.to_string()));
        })
        .map_err(|e| format!("couldn't start talking to Zotero: {e}"))?;
    link.running = Some(Running { command, calls, done, document: session.document_id(), question: None });
    Ok(json!({"started": command.wire_name()}))
}

fn answer(link: &mut ZoteroLink, params: &Value) -> Result<Value, String> {
    let button = params
        .get("button")
        .and_then(Value::as_i64)
        .ok_or("give `button`: Zotero's number for it (OK/Yes 1, No/Cancel 0; with Yes/No/Cancel: Yes 2, No 1, Cancel 0)")?;
    let nothing = "Zotero isn't asking anything";
    let running = link.running.as_mut().ok_or(nothing)?;
    let question = running.question.take().ok_or(nothing)?;
    let max = if question.buttons == 3 { 2 } else { 1 };
    if !(0..=max).contains(&button) {
        let error = format!("button must be 0–{max} for this question: {}", question.text);
        running.question = Some(question);
        return Err(error);
    }
    // The thread has gone only if the command already failed, which the next poll reports.
    let _ = question.reply.send(Ok(json!(button)));
    Ok(json!({"answered": button}))
}

/// `loki.zoteroPoll`: answers the calls Zotero is waiting on, and reports
/// `{busy, question, changed, activate, ended}`. `ended` is given once, by the poll that sees the end.
pub(crate) fn poll(link: &mut ZoteroLink, session: &mut Session) -> Value {
    let mut changed = false;
    let mut host = PollHost::default();
    let mut ended = None;
    if let Some(running) = link.running.as_mut() {
        let started = Instant::now();
        // One question at a time: Zotero sends nothing else while it waits for the answer.
        let mut next = if running.question.is_none() { running.calls.try_recv().ok() } else { None };
        while let Some((call, reply)) = next.take() {
            if session.document_id() != running.document {
                // New or Open replaced the document: the command's edits must not land in the new one.
                let _ = reply.send(Err("Loki Text replaced the document this command started in".into()));
            } else if call.method == "Document_displayAlert" {
                let text = call.args.get(1).and_then(Value::as_str).unwrap_or("").to_string();
                let buttons = call.args.get(3).and_then(Value::as_i64).unwrap_or(0);
                running.question = Some(Question { text, buttons, reply });
                break;
            } else {
                let rev = session.rev();
                let result = link.bridge.handle(session, &mut host, &call);
                // These two move the selection without editing.
                changed |= session.rev() != rev || matches!(call.method.as_str(), "Field_select" | "Document_complete");
                let _ = reply.send(result);
            }
            if started.elapsed() < POLL_BUDGET {
                next = running.calls.recv_timeout(NEXT_CALL).ok();
            }
        }
        let result = match running.done.try_recv() {
            Ok(result) => Some(result),
            Err(TryRecvError::Empty) => None,
            Err(TryRecvError::Disconnected) => Some(Err("the connection to Zotero stopped unexpectedly".into())),
        };
        if let Some(result) = result {
            let name = running.command.wire_name();
            let report = match result {
                Ok(o) => json!({"command": name, "completed": o.completed, "calls": o.calls, "errors": o.errors}),
                Err(e) => json!({"command": name, "error": e}),
            };
            link.last = Some(report.clone());
            ended = Some(report);
            link.running = None;
        }
    }
    let running = link.running.as_ref();
    let question = running.and_then(|r| r.question.as_ref()).map(|q| json!({"text": q.text, "buttons": q.buttons}));
    json!({
        "busy": running.map(|r| r.command.wire_name()),
        "question": question,
        "changed": changed,
        "activate": host.activate,
        "ended": ended,
    })
}
