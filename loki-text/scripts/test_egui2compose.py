#!/usr/bin/env python3
"""Tests for egui2compose.py: `python3 scripts/test_egui2compose.py`.

The source reader is measured against the one engine whose true command list is in this
repository: WordCraft's own (`app/src/jvmTest/resources/engine-commands.json`, which
`cargo test -p loki-ffi` keeps in step with the engine).
"""
import json
import re
import os
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import egui2compose as e  # noqa: E402

REPO = os.path.abspath(os.path.join(HERE, "..", ".."))
FIXTURE = os.path.join(HERE, "..", "app", "src", "jvmTest", "resources", "engine-commands.json")


class Lexing(unittest.TestCase):
    def test_strings_raw_strings_and_escapes(self):
        self.assertEqual(e.string_value('"a\\"b\\n"'), 'a"b\n')
        self.assertEqual(e.string_value('r#"{"k": "v"}"#'), '{"k": "v"}')
        self.assertEqual(e.string_value('"\\u{2026}"'), "…")
        self.assertEqual(e.string_value('"one \\\n      two"'), "one two")
        self.assertIsNone(e.string_value('"a" + "b"'))
        self.assertIsNone(e.string_value("name"))
        self.assertEqual(e.first_string('t("Label")'), "Label")
        self.assertEqual(e.string_list('&["File", "New"]'), ["File", "New"])
        self.assertIsNone(e.string_list("&[A, B]"))

    def test_comments_go_and_strings_stay(self):
        src = 'a // "x.y", "Not Code"\nb /* "p.q" */ c "kept // here"'
        out = e.blank_comments(src)
        self.assertEqual(len(out), len(src))
        self.assertNotIn("Not Code", out)
        self.assertNotIn("p.q", out)
        self.assertIn("kept // here", out)

    def test_arguments_split_only_at_the_top_level(self):
        self.assertEqual(e.split_args('"a, b", [1, 2], f(x, y), |s, p| g(s, p)'), ['"a, b"', "[1, 2]", "f(x, y)", "|s", "p| g(s, p)"])
        self.assertEqual(e.split_args('"{\\"k\\": 1}", \'}\', x'), ['"{\\"k\\": 1}"', "'}'", "x"])

    def test_test_modules_are_dropped(self):
        src = 'fn a() {}\n#[cfg(test)]\nmod tests { fn t() { cmd!("x.y", "Fake", [], None, "{}", a, b); } }\nfn b() {}'
        out = e.drop_test_modules(src)
        self.assertNotIn("Fake", out)
        self.assertIn("fn b()", out)

    def test_hostile_source_never_raises(self):
        for junk in ["", '"', 'r#"', "(((", "CommandSpec {", 'cmd!("a.b", "L"', "/* /* */", "'", "fn f(", "\x00\x00", 'CommandSpec::new("a", "B").params(']:
            e.blank_comments(junk)
            e.drop_test_modules(junk)
            e.split_args(junk)
            e.const_tables(junk)
            e.scan_function_widgets(junk, set())


class Declarations(unittest.TestCase):
    def scan(self, files: dict) -> dict:
        with tempfile.TemporaryDirectory() as d:
            for name, text in files.items():
                p = os.path.join(d, name)
                os.makedirs(os.path.dirname(p), exist_ok=True)
                with open(p, "w", encoding="utf-8") as f:
                    f.write(text)
            return {c["id"]: c for c in e.scan_commands(d, [])}

    def test_the_forms_the_craft_engines_use(self):
        got = self.scan({
            "cmd.rs": '''
                pub struct CommandSpec { pub id: &'static str }
                macro_rules! cmd { ($id:literal, $label:literal, [$($m:literal),*], $sc:expr, $p:literal, $en:expr, $run:expr) => { CommandSpec { id: $id, label: $label } }; }
                macro_rules! toggle { ($id:literal, $label:literal, [$($m:literal),*], $sc:expr, $f:ident) => { cmd!(noundo $id, $label, [$($m),*], $sc, "{value?: bool}", always, f) }; }
                const ALIGN: &[&str] = &["Object", "Align"];
                fn spec(id: &'static str, label: &'static str, menu: &'static [&'static str]) -> CommandSpec { todo() }
                const fn row(key: &'static str, label: &'static str) -> Row { todo() }
                fn all() -> Vec<CommandSpec> { vec![
                    cmd!("edit.copy", "Copy", ["Edit"], Some("Cmd+C"), "{}", has_doc, copy),
                    cmd!(query "doc.info", "Document Info", [], None, "{} → {pages}", always, info),
                    toggle!("view.grid", "Show Grid", ["View"], Some("Cmd+'"), grid),
                    spec("object.alignLeft", "Align Left", ALIGN),
                    CommandSpec { id: "file.open", label: "Open…", menu: &["File"], shortcut: Some("Cmd+O"), params: r#"{"path":str}"#, enabled: always, run: open, journal: false },
                    CommandSpec::new("layout.margins", "Margins", "Layout › Page Setup", run).params(r#"{"value": "normal|narrow"}"#,).key(mac_or("Cmd+M", "Ctrl+M")).pure(),
                    row("general.language", "Language"),
                ] }
                fn test_like() { run(&mut s, "edit.copy", json!({})); attrs("style.create", "para", p); }
            ''',
            "tests.rs": 'fn t() { cmd!("fake.one", "Fake", [], None, "{}", a, b); }',
        })
        self.assertEqual(sorted(got), ["doc.info", "edit.copy", "file.open", "layout.margins", "object.alignLeft", "view.grid"])
        self.assertEqual(got["edit.copy"]["menu"], ["Edit"])
        self.assertEqual(got["edit.copy"]["shortcut"], "Cmd+C")
        self.assertFalse(got["doc.info"]["mutates"])
        self.assertEqual(got["object.alignLeft"]["menu"], ["Object", "Align"])   # a constant, resolved
        self.assertEqual(got["file.open"]["params"], '{"path":str}')
        self.assertFalse(got["file.open"]["mutates"])
        self.assertEqual(got["layout.margins"]["menu"], ["Layout", "Page Setup"])
        self.assertEqual(got["layout.margins"]["shortcut"], "Ctrl+M")            # not the Mac's
        self.assertFalse(got["layout.margins"]["mutates"])
        # A macro's own body is not expanded: the toggle's params are not known, and say so.
        self.assertFalse(got["view.grid"]["paramsKnown"])

    def test_an_engine_with_its_own_command_type_and_menu_paths(self):
        # LoopCraft: a `Command` struct, a `cmd` helper whose parameters say what each argument is,
        # menus as one path with slashes, params docs without braces, and constants from other modules.
        got = self.scan({
            "commands.rs": '''
                use crate::package::{EXPORT_PARAMS, Format};
                pub struct Command { pub id: &'static str, pub label: &'static str, pub menu: &'static str, pub shortcut: &'static str,
                    pub params: &'static str, pub history: bool, pub run: fn(&mut Session, &Value) -> Result<Value> }
                pub(crate) const fn cmd(id: &'static str, label: &'static str, menu: &'static str, shortcut: &'static str,
                    params: &'static str, run: fn(&mut Session, &Value) -> Result<Value>) -> Command {
                    Command { id, label, menu, shortcut, params, history: true, run }
                }
                pub(crate) const fn no_history(mut c: Command) -> Command { c.history = false; c }
                pub const CORE: &[Command] = &[
                    no_history(cmd("file.open", "Open…", "File/Open…", "Ctrl+O", "path", file_open)),
                    cmd("file.export", "WAV file…", "File/Export/WAV file…", "Ctrl+R", EXPORT_PARAMS, |s, p| export(s, p, Format::Wav)),
                    cmd("file.importMidi", "MIDI file…", "File/Import/MIDI file…", "", midiio::IMPORT_PARAMS, import_midi),
                ];
            ''',
            "package.rs": 'pub(crate) const EXPORT_PARAMS: &str = "path, format? (wav|flac)";',
            "midiio.rs": 'pub(crate) const IMPORT_PARAMS: &str = "path, mode?";\npub(crate) const EXPORT_PARAMS: &str = "path, what?";',
            "patterns.rs": '''
                const LABEL: &str = "Delete unused";
                pub const COMMANDS: &[Command] = &[cmd("pattern.removeUnused", LABEL, "Patterns/Delete unused", "", "", remove_unused)];
            ''',
        })
        self.assertEqual(sorted(got), ["file.export", "file.importMidi", "file.open", "pattern.removeUnused"])
        self.assertEqual(got["file.open"]["menu"], ["File", "Open…"])
        self.assertEqual(got["file.open"]["shortcut"], "Ctrl+O")
        self.assertEqual(got["file.open"]["params"], "path")
        self.assertFalse(got["file.open"]["mutates"])                              # no_history: no undo step
        self.assertEqual(got["file.export"]["menu"], ["File", "Export", "WAV file…"])  # the closure's comma is not an argument
        self.assertEqual(got["file.export"]["params"], "path, format? (wav|flac)")  # the module it was imported from
        self.assertTrue(got["file.export"]["mutates"])
        self.assertEqual(got["file.importMidi"]["params"], "path, mode?")           # named by its module
        self.assertEqual(got["pattern.removeUnused"]["label"], "Delete unused")
        self.assertTrue(got["pattern.removeUnused"]["paramsKnown"])

    def test_a_listing_with_menu_paths(self):
        with tempfile.TemporaryDirectory() as d:
            p = os.path.join(d, "commands.json")
            with open(p, "w", encoding="utf-8") as f:
                json.dump([{"id": "file.save", "label": "Save", "menu": "File/Save", "shortcut": "Ctrl+S", "params": "path?"}], f)
            got = e.load_commands(p, [])
        self.assertEqual(got[0]["menu"], ["File", "Save"])

    def test_widgets_are_read_in_order_with_labels_and_keys(self):
        body = '''{
            ui.label("Radius:");
            ui.add(egui::DragValue::new(&mut self.opts.blur_radius));
            ui.checkbox(&mut self.opts.preview, t("Preview"));
            ui.add(egui::Slider::new(&mut d.amount, 0.0..=100.0).text("Amount"));
            egui::ComboBox::from_label("Mode").show_ui(ui, |ui| {
                ui.selectable_value(&mut d.mode, Mode::Normal, "Normal");
                ui.selectable_value(&mut d.mode, Mode::Multiply, "Multiply");
            });
            ui.radio_value(&mut d.unit, Unit::Px, "Pixels");
            ui.radio_value(&mut d.unit, Unit::Pt, "Points");
            ui.text_edit_singleline(&mut d.name);
            if ui.button("Apply").clicked() { app.run("filter.blur", json!({"radius": r})); }
        }'''
        got = e.scan_function_widgets(body, {"filter.blur"})
        kinds = [(w["kind"], w["label"], w["key"]) for w in got["widgets"]]
        self.assertEqual(kinds[0], ("number", "Radius", "blurRadius"))
        self.assertEqual(kinds[1], ("checkbox", "Preview", "preview"))
        self.assertEqual(kinds[2][:2], ("slider", "Amount"))
        self.assertEqual((got["widgets"][2]["min"], got["widgets"][2]["max"]), ("0.0", "100.0"))
        mode = got["widgets"][3]
        self.assertEqual((mode["kind"], mode["label"], [o["label"] for o in mode["options"]]), ("choice", "Mode", ["Normal", "Multiply"]))
        unit = got["widgets"][4]
        self.assertEqual((unit["kind"], unit["key"], [o["value"] for o in unit["options"]]), ("choice", "unit", ["Px", "Pt"]))
        self.assertEqual(got["widgets"][-1].get("command"), "filter.blur")
        self.assertEqual(got["commands"], ["filter.blur"])


    def test_craft_widgets_are_read_with_their_labels_and_bindings(self):
        # WordCraft's dialogs are drawn with craft::ui's widgets: a `Bind` for the value, the label an argument or a call.
        body = '''{
            Field::new(Label::from(tl!("Base text:"))).show(ui, |ui, _| {
                TextField::new(name, Bind::given(self.base.clone())).id_salt("base").show(ui);
            });
            NumberField::new(label(tl!("Size:")), Bind::bound(&mut size)).range(1.0..=1638.0).step(0.5).show(ui);
            Checkbox::new(Bind::bound(&mut *hidden)).label(Label::from(tl!("Hidden bookmarks"))).show(ui);
            RadioGroup::new(Label::from(tl!("Text wrapping")), Bind::given(f.wrapping.clone())).show(ui, |ui, _| {
                Radio::new("square".to_string()).label(Label::from(tl!("Square"))).show(ui);
                Radio::new("tight".to_string()).label(Label::from(tl!("Tight"))).show(ui);
            });
            Select::new(lab("Style:"), Bind::given(current), &styles).show(ui);
        }'''
        got = e.scan_function_widgets(body, set())
        kinds = [(w["kind"], w["label"], w["key"]) for w in got["widgets"]]
        self.assertEqual(kinds, [("text", "Base text", "base"), ("number", "Size", "size"), ("checkbox", "Hidden bookmarks", "hidden"),
                                 ("choice", "Text wrapping", "wrapping"), ("choice", "Style", "current")])
        self.assertEqual((got["widgets"][1]["min"], got["widgets"][1]["max"]), ("1.0", "1638.0"))
        self.assertEqual([(o["label"], o["value"]) for o in got["widgets"][3]["options"]], [("Square", "square"), ("Tight", "tight")])


class Kotlin(unittest.TestCase):
    def test_strings_and_names_are_safe_kotlin(self):
        self.assertEqual(e.kt('a"b$c\\d\ne'), '"a\\"b\\$c\\\\d\\ne"')
        self.assertEqual(e.ident("blend-options", upper=True), "BlendOptions")
        self.assertEqual(e.ident("3d_view", upper=True), "N3dView")
        self.assertEqual(e.ident("class"), "class_")
        self.assertEqual(e.ident("!!!"), "x")


@unittest.skipUnless(os.path.isdir(os.path.join(REPO, "crates", "engine", "src")) and os.path.isfile(FIXTURE), "needs the WordCraft engine source and the command fixture")
class Sets(unittest.TestCase):
    def test_commands_the_kit_leaves_out_are_in_no_set(self):
        cmd = lambda i: {"id": i, "label": i, "menu": [], "params": "{x: f64, y: f64}", "mutates": True, "shortcut": None}
        sets = e.classify_commands([cmd("ui.newArtboard"), cmd("canvas.click")], set())
        self.assertEqual(sets["pointer"], ["canvas.click"])


class Icons(unittest.TestCase):
    def test_shared_ids_get_the_same_glyph_in_every_engine(self):
        self.assertEqual(e.icon_for("edit.undo"), "Undo2")
        self.assertEqual(e.icon_for("home.bold"), e.icon_for("format.bold"))
        self.assertEqual(e.icon_for("object.arrange.bringToFront"), e.icon_for("arrange.bringToFront"))
        self.assertIsNone(e.icon_for("data.textToColumns"))
        self.assertEqual(e.tool_icon("PolygonLasso", "Polygonal Lasso Tool"), "Lasso")

    def test_only_the_engines_own_commands_are_mapped(self):
        cmd = lambda i: {"id": i, "label": i, "menu": ["Edit"], "params": "{}", "mutates": True, "shortcut": None}
        model = {"commands": [cmd("edit.undo"), cmd("ui.bold"), cmd("edit.flashFill")], "tools": []}
        kt = e.gen_icons("com.appthere.loki.x", model)
        self.assertIn('"edit.undo" -> Lucide.Undo2', kt)
        self.assertNotIn("ui.bold", kt)
        self.assertIn('UNDO_COMMAND = "edit.undo"', kt)
        self.assertIn('REDO_COMMAND = ""', kt)


class Chrome(unittest.TestCase):
    def test_ribbon_apps_keep_the_ribbon_and_art_apps_get_the_workspace(self):
        self.assertEqual(e.chrome_of({"tabs": ["File", "Home", "Insert"]}, "auto"), "ribbon")
        self.assertEqual(e.chrome_of({"tabs": ["File", "Edit", "Image", "Layer"]}, "auto"), "workspace")
        self.assertEqual(e.chrome_of({"tabs": ["File", "Edit"]}, "ribbon"), "ribbon")

    def test_the_app_parts_file_is_written_once(self):
        with tempfile.TemporaryDirectory() as out:
            self.assertEqual(e.main(["--repo", REPO, "--commands", FIXTURE, "--out", out, "--max-dialogs", "1", "--chrome", "workspace", "--package", "com.appthere.loki.x"]), 0)
            parts = os.path.join(out, "app/src/commonMain/kotlin/com/appthere/loki/x/AppParts.kt")
            with open(parts, "a", encoding="utf-8") as f:
                f.write("// mine\n")
            self.assertEqual(e.main(["--repo", REPO, "--commands", FIXTURE, "--out", out, "--max-dialogs", "1", "--chrome", "workspace", "--package", "com.appthere.loki.x"]), 0)
            with open(parts, encoding="utf-8") as f:
                self.assertTrue(f.read().endswith("// mine\n"))
            with open(os.path.join(out, "app/src/commonMain/kotlin/com/appthere/loki/x/App.kt"), encoding="utf-8") as f:
                app = f.read()
            self.assertIn("CanvasWorkspace(", app)
            self.assertIn('START_THEME = "dark"', app)


class DialogTargets(unittest.TestCase):
    BY_ID = {"image.adjust": {"id": "image.adjust"}, "file.save": {"id": "file.save"}}

    def dialog(self, name, command=None):
        widgets = [{"kind": "button", "label": "OK", "command": command}] if command else []
        return {"name": name, "title": name, "file": f"dialogs/{name}.rs", "line": 1, "widgets": widgets, "commands": []}

    def test_a_dialog_with_its_own_command_keeps_its_body(self):
        self.assertEqual(e.dialog_target(self.dialog("save", "file.save"), self.BY_ID, {}), ("own", "file.save"))

    def test_a_dialog_without_one_is_hidden_unless_a_command_is_named(self):
        d = self.dialog("adjust")
        self.assertEqual(e.dialog_target(d, self.BY_ID, {}), ("hidden", ""))
        self.assertEqual(e.dialog_target(d, self.BY_ID, {"Adjust": "image.adjust"}), ("form", "image.adjust"))
        self.assertEqual(e.dialog_target(d, self.BY_ID, {"Adjust": "no.such"}), ("hidden", ""))

    def test_the_registry_says_which(self):
        ds = [self.dialog("save", "file.save"), self.dialog("adjust"), self.dialog("row")]
        text = e.gen_dialog_index("com.appthere.loki.x", ds, self.BY_ID, {"Adjust": "image.adjust"})
        self.assertIn("class TranslatedDialog(val title: String, val source: String, val command: String? = null, val hidden: Boolean = false", text)
        rows = [l for l in text.split("\n") if l.lstrip().startswith("TranslatedDialog(\"")]
        self.assertEqual(len(rows), 3)
        self.assertNotIn("command =", rows[0] + "hidden", "own")
        self.assertIn('command = "image.adjust")', rows[1])
        self.assertIn("hidden = true)", rows[2])

    def test_the_bindings_file_drops_unknown_commands_with_a_note(self):
        with tempfile.TemporaryDirectory() as d:
            path = os.path.join(d, "dialog-commands.json")
            with open(path, "w", encoding="utf-8") as f:
                json.dump({"A": "image.adjust", "B": "no.such"}, f)
            notes = []
            self.assertEqual(e.load_dialog_commands(path, self.BY_ID, notes), {"A": "image.adjust"})
            self.assertEqual(len(notes), 1)
            self.assertEqual(e.load_dialog_commands(os.path.join(d, "missing.json"), self.BY_ID, notes), {})

    def test_the_menu_skips_hidden_dialogs_and_opens_command_forms(self):
        self.assertIn("TRANSLATED_DIALOGS.filter { !it.hidden }", e.APP_KT)
        self.assertIn("val c = d.command?.let { byId[it] }", e.RIBBON_LAYOUT)
        self.assertIn("val c = d.command?.let { byId[it] }", e.WORKSPACE_LAYOUT)
        self.assertNotIn("onDialog = { dialog = it }", e.APP_KT + e.RIBBON_LAYOUT + e.WORKSPACE_LAYOUT)

    def test_a_generated_project_carries_the_wiring_test(self):
        with tempfile.TemporaryDirectory() as out:
            self.assertEqual(e.main(["--repo", REPO, "--commands", FIXTURE, "--out", out, "--max-dialogs", "3", "--package", "com.appthere.loki.x"]), 0)
            with open(os.path.join(out, "app/src/jvmTest/kotlin/com/appthere/loki/x/DialogsWiredTest.kt"), encoding="utf-8") as f:
                self.assertIn("noDialogInTheMenuRunsNothing", f.read())
            with open(os.path.join(out, "app/src/commonMain/kotlin/com/appthere/loki/x/dialogs/TranslatedDialogs.kt"), encoding="utf-8") as f:
                self.assertIn("hidden", f.read())


class Platforms(unittest.TestCase):
    """The project builds for the desktop, Android and iOS, each opening on the recorded command list."""

    def test_android_and_ios_open_on_the_fixture_the_project_ships(self):
        with tempfile.TemporaryDirectory() as out:
            self.assertEqual(e.main(["--repo", REPO, "--commands", FIXTURE, "--out", out, "--max-dialogs", "1", "--package", "com.appthere.loki.x",
                                     "--name", 'Odd "Name" & <Co>']), 0)
            with open(os.path.join(out, "app/build.gradle.kts"), encoding="utf-8") as f:
                build = f.read()
            for target in ("jvm()", "androidTarget()", "iosArm64()", "iosSimulatorArm64()"):
                self.assertIn(target, build)
            # Android reads engine-commands.json from its assets: the folder the build names holds it.
            assets = re.search(r'assets\.srcDir\("([^"]+)"\)', build)
            self.assertIsNotNone(assets)
            self.assertTrue(os.path.isfile(os.path.join(out, "app", assets.group(1), "engine-commands.json")))
            src = "kotlin/com/appthere/loki/x"
            with open(os.path.join(out, "app/src/androidMain", src, "MainActivity.kt"), encoding="utf-8") as f:
                self.assertIn('"engine-commands.json"', f.read())
            with open(os.path.join(out, "app/src/iosMain", src, "MainViewController.kt"), encoding="utf-8") as f:
                self.assertIn('"engine-commands"', f.read())
            # The name is the app's label, and stays well-formed XML whatever it holds.
            from xml.etree import ElementTree
            app = ElementTree.parse(os.path.join(out, "app/src/androidMain/AndroidManifest.xml")).getroot().find("application")
            self.assertEqual(app.get("{http://schemas.android.com/apk/res/android}label"), 'Odd "Name" & <Co>')
            # Built with the kit's Gradle, by the one script CI runs.
            for script in ("gradlew", "scripts/check.sh"):
                self.assertTrue(os.access(os.path.join(out, script), os.X_OK), script)
            self.assertTrue(os.path.isfile(os.path.join(out, "gradle/wrapper/gradle-wrapper.properties")))
            with open(os.path.join(out, "scripts/check.sh"), encoding="utf-8") as f:
                check = f.read()
            self.assertIn("compileDebugKotlinAndroid", check)
            self.assertNotIn('"', check.split("\n", 2)[1], "the app's name can't break out of the comment")


class AgainstWordCraft(unittest.TestCase):
    """The source reader against the engine's own listing. These floors may rise, not fall."""

    @classmethod
    def setUpClass(cls):
        with open(FIXTURE, encoding="utf-8") as f:
            cls.true = {c["id"]: c for c in json.load(f)}
        # The listing also holds the `ui.` commands Loki Text's own bridge adds (Zotero's, `loki-text/ffi/src/zotero.rs`):
        # the engine crate declares none, so the reader of it is measured against the rest.
        cls.engine = {i: c for i, c in cls.true.items() if not i.startswith(e.FOREIGN_PREFIX)}
        cls.read = {c["id"]: c for c in e.scan_commands(os.path.join(REPO, "crates", "engine", "src"), [])}

    def test_every_command_is_found_and_nothing_else(self):
        self.assertEqual(sorted(set(self.engine) - set(self.read)), [], "commands the reader missed")
        self.assertEqual(sorted(set(self.read) - set(self.engine)), [], "things the reader took for commands")

    def test_what_is_read_about_each_is_right(self):
        n = len(self.engine)
        same = lambda f: sum(1 for i in self.engine if i in self.read and f(self.engine[i], self.read[i]))
        self.assertEqual(same(lambda t, r: t["label"] == r["label"]), n)
        self.assertEqual(same(lambda t, r: t["location"] == " › ".join(r["menu"])), n)
        # No shortcuts: the listing leaves them out, as the engine picks them for the platform it is built for
        # (loki-ffi's `kotlin_command_fixture_follows_the_engine`). Declarations checks how they are read.
        self.assertEqual(same(lambda t, r: t["mutates"] == r["mutates"]), n)
        # Params docs built with `concat!` or a function are not read; nearly all are literals.
        self.assertGreaterEqual(same(lambda t, r: t["params"].strip() == r["params"].strip()), n * 99 // 100)

    def test_a_project_is_written_from_the_engines_own_listing(self):
        with tempfile.TemporaryDirectory() as out:
            self.assertEqual(e.main(["--repo", REPO, "--commands", FIXTURE, "--out", out, "--max-dialogs", "5"]), 0)
            for rel in ("REPORT.md", "ui-model.json", "settings.gradle.kts", "app/build.gradle.kts", "app/src/jvmTest/resources/engine-commands.json"):
                self.assertTrue(os.path.isfile(os.path.join(out, rel)), rel)
            with open(os.path.join(out, "ui-model.json"), encoding="utf-8") as f:
                model = json.load(f)
            self.assertEqual(len(model["commands"]), len(self.true))
            self.assertEqual(model["tabs"][:4], ["File", "Home", "Insert", "Draw"])   # the front end's order, not the engine's
            self.assertTrue(model["uiRequests"] and model["headless"])
            self.assertEqual(len(model["dialogs"]), 5)
            # The engine's listing is kept as given (an FFI crate's fixture test writes the same text).
            with open(FIXTURE, encoding="utf-8") as a, open(os.path.join(out, "app/src/jvmTest/resources/engine-commands.json"), encoding="utf-8") as b:
                self.assertEqual(a.read(), b.read())
            # The kit is named by a path relative to the project, so it works on any checkout.
            with open(os.path.join(out, "settings.gradle.kts"), encoding="utf-8") as f:
                settings = f.read()
            kit = os.path.relpath(os.path.join(os.path.dirname(os.path.abspath(e.__file__)), ".."), out).replace(os.sep, "/")
            self.assertIn(f'includeBuild("{kit}")', settings)
            self.assertNotIn(os.path.abspath(out), settings)


if __name__ == "__main__":
    unittest.main()
