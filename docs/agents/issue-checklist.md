# Issue checklist

The steps from `AGENTS.md` that are due at a set moment. The rule numbers are its own; read a rule there for the
detail. The standards are at `https://github.com/storytold/craft-contrib/blob/main/standards/<name>.md`.

## Before writing code

- [ ] Search open and closed issues and PRs, and recent commits on `main` in the files involved, for the same work (rule 5).
- [ ] Read `claims.md`, check that no one else has a live claim, and claim the issue in a comment (rule 6).
- [ ] For a UI change, read `accessibility.md` (rule 21).

## Before committing

- [ ] Write `Fixes #N` (in a commit or the PR) only once every "Done when" item of the issue holds, a device try
  included; until then, `Part of #N` and what is left. GitHub closes an issue from a commit message on `main` too.

## Before opening the PR

- [ ] Look at `main`'s latest runs: `gh run list --workflow "Loki Text" --branch main --limit 5`. A failure there
  that the PR then shows is `main`'s: link its run in the PR (rule 36).
- [ ] Repeat the search for the same work (rules 5 and 34).
- [ ] Read `pull-requests.md` before writing the description (rule 34).
- [ ] Say which checks ran and which did not (rule 33), and why you departed from any SHOULD.
