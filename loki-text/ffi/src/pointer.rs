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
    let is_move = |i: u32| doc.move_name(Some(i)).is_some();
    let found = on_char_under(doc, &l, (page, x, y), &pos, |a| {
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
        Some(json!({"kind": kind, "author": rev.author, "date": rev.date, "dateUtc": rev.date_utc, "when": crate::local_time::revision_time(rev)}))
    });
    found.unwrap_or(none)
}

/// `loki.linkAt` (#276): `{page, x, y}` → where the hyperlink under that page point leads, for Ctrl+click:
/// `{kind: "bookmark", to: name}` for a place in this document, `{kind: "url", to}` for a web or email address, as the
/// system may be given it; `"invalid"` for one of those that isn't well formed, `"refused"` for any other scheme (a
/// document can't start a program or open a file); or `{kind: null}`. As upstream's `link_at` and `follow_link`
/// (`canvas/input.rs` and `canvas/links.rs` in `crates/ui-egui/src`, and `objects.rs` there; change them together): the link of a picture, shape or text box comes before its
/// text's, and one in the text counts only on the linked character itself.
pub fn link_at(sess: &mut Session, v: &Value) -> Value {
    let Some((page, x, y)) = point(v) else { return json!({"kind": null}) };
    let l = sess.layout();
    let Some(link) = object_link(sess, &l, page, x, y).or_else(|| text_link(sess, &l, page, x, y)) else {
        return json!({"kind": null});
    };
    if let Some(name) = link.strip_prefix('#') {
        return json!({"kind": "bookmark", "to": name});
    }
    match wordcraft_doc::link::followable_url(&link) {
        Some(url) => json!({"kind": "url", "to": url}),
        None if wordcraft_doc::link::has_followable_scheme(&link) => json!({"kind": "invalid"}),
        None => json!({"kind": "refused"}),
    }
}

/// The link of the picture, shape or text box under a page point, its text included.
fn object_link(sess: &Session, l: &wordcraft_layout::DocLayout, page: usize, x: f32, y: f32) -> Option<String> {
    /// How near a thin shape or a text box's border counts as on it, in points, as `select.objectAt` takes it.
    const EDGE: f32 = 5.0;
    let boxed = || match l.story_at(page, x, y)? {
        StoryRef::Part(id) => l.text_box(id, page),
        StoryRef::Body => None,
    };
    let pos = l.object_at_in(page, x, y, EDGE, host_story(sess, l)).or_else(boxed)?.pos();
    sess.doc.para_at(&pos)?.props_of_char(pos.off).link.clone().filter(|link| !link.is_empty())
}

/// The link of the character under a page point: its own, or the one a cross-reference field makes (`REF name \h`).
fn text_link(sess: &Session, l: &wordcraft_layout::DocLayout, page: usize, x: f32, y: f32) -> Option<String> {
    let doc = &sess.doc;
    let pos = l.hit(page, x, y, pointer_story(sess, l, page, x, y))?;
    let para = doc.para_at(&pos)?;
    on_char_under(doc, l, (page, x, y), &pos, |off| {
        para.props_of_char(off).link.clone().filter(|link| !link.is_empty()).or_else(|| field_link(para.object_at(off)?))
    })
}

/// What `read` finds on the character under a page point, given its offset; `pos` is the caret position the point hits.
/// That falls between characters, so the one under the point is on either side of it. None when the point is beside the
/// character rather than on it.
fn on_char_under<T>(
    doc: &wordcraft_doc::Document,
    l: &wordcraft_layout::DocLayout,
    (page, x, y): (usize, f32, f32),
    pos: &wordcraft_doc::Pos,
    read: impl Fn(usize) -> Option<T>,
) -> Option<T> {
    let para = doc.para_at(pos)?;
    let at = wordcraft_geom::Point::new(x, y);
    [(pos.off, para.next_boundary(pos.off)), (para.prev_boundary(pos.off), pos.off)].into_iter().filter(|(a, b)| a < b).find_map(|(a, b)| {
        let found = read(a)?;
        let (from, to) = (wordcraft_doc::Pos { off: a, ..pos.clone() }, wordcraft_doc::Pos { off: b, ..pos.clone() });
        l.selection_rects(doc, &from, &to, page).into_iter().any(|(pi, r)| pi == page && r.contains(at)).then_some(found)
    })
}

/// The bookmark a cross-reference field leads to, as `#name`; without `\h` its result is plain text.
fn field_link(obj: &wordcraft_doc::InlineObject) -> Option<String> {
    let wordcraft_doc::InlineObject::Field { instr, .. } = obj else { return None };
    let code = wordcraft_engine::cmd::references::FieldCode::parse(instr);
    let name = code.args.first().filter(|n| !n.is_empty())?;
    (matches!(code.name.as_str(), "REF" | "PAGEREF") && code.has('h')).then(|| format!("#{name}"))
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
    let host = host_story(sess, l);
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

/// The caret's story, or with the caret in a text box, the story the box sits in.
fn host_story(sess: &Session, l: &wordcraft_layout::DocLayout) -> StoryRef {
    let story = sess.sel.focus.story;
    match story {
        StoryRef::Part(id) if sess.doc.parts.get(&id).is_some_and(|p| p.kind == wordcraft_doc::PartKind::TextBox) => {
            l.text_box_story(id, sess.page_hint).unwrap_or(StoryRef::Body)
        }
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
