//! `loki.pluralTable`: which `@plural` form each count takes in a language.

use serde_json::{Value, json};

use super::{call, loki_session_free, loki_session_new};

fn table(lang: &str) -> Value {
    let s = loki_session_new();
    let r = call(s, "loki.pluralTable", Some(&json!({"lang": lang}).to_string()));
    assert_eq!(r["ok"], true, "{r}");
    // SAFETY: from `loki_session_new`, freed once.
    unsafe { loki_session_free(s) };
    r["result"].clone()
}

/// The form of `n` as the app reads the table: the table's own entry, and past its end the one for the same last two
/// digits in its second hundred.
fn form(table: &Value, n: u64) -> u64 {
    let i = if n < 200 { n } else { 100 + n % 100 };
    table[usize::try_from(i).unwrap()].as_u64().unwrap()
}

#[test]
fn russian_tells_one_few_and_many_apart() {
    let ru = table("ru");
    let (one, few, many) = (form(&ru, 1), form(&ru, 2), form(&ru, 5));
    assert!(one != few && few != many && one != many, "{one} {few} {many}");
    assert_eq!(form(&ru, 21), one);
    assert_eq!(form(&ru, 11), many);
    assert_eq!(form(&ru, 1_000_002), few);
}

#[test]
fn a_language_without_plural_rules_has_no_table() {
    assert!(table("xx").is_null());
    assert!(table("").is_null());
}

/// The app's shortcut past 199 must agree with craft-i18n, in every language craft-i18n has catalogs for.
#[test]
fn the_table_answers_for_large_counts_as_craft_i18n_does() {
    let languages = "ar az bg bn bs ca ckb cs da de dv el es et fa fi fr gl he hi hr hu id it ja ka kk ko lo lt lv nb nl pl pt-br ro ru sk sl sq sr \
                     sr-latn sv ta te th tr uk ur vi zh-hans zh-hant";
    for lang in languages.split_whitespace() {
        let t = table(lang);
        assert!(!t.is_null(), "{lang}");
        let large: Vec<u64> = (200..1500).chain([10_000, 10_001, 100_002, 999_999, 1_000_000, 1_000_001, 2_000_000, 1_234_567]).collect();
        let theirs = crate::plurals::forms_of(lang, &large).unwrap();
        for (n, their) in large.iter().zip(theirs) {
            assert_eq!(form(&t, *n), their as u64, "{lang} {n}");
        }
    }
}
