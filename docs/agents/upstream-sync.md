# Syncing upstream WordCraft

`upstream` is storytold/wordcraft. A sync merges `upstream/main` on a `sync-upstream-YYYY-MM-DD` branch from `main`,
and reaches `main` through a PR on AppThere/loki-text, merged with a merge commit: squashing or rebasing loses the
upstream history, and the next sync conflicts.

## Keep the fork's changes

A merge with no conflicts can still undo these. Check each against `git diff main` before committing.

- **Community and branding:** the Discord button and its tests stay removed, and so do the ArtCraft links and team
  wording on the About screens. Links there point to this repository. Search the added lines for `discord` and
  `artcraft`.
- **Engine recovery:** `Session::recovery_copy_now` (`crates/engine/src/recovery.rs`, for Loki Text on Android), and
  `discard_recovery_copy` marking a document's changes given up even before its first copy.
- **README:** keep this fork's. Leave out upstream's roadmap, downloads, app list and Discord invitation.
- **Workflows:** read every new or changed file in `.github/workflows/`. A job that publishes, signs, notifies an
  outside service or takes a secret runs only in upstream: `if: github.repository == 'storytold/wordcraft'`.
  Say in the PR when upstream changes what a workflow trusts, such as an action moving from a commit to a branch.
  `loki-text.yml` is the fork's own.
  Take upstream's action refs as they are in every workflow that `actions.lock` lists: GitHub doesn't start one whose
  refs differ from the lock, even when both name the same commit.

## Bring Loki Text up to date

From `loki-text/`:

- **Patches:** copy each changed line of the root `Cargo.toml`'s `[patch.crates-io]` that `loki-text/Cargo.toml`
  repeats. `cargo metadata --format-version 1 >/dev/null` then updates `Cargo.lock`.
- **Command list:** `LOKI_UPDATE_FIXTURES=1 cargo test -p loki-ffi kotlin_command_fixture` rewrites
  `engine-commands.json`.
- **Tests:** run both commands under *Test* in `loki-text/README.md`.

List what you changed for the fork in the merge commit's message.
