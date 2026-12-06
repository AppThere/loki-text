# Feature naming

WordCraft uses **Diagram**, **Diagram Design**, **Diagram Styles**, and **Decorative Text** for its own creation and editing features. Existing command IDs, public Rust type names and file-format mappings remain unchanged.

## Stable identities

The saved/control-channel contextual tab key `SmartArt Design` remains stable. Display-time localization maps that key to Diagram Design; dispatch and saved ribbon layouts do not depend on the new visible name. `insert.smartArt`, `smartArt.*`, `insert.wordArt`, `wordArt.*`, dialog IDs and icon IDs remain stable.

OOXML diagram/WordArt mappings, existing document-owned names and attribution are untouched. This is a naming change, not a legal determination.

## Translation dependency and readiness

WordCraft embeds shared catalogs from craft-i18n at `craft-i18n.rev`. The companion catalog PR must merge, then this pin must be advanced to its upstream commit before this app draft is marked ready. Until then, newly renamed labels can fall back to English. Do not merge the app change first.

The companion includes localized feature labels for every offered non-English language. Native-speaker review, the normal engine/UI/OOXML tests, visual ribbon/dialog checks and full CI remain required.

## Regression guards

`crates/ui-egui/tests/display_names.rs` scans production UI and engine command
strings for the former feature labels, while retaining the exact saved tab identity
and its command locations. It does not ban public Rust types, command IDs, document
content or the external-format parity catalog. The companion catalog regression
checks all renamed translations and pins the 17 shared GridCraft language/script
variants. Missing translations continue to fall back to English.

## Loki Text: Export a Copy

2026-12-06, #102. Loki Text's File menu names the command that writes the document in another format, leaving it its
own file, **Export a Copy**: ordinary descriptive words (export, copy), in the family of the menu's existing "Export
PDF" and "Export Page as PNG". It avoids Microsoft Office's label for the same feature, "Save a Copy". The register
searches of naming.md rule 4 (USPTO, EUIPO or TMview, WIPO) were not run, and no three unrelated products were
recorded; the pull request asks a Craft owner to confirm the name (rule 5). The format choices name file formats
("Word document", "OpenDocument text", "Rich Text Format"), which naming.md rule 3 allows.
