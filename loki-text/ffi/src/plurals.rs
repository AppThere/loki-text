//! Which `@plural` form a count takes, by the rules `craft-i18n` (craft-libs) gives each language, so the app
//! words counts as the desktop does without rules of its own.

use serde_json::{Value, json};

/// The counts [`table`] answers directly; the app reads a larger one at `100 + n % 100`, since the rules for whole
/// numbers go by the last two digits from there on.
const COUNTS: u64 = 200;

/// For each of `counts`, which of `lang`'s forms it takes; `None` for a language without plural rules.
pub(crate) fn forms_of(lang: &str, counts: &[u64]) -> Option<Vec<usize>> {
    // craft-i18n doesn't say which form a count takes, only words it: so a catalog whose every form is its number.
    let forms: Vec<String> = (0..craft::i18n::plural_forms(lang)).map(|i| format!("{i}:{{n}}")).collect();
    let catalog = format!("@plural\t{{n}}a|{{n}}b\t{}\n", forms.join("|"));
    let (i18n, problems) = craft::i18n::I18n::from_owned([(lang.to_string(), catalog, String::new())], &[lang]);
    // The one problem such a catalog can have is a language craft-i18n has no rules for.
    if !problems.is_empty() {
        return None;
    }
    let id = i18n.from_code(lang)?;
    counts.iter().map(|n| i18n.trn(id, *n, "{n}a", "{n}b").split(':').next()?.parse().ok()).collect()
}

/// `loki.pluralTable {"lang"}`: the form each count from 0 to 199 takes, or null for a language without rules.
pub(crate) fn table(params: &Value) -> Value {
    let lang = params.get("lang").and_then(Value::as_str).unwrap_or("");
    json!(forms_of(lang, &(0..COUNTS).collect::<Vec<_>>()))
}
