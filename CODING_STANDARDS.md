# Coding standards

Rules for reviewing this fork's changes, beyond `AGENTS.md`. They need judgement, so no check enforces them.

## Loki Text

- **Commands in a session with no UI.** Some engine commands only ask the UI to act, and report success: `file.close`
  leaves the document open, where `file.closeDocument` closes it. In a session the app makes for background work
  (such as drawing template pictures), each command must do its work in the engine, or the code must handle the
  request it leaves in `uiRequests`. Check a command's `run` in `crates/engine/src/cmd/`.
