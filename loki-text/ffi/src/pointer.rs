//! What is under a pointer, for the gestures the engine drives with page positions: the text
//! position and line there, the selection bar, a text box, and the table's border, handle,
//! insert button or selection area. The engine's commands take the positions these return (or
//! the page point itself); the hit-testing lives in the layout, which has no command, so the
//! Kotlin front end asks here before it starts a drag.

use serde_json::{Value, json};
use wordcraft_doc::StoryRef;
use wordcraft_engine::Session;
use wordcraft_engine::cmd::table_mouse::{self, Spot};

/// Page points to look at: a point on a page, or none when a number is missing or not finite.
fn point(v: &Value) -> Option<(usize, f32, f32)> {
    let num = |k: &str| v.get(k).and_then(Value::as_f64).filter(|n| n.is_finite()).map(|n| n as f32);
    let page = usize::try_from(v.get("page").and_then(Value::as_u64)?).ok()?;
    Some((page, num("x")?, num("y")?))
}

/// `loki.changeAt` (#106): `{page, x, y}` → the tracked change under that page point, for the hover tip:
/// `{kind, author, date, dateUtc, when}` (`when` is the time to show: `YYYY-MM-DD HH:MM` in local time, read as the
/// desktop reads it, or empty), `kind` one of `inserted`, `deleted`, `movedTo`, `movedFrom`, `formatted`; or
/// `{kind: null}`. The front end words and formats it. As upstream's tip (`revision_under` in
/// `crates/ui-egui/src/canvas/revision_tip.rs`, change the two together): only changes the page marks count (none while
/// markup is hidden; insertions, deletions and moves while it shows them; formatting while it shows formatting), and
/// the point must be on a character, not beside it: on the changed character itself, or in the text of a paragraph
/// whose own formatting changed when the character has no change of its own. A deletion over an insertion is the
/// deletion.
pub fn change_at(sess: &mut Session, v: &Value) -> Value {
    let none = json!({"kind": null});
    let Some((page, x, y)) = point(v) else { return none };
    if !sess.view.show_markup {
        return none;
    }
    let l = sess.layout();
    let story = pointer_story(sess, &l, page, x, y);
    let Some(pos) = l.hit(page, x, y, story) else { return none };
    let (doc, markup) = (&sess.doc, &sess.prefs.markup);
    let Some(para) = doc.para_at(&pos) else { return none };
    let para_change = para.props.fmt_change.as_ref().filter(|_| markup.formatting).map(|c| (c.rev, "formatted"));
    let at = wordcraft_geom::Point::new(x, y);
    let is_move = |i: u32| doc.move_name(Some(i)).is_some();
    // The caret position falls between characters: the one under the point is on either side of it.
    let found =
        [(pos.off, para.next_boundary(pos.off)), (para.prev_boundary(pos.off), pos.off)].into_iter().filter(|(a, b)| a < b).find_map(|(a, b)| {
            let props = para.props_of_char(a);
            let mark = if markup.insertions_deletions {
                props
                    .del
                    .map(|i| (i, if is_move(i) { "movedFrom" } else { "deleted" }))
                    .or(props.ins.map(|i| (i, if is_move(i) { "movedTo" } else { "inserted" })))
            } else {
                None
            };
            let (rev, kind) = mark.or(props.fmt_change.as_ref().filter(|_| markup.formatting).map(|c| (c.rev, "formatted"))).or(para_change)?;
            let rev = doc.revisions.get(usize::try_from(rev).ok()?)?;
            let (from, to) = (wordcraft_doc::Pos { off: a, ..pos.clone() }, wordcraft_doc::Pos { off: b, ..pos.clone() });
            let hit = l.selection_rects(doc, &from, &to, page).into_iter().any(|(pi, r)| pi == page && r.contains(at));
            hit.then(|| json!({"kind": kind, "author": rev.author, "date": rev.date, "dateUtc": rev.date_utc, "when": crate::local_time::revision_time(rev)}))
        });
    found.unwrap_or(none)
}

/// The story under a page point, as a click there takes it: a note or text box over the body, a text box in the header
/// or footer being edited, else the caret's story. As upstream's `pointer_story` (`crates/ui-egui/src/canvas/input.rs`).
fn pointer_story(sess: &Session, l: &wordcraft_layout::DocLayout, page: usize, x: f32, y: f32) -> StoryRef {
    use wordcraft_doc::PartKind;
    let story = sess.sel.focus.story;
    let kind = |s: StoryRef| match s {
        StoryRef::Part(id) => sess.doc.parts.get(&id).map(|p| p.kind),
        StoryRef::Body => None,
    };
    let is_note = |s| matches!(kind(s), Some(PartKind::Footnote | PartKind::Endnote));
    let is_box = |s| kind(s) == Some(PartKind::TextBox);
    // With the caret in a text box, the story the box sits in.
    let host = match story {
        StoryRef::Part(id) if is_box(story) => l.text_box_story(id, sess.page_hint).unwrap_or(StoryRef::Body),
        _ => story,
    };
    let in_hf = matches!(kind(host), Some(PartKind::Header | PartKind::Footer));
    let hf_box = if in_hf { l.header_footer_text_box_at(page, x, y).map(StoryRef::Part) } else { None };
    match (hf_box, l.story_at(page, x, y)) {
        (Some(b), _) => b,
        (None, Some(s)) if is_note(s) => s,
        (None, Some(s)) if is_box(s) && !in_hf => s,
        (None, Some(StoryRef::Body)) if is_note(story) => StoryRef::Body,
        _ if is_box(story) => host,
        _ => story,
    }
}

/// `loki.hit`: `{page, x, y, story?}` → `{pos, line, bar, textBox}` (each a position or null):
/// the nearest text position (in `story`, default the caret's), the body line level with `y`,
/// the line whose selection bar holds the point, and the text box under it.
pub fn hit(sess: &mut Session, v: &Value) -> Value {
    let Some((page, x, y)) = point(v) else { return json!({"pos": null, "line": null, "bar": null, "textBox": null}) };
    let story = v.get("story").and_then(|s| serde_json::from_value::<StoryRef>(s.clone()).ok()).unwrap_or(sess.sel.focus.story);
    let l = sess.layout();
    let text_box =
        l.find_object(page, |o| o.page == page && o.text_box.is_some() && o.rect.contains(wordcraft_geom::Point::new(x, y))).map(|o| o.pos());
    json!({
        "pos": l.hit(page, x, y, story),
        "line": l.body_line_at(page, y),
        "bar": l.selection_bar_at(page, x, y),
        "textBox": text_box,
    })
}

/// `loki.tableSpot`: `{page, x, y, reach?}` → what a press there grabs in a table of the caret's
/// story: `{kind: "resize"}` on a column or row border or the resize handle (`table.resizeDrag`,
/// `table.fitColumn`), else `"handle"` (the move handle; `movable` says whether a drag moves
/// it), `"insertRow"`, `"insertColumn"`, `"column"`, `"row"`, `"cell"` (selection areas), or
/// `{kind: null}`.
pub fn table_spot(sess: &mut Session, v: &Value) -> Value {
    let none = json!({"kind": null});
    let Some((page, x, y)) = point(v) else { return none };
    let reach = v.get("reach").and_then(Value::as_f64).filter(|n| n.is_finite()).map_or(3.0, |n| n as f32);
    let story = sess.sel.focus.story;
    let l = sess.layout();
    let doc = &sess.doc;
    if wordcraft_engine::cmd::table_resize::resize_target(&l, doc, page, x, y, reach).is_some() {
        return json!({"kind": "resize"});
    }
    let Some(t) = table_mouse::target_at(&l, doc, story, page, x, y, reach) else { return none };
    let kind = match t.spot {
        Spot::Handle => "handle",
        Spot::InsertRow(_) => "insertRow",
        Spot::InsertColumn(_) => "insertColumn",
        Spot::Column(_) => "column",
        Spot::Row(_) => "row",
        Spot::Cell(..) => "cell",
    };
    json!({"kind": kind, "movable": table_mouse::movable(&t.geom)})
}
