#!/usr/bin/env python3
"""egui2compose: start a Compose Multiplatform front end for a Craft app from its egui one.

    scripts/egui2compose.py --repo ../../vecthere --out /tmp/vecthere-compose
    scripts/egui2compose.py --repo .. --commands commands.json --out /tmp/out --name "Loki Text"

It reads a Craft repository (crates/engine, crates/ui-egui) and writes a Gradle project on Loki Kit
(../kit) that compiles, runs against a recorded command list with no engine, and has a coverage
test. What it carries over:

  * the commands (id, label, menu path, shortcut, params doc), from `--commands` (the engine's own
    `engine.commands` JSON: always prefer it) or, without it, read from the engine's source;
  * the menu order, the panels, the tools and the dialogs the egui front end declares;
  * each dialog's widgets (check boxes, sliders, number and text boxes, choices, buttons), as a
    Compose dialog with the same controls in the same order;
  * the theme's colours.

What it cannot carry over is everything egui paints by hand: the canvas, the timeline, custom
widgets, and how a dialog's values reach its command. REPORT.md in the output says, per item,
what was translated and what is left, so the result is a start to finish by hand, not a port.

Python 3.9+, standard library only. It never runs code from the repository it reads.
"""
from __future__ import annotations

import argparse
import json
import os
import re
import shutil
import sys
from collections import OrderedDict

# --------------------------------------------------------------------------------------------
# Reading Rust source without running it
# --------------------------------------------------------------------------------------------

MAX_FILE_BYTES = 4 * 1024 * 1024  # a source file larger than this is generated data, not UI code


def read_text(path: str) -> str:
    try:
        if os.path.getsize(path) > MAX_FILE_BYTES:
            return ""
        with open(path, encoding="utf-8", errors="replace") as f:
            return f.read()
    except OSError:
        return ""


def is_test_path(path: str) -> bool:
    name = os.path.basename(path)
    parts = path.replace("\\", "/").split("/")
    return "tests" in parts or name == "tests.rs" or name.endswith("_tests.rs") or name.endswith("_test.rs") or name.startswith("tests_") or "testkit" in parts


def rust_files(root: str) -> list[str]:
    out = []
    for d, dirs, files in os.walk(root):
        dirs[:] = sorted(x for x in dirs if x not in ("target", ".git", "node_modules"))
        for f in sorted(files):
            if f.endswith(".rs"):
                p = os.path.join(d, f)
                if not is_test_path(p):
                    out.append(p)
    return out


def blank_comments(src: str) -> str:
    """`src` with comments turned to spaces (so offsets hold) and string contents untouched."""
    out = list(src)
    i, n = 0, len(src)
    while i < n:
        c = src[i]
        if c == '"':
            i = skip_string(src, i)
        elif c == "r" and re.match(r'r#*"', src[i:i + 12]) and (i == 0 or not (src[i - 1].isalnum() or src[i - 1] == "_")):
            i = skip_string(src, i)
        elif c == "'" and i + 2 < n and (src[i + 2] == "'" or (src[i + 1] == "\\" and "'" in src[i + 2:i + 8])):
            i = src.index("'", i + 2) + 1  # a char literal, which may hold a quote or a slash
        elif src.startswith("//", i):
            j = src.find("\n", i)
            j = n if j < 0 else j
            for k in range(i, j):
                out[k] = " "
            i = j
        elif src.startswith("/*", i):
            depth, j = 1, i + 2
            while j < n and depth:
                if src.startswith("/*", j):
                    depth, j = depth + 1, j + 2
                elif src.startswith("*/", j):
                    depth, j = depth - 1, j + 2
                else:
                    j += 1
            for k in range(i, j):
                if out[k] != "\n":
                    out[k] = " "
            i = j
        else:
            i += 1
    return "".join(out)


def skip_string(src: str, i: int) -> int:
    """The index after the string literal that starts at `i` (`"…"` or `r#"…"#`)."""
    n = len(src)
    if src[i] == "r":
        m = re.match(r'r(#*)"', src[i:i + 12])
        if not m:
            return i + 1
        end = src.find('"' + m.group(1), i + len(m.group(0)))
        return n if end < 0 else end + 1 + len(m.group(1))
    j = i + 1
    while j < n:
        if src[j] == "\\":
            j += 2
        elif src[j] == '"':
            return j + 1
        else:
            j += 1
    return n


def drop_test_modules(src: str) -> str:
    """`src` without its `#[cfg(test)]` items, which declare commands and widgets only for tests."""
    out, i = [], 0
    for m in re.finditer(r"#\[cfg\((?:all\()?test\b[^\]]*\]", src):
        if m.start() < i:
            continue
        brace = src.find("{", m.end())
        semi = src.find(";", m.end())
        if brace < 0 or (0 <= semi < brace):
            continue
        end = match_close(src, brace)
        if end < 0:
            continue
        out.append(src[i:m.start()])
        i = end + 1
    out.append(src[i:])
    return "".join(out)


OPEN, CLOSE = "([{", ")]}"


def match_close(src: str, i: int) -> int:
    """The index of the bracket closing the one at `i`, or -1. Strings are skipped."""
    depth, n = 0, len(src)
    while i < n:
        c = src[i]
        if c == '"' or (c == "r" and re.match(r'r#*"', src[i:i + 12]) and not (src[i - 1].isalnum() or src[i - 1] == "_")):
            i = skip_string(src, i)
            continue
        if c == "'" and i + 2 < n and (src[i + 2] == "'" or src[i + 1] == "\\"):
            j = src.find("'", i + 2)
            if 0 < j - i < 8:
                i = j + 1
                continue
        if c in OPEN:
            depth += 1
        elif c in CLOSE:
            depth -= 1
            if depth == 0:
                return i
        i += 1
    return -1


def split_args(body: str) -> list[str]:
    """`body` (the inside of a call) cut at its top-level commas."""
    out, depth, start, i, n = [], 0, 0, 0, len(body)
    while i < n:
        c = body[i]
        if c == '"' or (c == "r" and re.match(r'r#*"', body[i:i + 12]) and (i == 0 or not (body[i - 1].isalnum() or body[i - 1] == "_"))):
            i = skip_string(body, i)
            continue
        if c == "'" and i + 2 < n and (body[i + 2] == "'" or body[i + 1] == "\\"):
            j = body.find("'", i + 2)
            if 0 < j - i < 8:
                i = j + 1
                continue
        if c in OPEN:
            depth += 1
        elif c in CLOSE:
            depth -= 1
        elif c == "," and depth == 0:
            out.append(body[start:i])
            start = i + 1
        i += 1
    tail = body[start:]
    if tail.strip():
        out.append(tail)
    return [a.strip() for a in out]


ESCAPES = {"n": "\n", "t": "\t", "r": "\r", "\\": "\\", '"': '"', "'": "'", "0": "\0"}


def string_value(lit: str):
    """The text of the Rust string literal `lit`, or None when `lit` is not exactly one."""
    lit = lit.strip()
    m = re.fullmatch(r'r(#*)"(.*)"\1', lit, re.S)
    if m:
        return m.group(2)
    if len(lit) < 2 or lit[0] != '"' or skip_string(lit, 0) != len(lit):
        return None
    body, out, i = lit[1:-1], [], 0
    while i < len(body):
        c = body[i]
        if c != "\\":
            out.append(c)
            i += 1
            continue
        nxt = body[i + 1:i + 2]
        if nxt == "u":
            m = re.match(r"\{([0-9a-fA-F_]{1,8})\}", body[i + 2:])
            if m:
                try:
                    out.append(chr(int(m.group(1).replace("_", ""), 16)))
                except (ValueError, OverflowError):
                    pass
                i += 2 + len(m.group(0))
                continue
        if nxt == "\n":  # a line continuation: the newline and the next line's indent are dropped
            i += 2
            while i < len(body) and body[i] in " \t\n":
                i += 1
            continue
        out.append(ESCAPES.get(nxt, nxt))
        i += 2
    return "".join(out)


def first_string(expr: str):
    """The first string literal anywhere in `expr` (`t("Label")`, `&format!("…")`), or None."""
    i, n = 0, len(expr)
    while i < n:
        c = expr[i]
        if c == '"' or (c == "r" and re.match(r'r#*"', expr[i:i + 12]) and (i == 0 or not (expr[i - 1].isalnum() or expr[i - 1] == "_"))):
            j = skip_string(expr, i)
            return string_value(expr[i:j])
        i += 1
    return None


def string_list(expr: str):
    """The strings of `["a", "b"]` or `&["a", "b"]`, or None when `expr` is not such a list."""
    e = expr.strip().lstrip("&").strip()
    if not (e.startswith("[") and e.endswith("]")):
        return None
    items = [string_value(a) for a in split_args(e[1:-1])]
    return None if any(x is None for x in items) else items


# --------------------------------------------------------------------------------------------
# Commands
# --------------------------------------------------------------------------------------------

ID = re.compile(r"^[a-z][A-Za-z0-9_]*(\.[A-Za-z0-9_]+)+$")
ANY_ID = re.compile(r"^[A-Za-z][A-Za-z0-9_.-]{1,80}$")
SHORTCUT = re.compile(r"^((Cmd|Ctrl|Alt|Shift|Mod|Meta|Option)\+)+.{1,12}$|^(F\d{1,2}|Delete|Backspace|Enter|Escape|Space|Tab|Home|End|PageUp|PageDown|[A-Z0-9\[\]\\/;',.=`-])$")
# Names that call or test a command rather than declare one.
NOT_DECLARATIONS = {
    "run", "exec", "execute", "call", "invoke", "dispatch", "command", "assert", "assert_eq", "assert_ne", "json", "format", "println", "eprintln",
    "write", "writeln", "panic", "expect", "ok", "err", "Some", "Ok", "Err", "vec", "matches", "debug_assert", "log", "info", "warn", "error", "trace",
    "bail", "anyhow", "contains", "starts_with", "ends_with", "eq", "insert", "get", "remove", "push", "extend", "replace", "find", "t", "tr",
}
QUERY_WORDS = ("query", "q", "get", "list", "info", "state", "probe")


def looks_like_label(s: str) -> bool:
    return bool(s) and len(s) <= 120 and "\n" not in s and (s[0].isupper() or s[0].isdigit() or " " in s or ord(s[0]) > 127) and not s.startswith("{")


def const_tables(src: str) -> dict:
    """Constants of a file that a declaration may name instead of writing a list or a doc out."""
    out = {}
    for m in re.finditer(r"\b(?:const|static)\s+([A-Z][A-Z0-9_]*)\s*:\s*[^=;]{1,80}=\s*", src):
        end = src.find(";", m.end())
        if end < 0 or end - m.end() > 4000:
            continue
        expr = src[m.end():end]
        lst = string_list(expr)
        val = string_value(expr)
        if lst is not None:
            out[m.group(1)] = lst
        elif val is not None:
            out[m.group(1)] = val
    return out


class SharedConsts(dict):
    """A file's constants, falling back to the other modules' (`module::NAME`, or a name only one module has)."""

    def __init__(self, own: dict, shared: dict, imports: dict | None = None):
        super().__init__(own)
        self.shared, self.imports = shared, imports or {}

    def lookup(self, path: str):
        parts = path.split("::")
        if len(parts) == 1 and parts[0] in self:
            return self[parts[0]]
        if len(parts) == 1 and (self.imports.get(parts[0]), parts[0]) in self.shared:
            return self.shared[(self.imports[parts[0]], parts[0])]
        if len(parts) > 1 and (parts[-2], parts[-1]) in self.shared:
            return self.shared[(parts[-2], parts[-1])]
        return self.get(parts[-1], self.shared.get(parts[-1]))


def imported_consts(src: str) -> dict:
    """The constants a file takes from another module by name: `use crate::package::{EXPORT_PARAMS, …};` maps it to `package`."""
    out = {}
    for m in re.finditer(r"\buse\s+(?:crate|super|self)::((?:\w+::)*)(\w+)::\{([^}]*)\}", src):
        for name in re.findall(r"\b([A-Z][A-Z0-9_]*)\b(?!\s+as\b)", m.group(3)):
            out[name] = m.group(2)
    for m in re.finditer(r"\buse\s+(?:crate|super|self)::((?:\w+::)*)(\w+)::([A-Z][A-Z0-9_]*)\s*;", src):
        out[m.group(3)] = m.group(2)
    return out


def shared_consts(engine_src: str) -> dict:
    """Every module's constants, by (module, name), and by name alone where only one module has it."""
    out, seen = {}, {}
    for path in rust_files(engine_src):
        module = os.path.splitext(os.path.basename(path))[0]
        if module in ("mod", "lib"):
            module = os.path.basename(os.path.dirname(path))
        for name, val in const_tables(drop_test_modules(blank_comments(read_text(path)))).items():
            out[(module, name)] = val
            seen.setdefault(name, []).append(val)
    for name, vals in seen.items():
        if len(vals) == 1:
            out[name] = vals[0]
    return out


def resolve(expr: str, consts: dict, kind):
    """`expr` as a string or a list of strings: written out, or a constant of the file that holds one."""
    e = expr.strip()
    val = string_value(e) if kind is str else string_list(e)
    if val is None and re.fullmatch(r"(?:\w+::)*[A-Z][A-Z0-9_]*", e):
        c = consts.lookup(e) if isinstance(consts, SharedConsts) else consts.get(e.split("::")[-1])
        val = c if isinstance(c, kind) else None
    return val


def shortcut_of(expr: str, consts: dict):
    """The shortcut `expr` gives. `mac_or(mac, other)` and its like name the Mac's keys first: the other platforms' are taken."""
    e = expr.strip()
    direct = resolve(e, consts, str)
    if direct is not None:
        return direct
    found = [string_value(m) for m in re.findall(r'r?#*"(?:[^"\\]|\\.)*"#*', e)]
    found = [f for f in found if f]
    if not found:
        return None
    return found[-1] if re.search(r"\bmac(_or|os)?\b|\bcfg!", e) else found[0]


def command_types(engine_src: str) -> set:
    """
    The engine's command type: `CommandSpec`, or a struct of its own shaped like one, with an id, a
    label and what it runs (LoopCraft's `Command`).
    """
    out = {"CommandSpec"}
    for path in rust_files(engine_src):
        src = blank_comments(read_text(path))
        for m in re.finditer(r"\bstruct\s+([A-Z][A-Za-z0-9]*)\s*\{", src):
            end = match_close(src, m.end() - 1)
            fields = set(re.findall(r"(?:^|[,{]|\bpub(?:\([^)]*\))?)\s*([a-z_]+)\s*:", src[m.end():end])) if end > 0 else set()
            if {"id", "label", "run"} <= fields:
                out.add(m.group(1))
    return out


def type_rx(types: set) -> str:
    return "(?:" + "|".join(sorted(re.escape(t) for t in types)) + ")"


def declaring_callees(engine_src: str, types: set | None = None, param_names: dict | None = None) -> set:
    """
    Macros and functions that declare a command: ones whose own definition builds a `CommandSpec`
    (or the engine's own command type, `types`), and macros that expand to one of those. The
    parameter names of each such function go into `param_names`. A helper shaped the same way that builds something else
    (a preferences entry, a gallery item) is not one, so its ids are not taken for commands.
    """
    types = types or {"CommandSpec"}
    ty = type_rx(types)
    macros, fns = {}, set()
    for path in rust_files(engine_src):
        src = blank_comments(read_text(path))
        if not any(t in src for t in types) and "macro_rules!" not in src:
            continue
        for m in re.finditer(r"macro_rules!\s+([a-z_][a-z0-9_]*)\s*\{", src):
            end = match_close(src, m.end() - 1)
            if end > 0:
                macros[m.group(1)] = macros.get(m.group(1), "") + src[m.end():end]
        for m in re.finditer(r"\bfn\s+([a-z_][a-z0-9_]*)\s*(?:<[^>{]*>)?\s*\(", src):
            close = match_close(src, m.end() - 1)
            if close < 0:
                continue
            brace = src.find("{", close)
            if brace < 0:
                continue
            if re.search(r"->\s*(?:Vec<\s*)?(?:\w+::)*%s\b" % ty, src[close:brace]):
                fns.add(m.group(1))
                if param_names is not None:
                    param_names[m.group(1)] = [a.split(":")[0].strip().lstrip("_") for a in split_args(src[m.end():close])]
        # let c = |id, label, params, run| CommandSpec { … };
        for m in re.finditer(r"\blet\s+([a-z_][a-z0-9_]*)\s*=\s*(?:move\s*)?\|[^|]{0,200}\|", src):
            if re.search(r"\b%s\b" % ty, src[m.end():m.end() + 600].split(";")[0]):
                fns.add(m.group(1))
    out = {name + "!" for name, body in macros.items() if re.search(r"\b%s\b" % ty, body)}
    changed = True
    while changed:
        changed = False
        for name, body in macros.items():
            if name + "!" in out:
                continue
            if any(re.search(r"(?<![\w])%s\s*\(" % re.escape(c), body) for c in out | fns):
                out.add(name + "!")
                changed = True
    return out | fns


# A declaring function's parameters by name: what each one says about the command.
MENU_PARAMS = ("menu", "location", "place")
SHORTCUT_PARAMS = ("shortcut", "key", "keys", "accel")
DOC_PARAMS = ("params", "doc", "args")


def menu_path(text: str) -> list[str]:
    """A menu written as one path: "File/Export/WAV file…" or "Layout › Page Setup"."""
    return [p.strip() for p in re.split(r"\s*(?:›|/)\s*", text) if p.strip()]


def spec_from_named_args(callee: str, args: list[str], names: list[str], consts: dict):
    """A command from a declaring function whose parameters say what each argument is (`cmd(id, label, menu, shortcut, params, run)`)."""
    by_name = dict(zip(names, args))
    cid, label = string_value(by_name.get("id", "")), resolve(by_name.get("label", ""), consts, str)
    if cid is None or label is None or not ID.match(cid) or not looks_like_label(label):
        return None
    spec = {"id": cid, "label": label, "menu": [], "shortcut": "", "params": "{}", "mutates": True, "declaredBy": callee,
            "paramsKnown": False, "menuKnown": False}
    for name, arg in by_name.items():
        if name in MENU_PARAMS:
            lst = resolve(arg, consts, list)
            text = resolve(arg, consts, str) if lst is None else None
            if lst is not None or text is not None:
                spec["menu"], spec["menuKnown"] = (lst if lst is not None else menu_path(text)), True
        elif name in SHORTCUT_PARAMS:
            m = re.fullmatch(r"Some\((.*)\)", arg.strip(), re.S)
            spec["shortcut"] = shortcut_of(m.group(1) if m else arg, consts) or ""
        elif name in DOC_PARAMS:
            doc = resolve(arg, consts, str)
            if doc is not None:
                spec["params"], spec["paramsKnown"] = doc, True
    return spec


def spec_from_args(callee: str, args: list[str], consts: dict, names: list[str] | None = None):
    """A command from the arguments of a declaring call (`cmd!(id, label, [menu], shortcut, params, …)`), or None."""
    # A closure as the last argument (`|s, p| export(s, p)`) splits at its own comma: only arguments after the ones named are extra.
    if names and "id" in names and "label" in names and len(args) >= len(names):
        return spec_from_named_args(callee, args, names, consts)
    kind = ""
    if args and re.fullmatch(r"(query|noundo|view|pure)\s+.*", args[0], re.S):
        kind, args[0] = args[0].split(None, 1)
    if len(args) < 2:
        return None
    cid, label = string_value(args[0]), string_value(args[1])
    if cid is None or label is None or not ID.match(cid) or not looks_like_label(label):
        return None
    menu, shortcut, params = None, "", None
    for a in args[2:]:
        lst = resolve(a, consts, list)
        if lst is not None:
            if menu is None:
                menu = lst
            continue
        m = re.fullmatch(r"Some\((.*)\)", a, re.S)
        val = shortcut_of(m.group(1), consts) if m else resolve(a, consts, str)
        if val is None:
            continue
        if (m or SHORTCUT.match(val)) and not shortcut and not val.startswith("{"):
            shortcut = val
        elif params is None and (val.startswith("{") or val.startswith("(")):
            params = val
    name = callee.rstrip("!").lower()
    mutates = not (kind == "query" or name in QUERY_WORDS or name.startswith("query"))
    return {"id": cid, "label": label, "menu": menu or [], "shortcut": shortcut, "params": params if params is not None else "{}", "mutates": mutates,
            "declaredBy": callee, "paramsKnown": params is not None, "menuKnown": menu is not None}


def scan_commands(engine_src: str, notes: list[str]) -> list[dict]:
    """Commands read from the engine crate's source: struct literals, builder calls, and declaring macros or helpers."""
    found: "OrderedDict[str, dict]" = OrderedDict()
    types = command_types(engine_src)
    ty = type_rx(types)
    param_names: dict = {}
    declaring = declaring_callees(engine_src, types, param_names)
    shared = shared_consts(engine_src)

    def keep(spec: dict, path: str):
        spec["source"] = os.path.relpath(path, engine_src)
        old = found.get(spec["id"])
        # The fuller of two sightings wins (a macro's expansion site and its use, say).
        score = lambda s: (s.get("menuKnown", False), s.get("paramsKnown", False), len(s["params"]))
        if old is None or score(spec) > score(old):
            found[spec["id"]] = spec

    for path in rust_files(engine_src):
        src = drop_test_modules(blank_comments(read_text(path)))
        if not any(t in src for t in types) and not re.search(r'[a-z_]+!?\(\s*(?:query\s+|noundo\s+)?"[a-z]\w*\.', src):
            continue
        # The file's own constants first, then another module's that a declaration names (`midiio::IMPORT_PARAMS`).
        consts = SharedConsts(const_tables(src), shared, imported_consts(src))
        # CommandSpec { id: "…", label: "…", menu: &[…], shortcut: …, params: "…", … }
        for m in re.finditer(r"(?<!struct )\b%s\s*\{" % ty, src):
            end = match_close(src, m.end() - 1)
            if end < 0:
                continue
            fields = {}
            for part in split_args(src[m.end():end]):
                k, _, v = part.partition(":")
                if re.fullmatch(r"\s*[a-z_]+\s*", k):
                    fields[k.strip()] = v.strip()
            cid, label = string_value(fields.get("id", "")), string_value(fields.get("label", ""))
            if cid is None or label is None:
                continue
            sc = fields.get("shortcut", "")
            scm = re.fullmatch(r"Some\((.*)\)", sc, re.S)
            params = string_value(fields.get("params", ""))
            menu = string_list(fields.get("menu", ""))
            undo = fields.get("undoable", fields.get("journal", fields.get("mutates", "true")))
            keep({"id": cid, "label": label, "menu": menu or [], "shortcut": (string_value(scm.group(1)) if scm else string_value(sc)) or "",
                  "params": params if params is not None else "{}", "mutates": undo.strip() != "false", "declaredBy": "CommandSpec {}",
                  "paramsKnown": params is not None, "menuKnown": menu is not None}, path)
        # CommandSpec::new("id", "Label", [location,] run).params("…").menu(&[…]).key("…")
        for m in re.finditer(r"\bCommandSpec::new\s*\(", src):
            end = match_close(src, m.end() - 1)
            if end < 0:
                continue
            args = split_args(src[m.end():end])
            if len(args) < 2:
                continue
            # The id and label may be the file's constants (`CommandSpec::new(TOGGLE, LABEL, …)`).
            cid, label = resolve(args[0], consts, str), resolve(args[1], consts, str)
            if cid is None or label is None or not ANY_ID.match(cid):
                continue
            spec = {"id": cid, "label": label, "menu": [], "shortcut": "", "params": "{}", "mutates": True, "declaredBy": "CommandSpec::new",
                    "paramsKnown": False, "menuKnown": False}
            location = resolve(args[2], consts, str) if len(args) > 2 else None
            if location is not None:
                spec["menu"], spec["menuKnown"] = [p for p in re.split(r"\s*›\s*", location) if p], True
            # The builder calls that follow, up to the end of the expression.
            i = end + 1
            while True:
                bm = re.match(r"\s*\.\s*([a-z_]+)\s*\(", src[i:])
                if not bm:
                    break
                bend = match_close(src, i + bm.end() - 1)
                if bend < 0:
                    break
                parts = split_args(src[i + bm.end():bend])
                arg = parts[0] if parts else ""
                name = bm.group(1)
                if name == "params" and resolve(arg, consts, str) is not None:
                    spec["params"], spec["paramsKnown"] = resolve(arg, consts, str), True
                elif name == "menu" and resolve(arg, consts, list) is not None:
                    spec["menu"], spec["menuKnown"] = resolve(arg, consts, list), True
                elif name in ("key", "shortcut", "keys") and shortcut_of(arg, consts):
                    spec["shortcut"] = shortcut_of(arg, consts)
                elif name in ("pure", "query", "noundo", "view"):
                    spec["mutates"] = name == "noundo"
                i = bend + 1
            keep(spec, path)
        # cmd!("id", "Label", ["Menu", "Sub"], Some("Cmd+K"), "{params}", enabled, run) and helpers shaped like it
        for m in re.finditer(r"(?<![\w.])([a-z_][a-z0-9_]*!?)\s*\(", src):
            callee = m.group(1)
            if callee.rstrip("!") in NOT_DECLARATIONS or callee not in declaring:
                continue
            head = src[m.end():m.end() + 160]
            if not re.match(r'\s*(?:(?:query|noundo|view|pure)\s+)?"[a-z][A-Za-z0-9_]*\.', head):
                continue
            end = match_close(src, m.end() - 1)
            if end < 0:
                continue
            spec = spec_from_args(callee, split_args(src[m.end():end]), consts, param_names.get(callee))
            if spec:
                # LoopCraft's `no_history(cmd(…))`: a command whose changes are no undo step.
                if re.search(r"\bno_?(?:history|undo)\s*\(\s*$", src[max(0, m.start() - 40):m.start()]):
                    spec["mutates"] = False
                keep(spec, path)
    specs = list(found.values())
    helpers = sorted({s["declaredBy"] for s in specs})
    notes.append(f"Commands were read from source ({len(specs)} found, declared with: {', '.join(helpers) or 'nothing recognised'}). "
                 "A macro that fills in params or a menu inside its body is not expanded, so those commands show `{}` and no menu here. "
                 "Run again with --commands and the engine's own `engine.commands` JSON before relying on this.")
    return specs


def load_commands(path: str, notes: list[str]) -> list[dict]:
    """Commands from the engine's own listing: a JSON array, or an object holding one under `result` or `commands`."""
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    if isinstance(data, dict):
        data = data.get("result", data.get("commands", []))
    out = []
    for c in data if isinstance(data, list) else []:
        if not isinstance(c, dict) or not isinstance(c.get("id"), str) or not c["id"]:
            continue
        menu = c.get("menu")
        if isinstance(menu, str):
            menu = menu_path(menu)  # one path, as LoopCraft, FigCraft and SoundCraft list it: "File/Save"
        if not isinstance(menu, list):
            menu = [p for p in re.split(r"\s*›\s*", c.get("location") or "") if p]
        mut = c.get("mutates", c.get("undoable", c.get("journal", True)))
        out.append({"id": c["id"], "label": str(c.get("label") or c["id"]), "menu": [str(x) for x in menu if isinstance(x, str) and x.strip()],
                    "shortcut": str(c.get("shortcut") or ""), "params": str(c.get("params") or "{}"), "mutates": mut is not False,
                    "declaredBy": "engine.commands", "paramsKnown": True, "menuKnown": True, "source": ""})
    notes.append(f"Commands came from the engine's own listing ({os.path.basename(path)}, {len(out)} commands).")
    return out


# --------------------------------------------------------------------------------------------
# The egui front end: menus, panels, tools, dialogs, theme
# --------------------------------------------------------------------------------------------

def menu_order(ui_src: str, commands: list[dict]) -> list[str]:
    """
    The top-level menus (or ribbon tabs) in the front end's order. The engine lists commands in
    its own order, not the menu bar's, so the order is taken from the front end: the list of strings
    in its source that names the most of them. Menus that list leaves out (contextual tabs) follow.
    """
    seen = []
    for c in commands:
        if c["menu"] and c["menu"][0] not in seen:
            seen.append(c["menu"][0])
    best = []
    for path in rust_files(ui_src):
        src = blank_comments(read_text(path))
        for m in re.finditer(r'\[\s*\(?\s*"', src):
            end = match_close(src, m.start())
            if end < 0 or end - m.start() > 20000:
                continue
            names = []
            for a in split_args(src[m.start() + 1:end]):
                # A table of menus is a list of names, or of (name, items) pairs.
                s = string_value(a) if string_value(a) is not None else (first_string(a) if a.lstrip().startswith("(") else None)
                if s is not None:
                    names.append(s)
            known = [n for n in dict.fromkeys(names) if n in seen]
            if len(known) >= 3 and len(known) > len(best) and len(known) * 2 >= len(names):
                best = known
    if best:
        return best + [s for s in seen if s not in best]
    # No table found (the menu bar is built in code): the order every desktop menu bar keeps.
    first = ["File", "Edit"]
    last = ["View", "Window", "Help"]
    return [m for m in first if m in seen] + [m for m in seen if m not in first and m not in last] + [m for m in last if m in seen]


def humanize(name: str) -> str:
    s = re.sub(r"(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])", " ", name).replace("_", " ").strip()
    return s[:1].upper() + s[1:]


def scan_enums(roots: list[str], wanted: tuple) -> "OrderedDict[str, dict]":
    """Enums whose name is one of `wanted`, with their variants and, where a match gives one, each variant's title."""
    out: "OrderedDict[str, dict]" = OrderedDict()
    for root in roots:
        for path in rust_files(root):
            src = blank_comments(read_text(path))
            for m in re.finditer(r"\bpub(?:\([a-z]+\))?\s+enum\s+(\w+)\s*\{", src):
                name = m.group(1)
                if name not in wanted or name in out:
                    continue
                end = match_close(src, m.end() - 1)
                if end < 0:
                    continue
                variants = []
                for part in split_args(src[m.end():end]):
                    part = re.sub(r"#\[[^\]]*\]\s*", "", part).strip()
                    vm = re.match(r"([A-Z]\w*)", part)
                    if vm:
                        variants.append({"name": vm.group(1), "title": humanize(vm.group(1)), "data": bool(re.match(r"[A-Z]\w*\s*[\({]", part))})
                # `Name::Variant => "Title"` anywhere in the file: the title the front end shows.
                for v in variants:
                    tm = re.search(r"\b(?:%s|Self)::%s\b[^=\n]{0,40}=>\s*(?:t\(|tr\(|i18n::t\()?\s*\"((?:[^\"\\]|\\.)*)\"" % (re.escape(name), re.escape(v["name"])), src)
                    if tm and looks_like_label(tm.group(1)):
                        v["title"] = string_value('"' + tm.group(1) + '"') or v["title"]
                out[name] = {"file": path, "variants": variants}
    return out


WIDGETS = [
    # (kind, pattern); the label and the binding are read from the call's arguments
    ("checkbox", re.compile(r"\bcheckbox\s*\(")),
    ("toggle", re.compile(r"\btoggle_value\s*\(")),
    ("radio", re.compile(r"\bradio_value\s*\(")),
    ("option", re.compile(r"\bselectable_value\s*\(")),
    ("slider", re.compile(r"\bSlider::new\s*\(")),
    ("number", re.compile(r"\bDragValue::new\s*\(")),
    ("combo", re.compile(r"\bComboBox::(?:from_label|from_id_salt|from_id_source|new)\s*\(")),
    ("text", re.compile(r"\btext_edit_singleline\s*\(|\bTextEdit::singleline\s*\(")),
    ("textarea", re.compile(r"\btext_edit_multiline\s*\(|\bTextEdit::multiline\s*\(")),
    ("color", re.compile(r"\bcolor_edit_button_\w+\s*\(")),
    ("button", re.compile(r"(?<![\w_])(?:small_)?button\s*\(")),
    ("label", re.compile(r"(?<![\w_])(?:label|heading|strong)\s*\(")),
]
# craft::ui's widgets (craft-libs), which the Craft apps' dialogs are drawn with since WordCraft moved to them: the value
# is bound by `Bind::bound(&mut x)` or shown from `Bind::given(x)`, and the label is an argument or a `.label(…)` call
# that follows. A `ComboBox::new` with a `Bind` argument is craft's too (egui's takes none).
CRAFT_WIDGETS = [
    ("craft_checkbox", re.compile(r"\bCheckbox::new\s*\(")),
    ("craft_text", re.compile(r"\bTextField::new\s*\(")),
    ("craft_number", re.compile(r"\bNumberField::new\s*\(")),
    ("craft_choice", re.compile(r"\b(?:Select|RadioGroup)::new\s*\(")),
    ("craft_option", re.compile(r"\bRadio::new\s*\(")),
    ("craft_field", re.compile(r"\bField::new\s*\(")),
]


def binding_key(expr: str) -> str:
    """The parameter name a `&mut self.opts.radius` binding most likely stands for: its last field."""
    e = re.sub(r"^&\s*mut\s+", "", expr.strip())
    e = re.sub(r"\[[^\]]*\]|\([^)]*\)|\*", "", e)
    names = re.findall(r"[A-Za-z_]\w*", e)
    names = [n for n in names if n not in ("self", "mut", "app", "state", "s", "d", "dlg", "dialog", "opts", "options", "p", "st")]
    key = names[-1] if names else "value"
    parts = key.split("_")
    return parts[0] + "".join(p[:1].upper() + p[1:] for p in parts[1:])


def bound_key(expr: str) -> str:
    """The parameter name of a craft::ui binding: `Bind::bound(&mut self.opts.radius)`, `Bind::given(self.name.clone())`."""
    m = re.fullmatch(r"\s*Bind::\w+\s*\((.*)\)\s*", expr, re.S)
    inner = m.group(1) if m else expr
    inner = re.sub(r"(?:\s*\.\s*(?:clone|cloned|copied|to_string|to_owned|as_str|as_deref|unwrap_or_default)\s*\(\s*\))+\s*$", "", inner)
    m = re.fullmatch(r"\s*Some\s*\((.*)\)\s*", inner, re.S)
    return binding_key(m.group(1) if m else inner)


def builder_calls(body: str, i: int) -> tuple[dict, int]:
    """The builder calls after a constructor that ends before `i` (`.label(…).range(…)`), up to `.show(` or the
    expression's end: their arguments by name, and where they end."""
    calls = {}
    while True:
        bm = re.match(r"\s*\.\s*([a-z_]+)\s*\(", body[i:])
        if not bm or bm.group(1) == "show":
            return calls, i
        bend = match_close(body, i + bm.end() - 1)
        if bend < 0:
            return calls, i
        calls.setdefault(bm.group(1), body[i + bm.end():bend])
        i = bend + 1


def craft_label(expr: str):
    """The text of a craft::ui label argument (`Label::from(tl!("Size:"))`, `lab("Style:")`), without its colon, or None."""
    txt = first_string(expr) if expr else None
    txt = txt.rstrip(": ") if txt else txt
    return txt if txt and looks_like_label(txt) else None


def scan_function_widgets(body: str, known_ids: set) -> dict:
    """The widgets a function draws, in order, and the commands it names."""
    hits = []
    for kind, pat in WIDGETS + CRAFT_WIDGETS:
        for m in pat.finditer(body):
            end = match_close(body, m.end() - 1)
            if end < 0:
                continue
            args = split_args(body[m.end():end])
            if kind == "combo" and any(a.strip().startswith("Bind::") for a in args):
                kind = "craft_choice"
            hits.append((m.start(), kind, args, end))
    hits.sort(key=lambda h: h[0])
    widgets, last_label, pending_combo, pending_group, chain_end = [], "", None, None, -1
    for pos, kind, args, end in hits:
        # A craft widget's own `.label(…)` is not a label of the widget after it.
        if pos < chain_end:
            continue
        if kind.startswith("craft_"):
            calls, chain_end = builder_calls(body, end + 1)
            bind = next((n for n, a in enumerate(args) if a.strip().startswith("Bind::")), None)
            own = craft_label(args[0]) if bind != 0 and args else None
            label = own or craft_label(calls.get("label", "")) or ""
            if kind == "craft_field":
                last_label = label or last_label
                continue
            if kind == "craft_option":
                # `Radio::new("square".to_string())`: the value, without the conversion around it.
                raw = re.sub(r"(?:\s*\.\s*(?:to_string|to_owned|into)\s*\(\s*\))+\s*$", "", args[0]) if args else ""
                m = re.fullmatch(r"\s*String::from\s*\((.*)\)\s*", raw, re.S)
                value = string_value(m.group(1) if m else raw) if raw else None
                text = label or value
                target = pending_group
                if target is None:
                    target = {"kind": "choice", "label": last_label, "key": "", "options": []}
                    widgets.append(target)
                    pending_group = target
                if text and len(target["options"]) < 60:
                    target["options"].append({"label": text, "value": (value if value is not None else text)[:60]})
                continue
            w = {"kind": kind[len("craft_"):], "label": label or last_label, "key": bound_key(args[bind]) if bind is not None else "", "options": []}
            rng = re.match(r"\s*(?:f64::from\()?(-?[\d._]+)(?:f32|f64|u8|i32|u32|usize)?\)?\s*\.\.=?\s*(?:f64::from\()?(-?[\d._]+)", calls.get("range", ""))
            if rng:
                w["min"], w["max"] = rng.group(1).replace("_", ""), rng.group(2).replace("_", "")
            pending_group = w if kind == "craft_choice" else None
            pending_combo = None
            last_label = "" if w["label"] == last_label else last_label
            widgets.append(w)
            continue
        if kind == "label":
            txt = first_string(args[0]) if args else None
            if txt and looks_like_label(txt.rstrip(":")):
                last_label = txt.rstrip(": ")
            continue
        w = {"kind": kind, "label": "", "key": "", "options": []}
        if kind in ("checkbox", "toggle"):
            w["key"] = binding_key(args[0]) if args else ""
            w["label"] = (first_string(args[1]) if len(args) > 1 else None) or last_label
        elif kind in ("radio", "option"):
            text = (first_string(args[2]) if len(args) > 2 else None) or ""
            key = binding_key(args[0]) if args else ""
            value = re.sub(r"^.*::", "", args[1].strip()) if len(args) > 1 else text
            value = string_value(args[1]) if len(args) > 1 and string_value(args[1]) is not None else value
            # Options of one binding are one choice; a combo box just opened owns the options that follow it.
            target = pending_combo if pending_combo is not None and kind == "option" else next((x for x in reversed(widgets[-12:]) if x["kind"] == "choice" and x["key"] == key), None)
            if target is None:
                target = {"kind": "choice", "label": last_label, "key": key, "options": []}
                widgets.append(target)
            if not target["key"]:
                target["key"] = key
            if text and len(target["options"]) < 60:
                target["options"].append({"label": text, "value": str(value)[:60]})
            continue
        elif kind == "slider":
            w["key"] = binding_key(args[0]) if args else ""
            rng = re.match(r"\s*(-?[\d._]+)(?:f32|f64|u8|i32|u32|usize)?\s*\.\.=?\s*(-?[\d._]+)", args[1]) if len(args) > 1 else None
            if rng:
                w["min"], w["max"] = rng.group(1).replace("_", ""), rng.group(2).replace("_", "")
            tm = re.match(r"\s*\.\s*text\s*\(", body[end + 1:end + 40])
            w["label"] = (first_string(body[end + 1:end + 200]) if tm else None) or last_label
        elif kind == "number":
            w["key"] = binding_key(args[0]) if args else ""
            w["label"] = last_label
        elif kind == "combo":
            w["kind"] = "choice"
            w["label"] = (first_string(args[0]) if args and "label" in body[pos:pos + 24] else None) or last_label
            pending_combo = w
        elif kind in ("text", "textarea"):
            w["key"] = binding_key(args[0]) if args else ""
            w["label"] = last_label
        elif kind == "color":
            w["key"] = binding_key(args[0]) if args else ""
            w["label"] = last_label
        elif kind == "button":
            w["label"] = (first_string(args[0]) if args else None) or ""
            if not looks_like_label(w["label"]):
                continue
            # A command id named within the button's `if …clicked() { … }` is what the button runs.
            after = body[end:end + 400]
            cm = re.search(r'"([a-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)"', after)
            if cm and cm.group(1) in known_ids:
                w["command"] = cm.group(1)
        if kind != "combo":
            pending_combo = None if kind != "option" else pending_combo
        if kind != "button":
            last_label = "" if w["label"] == last_label else last_label
        widgets.append(w)
    ids = [i for i in dict.fromkeys(re.findall(r'"([a-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)"', body)) if i in known_ids]
    return {"widgets": [w for w in widgets if w["kind"] != "choice" or w["options"] or w["label"]], "commands": ids}


def scan_dialogs(ui_src: str, known_ids: set, limit: int) -> list[dict]:
    """Dialogs of the front end: every function under `dialogs/` (or in a file named for a dialog) that draws input widgets."""
    out = []
    for path in rust_files(ui_src):
        rel = os.path.relpath(path, ui_src).replace("\\", "/")
        in_dialogs = rel.startswith("dialogs/") or rel in ("dialogs.rs",) or "dialog" in os.path.basename(rel) or rel.startswith(("prefs", "options/", "new_document"))
        if not in_dialogs:
            continue
        src = drop_test_modules(blank_comments(read_text(path)))
        for m in re.finditer(r"\bfn\s+([a-z_][a-z0-9_]*)\s*(?:<[^>{]*>)?\s*\(", src):
            close = match_close(src, m.end() - 1)
            if close < 0:
                continue
            brace = src.find("{", close)
            semi = src.find(";", close)
            if brace < 0 or (0 <= semi < brace):
                continue
            end = match_close(src, brace)
            if end < 0 or "egui" not in src[m.start():brace] and "Ui" not in src[m.start():brace] and "ctx" not in src[m.start():brace]:
                continue
            body = src[brace:end + 1]
            got = scan_function_widgets(body, known_ids)
            inputs = [w for w in got["widgets"] if w["kind"] != "button"]
            if not inputs:
                continue
            title = None
            tm = re.search(r"(?:Window|Modal)::new\s*\(\s*(?:t\(|tr\(|i18n::t\()?\s*\"((?:[^\"\\]|\\.)*)\"", body)
            if tm:
                title = string_value('"' + tm.group(1) + '"')
            stem = os.path.splitext(os.path.basename(rel))[0]
            name = stem if m.group(1) in ("show", "ui", "draw", "body", "contents", "content", "render", "window") else f"{stem}_{m.group(1)}" if stem not in ("dialogs", "mod") else m.group(1)
            out.append({"name": name, "title": title or humanize(name), "file": rel, "function": m.group(1), "line": src.count("\n", 0, m.start()) + 1,
                        "widgets": got["widgets"], "commands": got["commands"]})
    out.sort(key=lambda d: (-len([w for w in d["widgets"] if w["kind"] != "button"]), d["file"], d["line"]))
    return out[:limit]


def scan_theme(ui_src: str) -> dict:
    """Named colours of the front end's theme, grouped by the function or constant that sets them."""
    tokens = []
    for path in rust_files(ui_src):
        base = os.path.basename(path)
        if not re.search(r"theme|palette|colors|appearance|brand", base):
            continue
        src = blank_comments(read_text(path))
        fn_starts = [(m.start(), m.group(1)) for m in re.finditer(r"\bfn\s+([a-z_0-9]+)\s*\(", src)]
        for m in re.finditer(r"\b([a-z_][a-z0-9_]*|[A-Z][A-Z0-9_]*)\s*:\s*(?:Color32\s*=\s*)?(?:egui::)?Color32::from_(?:rgb|gray)\s*\(([^)]*)\)", src):
            nums = []
            for a in m.group(2).split(","):
                a = re.sub(r"_?(u8|u32|i32)$", "", a.strip())
                try:
                    nums.append(int(a, 0))
                except ValueError:
                    nums = []
                    break
            if len(nums) == 1:
                nums = nums * 3
            if len(nums) != 3 or not all(0 <= x <= 255 for x in nums):
                continue
            owner = next((n for s, n in reversed(fn_starts) if s < m.start()), "")
            tokens.append({"name": m.group(1).lower(), "rgb": nums, "in": owner, "file": base})
    return {"tokens": tokens[:400]}


def luminance(rgb) -> float:
    return (0.2126 * rgb[0] + 0.7152 * rgb[1] + 0.0722 * rgb[2]) / 255.0


def pick_palette(theme: dict) -> dict:
    """Light and dark schemes from the theme's tokens: its accent, and the backgrounds and text of its lightest and darkest sets."""
    toks = theme["tokens"]

    def named(*names, where=None):
        for n in names:
            for t in toks:
                if t["name"] == n and (where is None or where(t)):
                    return t["rgb"]
        return None

    accent = named("accent", "accent_color", "primary", "selection", "highlight", "focus", "brand", "active")
    bgs = [t for t in toks if re.search(r"(^|_)(bg|background|panel|window|surface)(_|$)", t["name"]) and "hover" not in t["name"]]
    texts = [t for t in toks if re.fullmatch(r"text|fg|foreground|text_color|label", t["name"])]
    dark_bg = min((t["rgb"] for t in bgs), key=luminance, default=None)
    light_bg = max((t["rgb"] for t in bgs), key=luminance, default=None)
    dark_text = max((t["rgb"] for t in texts), key=luminance, default=None)
    light_text = min((t["rgb"] for t in texts), key=luminance, default=None)
    out = {"accent": accent, "found": bool(accent or bgs)}
    out["dark"] = {"background": dark_bg if dark_bg and luminance(dark_bg) < 0.35 else [22, 24, 28], "text": dark_text if dark_text and luminance(dark_text) > 0.6 else [225, 228, 232]}
    out["light"] = {"background": light_bg if light_bg and luminance(light_bg) > 0.75 else [244, 246, 249], "text": light_text if light_text and luminance(light_text) < 0.35 else [27, 31, 38]}
    return out


def scan_front_end_methods(ui_src: str) -> list[str]:
    """Control-protocol methods the desktop front end answers itself (`ui.*`, `window.*`): things no engine command does."""
    out = set()
    for path in rust_files(ui_src):
        if "control" not in path.replace("\\", "/").split("crates/ui-egui/src/")[-1]:
            continue
        for m in re.finditer(r'"((?:ui|window|panel|app)\.[A-Za-z0-9_.]+)"\s*(?:\||=>)', blank_comments(read_text(path))):
            out.add(m.group(1))
    return sorted(out)


# --------------------------------------------------------------------------------------------
# Deciding what the profile says
# --------------------------------------------------------------------------------------------

def params_mention_point(params: str) -> bool:
    head = params.split("→")[0]
    keys = set(re.findall(r'"?([A-Za-z_]\w*)"?\s*\??\s*:', head)) | set(re.findall(r"[{,]\s*([A-Za-z_]\w*)\s*\??\s*(?=[,}])", head))
    return ("x" in keys and "y" in keys) or bool(keys & {"toX", "toY", "points"}) and bool(keys & {"x", "page", "points"})


FOREIGN_PREFIX = "ui."


def classify_commands(commands: list[dict], ui_ids: set) -> dict:
    """Which commands are pointer gestures, state the app reads, or typing: the profile's named sets."""
    pointer, readers, typing = [], [], []
    for c in commands:
        cid, label = c["id"], c["label"]
        # The kit leaves `ui.` commands out (`CommandProfile.foreignPrefix`): they act on the desktop
        # front end's window. A set that named one would name a command the app does not have.
        if cid.startswith(FOREIGN_PREFIX):
            continue
        required_point = params_mention_point(c["params"]) and not re.search(r'"?\bx\b"?\s*\?', c["params"])
        if required_point and not c["menu"]:
            pointer.append(cid)
        elif not c["mutates"] and not c["menu"] and re.search(r"(\.|^)(state|status|get|list|info|inspect|query|describe|current|selection)$", cid):
            readers.append(cid)
        elif re.fullmatch(r"(text|type|edit)\.(insert|type|typeText|insertText)", cid):
            typing.append(cid)
    return {"pointer": pointer, "readers": readers, "typing": typing}


# --------------------------------------------------------------------------------------------
# Writing Kotlin
# --------------------------------------------------------------------------------------------

def kt(s: str) -> str:
    """`s` as a Kotlin string literal."""
    out = ['"']
    for ch in str(s):
        if ch == "\\":
            out.append("\\\\")
        elif ch == '"':
            out.append('\\"')
        elif ch == "$":
            out.append("\\$")
        elif ch == "\n":
            out.append("\\n")
        elif ch == "\r":
            out.append("\\r")
        elif ch == "\t":
            out.append("\\t")
        elif ord(ch) < 32 or ch in "  ":
            out.append("\\u%04x" % ord(ch))
        else:
            out.append(ch)
    out.append('"')
    return "".join(out)


KOTLIN_WORDS = {"as", "break", "class", "continue", "do", "else", "false", "for", "fun", "if", "in", "interface", "is", "null", "object", "package",
                "return", "super", "this", "throw", "true", "try", "typealias", "typeof", "val", "var", "when", "while"}


def ident(s: str, upper: bool = False) -> str:
    parts = [p for p in re.split(r"[^A-Za-z0-9]+", s) if p]
    if not parts:
        return "X" if upper else "x"
    name = "".join(p[:1].upper() + p[1:] for p in parts)
    if not upper:
        name = name[:1].lower() + name[1:]
    if name[0].isdigit():
        name = ("N" if upper else "n") + name
    return name + "_" if name in KOTLIN_WORDS else name


def kt_list(items, indent="    ", per_line=6) -> str:
    items = [kt(i) for i in items]
    if not items:
        return ""
    lines = [", ".join(items[i:i + per_line]) for i in range(0, len(items), per_line)]
    return "\n" + "".join(f"{indent}    {line},\n" for line in lines) + indent


def color_hex(rgb) -> str:
    return "Color(0xFF%02X%02X%02X)" % tuple(rgb)


def mix(a, b, t):
    return [round(a[i] + (b[i] - a[i]) * t) for i in range(3)]


def gen_profile(pkg: str, model: dict) -> str:
    sets = model["sets"]
    return f'''package {pkg}

import com.appthere.loki.kit.CommandProfile

// Generated by egui2compose from {model["repoName"]}. Edit freely: this file is the app's to keep.
// The coverage test (jvmTest) checks every id here against the engine's command list.

/** The top-level menus of the desktop front end, in its order: this app's tabs. */
val TABS: List<String> = listOf({kt_list(model["tabs"])})

/**
 * Commands a press or drag on the surface issues. Each starts in the profile's `pointerGaps`
 * (out of reach) and moves to `pointerGestures` when its gesture is built.
 */
val POINTER_GAPS: Set<String> = setOf({kt_list(sets["pointer"])})

/** Commands that only read state the app already shows; not menu entries. */
val STATE_READERS: Set<String> = setOf({kt_list(sets["readers"])})

/** Commands the keyboard issues as part of typing. */
val TYPING_COMMANDS: Set<String> = setOf({kt_list(sets["typing"])})

/** What this app tells Loki Kit about its engine's commands. */
val PROFILE = CommandProfile(
    tabs = TABS,
    pointerGaps = POINTER_GAPS,
    typing = TYPING_COMMANDS,
    stateReaders = STATE_READERS,
)
'''


def gen_theme(pkg: str, model: dict) -> str:
    pal = model["palette"]
    accent = pal["accent"] or [31, 111, 197]
    lb, lt, db, dt = pal["light"]["background"], pal["light"]["text"], pal["dark"]["background"], pal["dark"]["text"]
    # A light surface wants a darker accent and a dark one a lighter, so the accent reads on both.
    acc_light = accent if luminance(accent) < 0.55 else mix(accent, [0, 0, 0], 0.35)
    acc_dark = accent if luminance(accent) > 0.45 else mix(accent, [255, 255, 255], 0.45)
    note = "read from the desktop front end's theme" if pal["found"] else "a neutral default: the desktop theme's colours were not found"
    return f'''package {pkg}

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Generated by egui2compose: {note}.
// The accent is the desktop app's; the surfaces are derived from its backgrounds. Tune by eye.

val LightColors = lightColorScheme(
    primary = {color_hex(acc_light)},
    onPrimary = Color.White,
    primaryContainer = {color_hex(mix(lb, acc_light, 0.18))},
    onPrimaryContainer = {color_hex(mix(lt, acc_light, 0.3))},
    secondaryContainer = {color_hex(mix(lb, acc_light, 0.14))},
    onSecondaryContainer = {color_hex(lt)},
    background = {color_hex(lb)},
    onBackground = {color_hex(lt)},
    surface = {color_hex(mix(lb, [255, 255, 255], 0.4))},
    onSurface = {color_hex(lt)},
    surfaceVariant = {color_hex(mix(lb, lt, 0.08))},
    onSurfaceVariant = {color_hex(mix(lt, lb, 0.25))},
    surfaceContainerLowest = Color.White,
    surfaceContainer = {color_hex(mix(lb, lt, 0.04))},
    surfaceContainerHigh = {color_hex(mix(lb, lt, 0.07))},
    outline = {color_hex(mix(lt, lb, 0.45))},
    outlineVariant = {color_hex(mix(lb, lt, 0.16))},
)

val DarkColors = darkColorScheme(
    primary = {color_hex(acc_dark)},
    onPrimary = {color_hex(mix(db, [0, 0, 0], 0.2))},
    primaryContainer = {color_hex(mix(db, acc_dark, 0.3))},
    onPrimaryContainer = {color_hex(mix(dt, acc_dark, 0.2))},
    secondaryContainer = {color_hex(mix(db, acc_dark, 0.22))},
    onSecondaryContainer = {color_hex(dt)},
    background = {color_hex(db)},
    onBackground = {color_hex(dt)},
    surface = {color_hex(mix(db, [255, 255, 255], 0.04))},
    onSurface = {color_hex(dt)},
    surfaceVariant = {color_hex(mix(db, dt, 0.12))},
    onSurfaceVariant = {color_hex(mix(dt, db, 0.25))},
    surfaceContainerLowest = {color_hex(mix(db, [0, 0, 0], 0.3))},
    surfaceContainer = {color_hex(mix(db, dt, 0.06))},
    surfaceContainerHigh = {color_hex(mix(db, dt, 0.1))},
    outline = {color_hex(mix(dt, db, 0.45))},
    outlineVariant = {color_hex(mix(db, dt, 0.2))},
)
'''


def gen_workspace(pkg: str, model: dict) -> str:
    panels, tools = model["panels"], model["tools"]
    prow = "".join(f'    Panel({kt(p["name"])}, {kt(p["title"])}, {kt(p.get("source") or "")}),\n' for p in panels)
    trow = "".join(f'    Tool({kt(t["name"])}, {kt(t["title"])}, {kt(t.get("command") or "")}),\n' for t in tools)
    return f'''package {pkg}

// Generated by egui2compose from the desktop front end's panel and tool enums.

/**
 * A panel of the desktop front end. [source] is the engine command whose answer lists what the
 * panel shows, when one was found by name; empty means the panel is drawn by hand on the desktop
 * and has to be built here (see REPORT.md).
 */
class Panel(val id: String, val title: String, val source: String)

/** A tool of the desktop front end. [command] is the engine command that picks it up, when one was found by name. */
class Tool(val id: String, val title: String, val command: String)

val PANELS: List<Panel> = listOf(
{prow})

val TOOLS: List<Tool> = listOf(
{trow})
'''


def field_decl(i: int, w: dict) -> str:
    k = w["kind"]
    if k in ("checkbox", "toggle"):
        return f"    var f{i} by remember {{ mutableStateOf(false) }}\n"
    if k == "slider":
        lo = w.get("min", "0")
        return f"    var f{i} by remember {{ mutableStateOf({float_lit(lo)}) }}\n"
    return f'    var f{i} by remember {{ mutableStateOf("") }}\n'


def float_lit(s: str) -> str:
    try:
        return repr(float(s)) + "f"
    except ValueError:
        return "0f"


def field_ui(i: int, w: dict) -> str:
    k, label = w["kind"], w["label"] or humanize(w["key"] or "Value")
    if k in ("checkbox", "toggle"):
        return f'''            Row(Modifier.fillMaxWidth().clickable {{ f{i} = !f{i} }}, verticalAlignment = Alignment.CenterVertically) {{
                Checkbox(f{i}, {{ f{i} = it }})
                Text({kt(label)})
            }}
'''
    if k == "slider":
        lo, hi = float_lit(w.get("min", "0")), float_lit(w.get("max", "1"))
        return f'''            Text({kt(label)} + ": " + (kotlin.math.round(f{i} * 100f) / 100f), style = MaterialTheme.typography.labelLarge)
            Slider(f{i}, {{ f{i} = it }}, valueRange = minOf({lo}, {hi})..maxOf({lo}, {hi}))
'''
    if k == "choice" and w["options"]:
        chips = "".join(f"                FilterChip(f{i} == {kt(o['value'])}, {{ f{i} = {kt(o['value'])} }}, label = {{ Text({kt(o['label'])}) }})\n" for o in w["options"][:40])
        return f'''            Text({kt(label)}, style = MaterialTheme.typography.labelLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {{
{chips}            }}
'''
    lines = "false" if k == "textarea" else "true"
    kb = ", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)" if k == "number" else ""
    return f"            OutlinedTextField(f{i}, {{ f{i} = it }}, label = {{ Text({kt(label)}) }}, singleLine = {lines}{kb}, modifier = Modifier.fillMaxWidth())\n"


def field_put(i: int, w: dict) -> str:
    k, key = w["kind"], w["key"] or f"field{i}"
    if k in ("checkbox", "toggle", "slider"):
        return f"                put({kt(key)}, f{i})\n"
    if k == "number":
        return f"                f{i}.trim().replace(',', '.').toDoubleOrNull()?.let {{ put({kt(key)}, it) }}\n"
    return f"                if (f{i}.isNotBlank()) put({kt(key)}, f{i})\n"


def own_command(d: dict) -> str:
    """The command the desktop dialog's own button runs, when the reader found it by name; else ''."""
    buttons = [w for w in d["widgets"] if w["kind"] == "button"]
    return next((b["command"] for b in buttons if b.get("command")), None) or (d["commands"][0] if d["commands"] else "")


def dialog_target(d: dict, by_id: dict, overrides: dict) -> tuple[str, str]:
    """What a dialog in the menu does: ("own", cmd) its OK runs cmd; ("form", cmd) it opens cmd's form from the
    engine's params doc (cmd named in dialog-commands.json); ("hidden", "") it has no command, so it stays out of
    the menu. A dialog whose OK would run nothing must never be offered: the reader emits helper widgets (rows,
    fields, checkboxes) as dialogs and guesses their field names, so a missing command is the common case."""
    name = ident(d["name"], upper=True)
    own = own_command(d)
    if own:
        return "own", own
    cmd = overrides.get(name, "")
    if cmd and cmd in by_id:
        return "form", cmd
    return "hidden", ""


def load_dialog_commands(path: str | None, by_id: dict, notes: list[str]) -> dict:
    """`dialog-commands.json`: {"DialogName": "engine.command"}, kept beside the generated project so a
    regeneration keeps the hand-checked bindings. A name pointing at a command the engine lacks is dropped."""
    if not path or not os.path.isfile(path):
        return {}
    with open(path, encoding="utf-8") as f:
        raw = json.load(f)
    out = {}
    for k, v in raw.items():
        if v in by_id:
            out[k] = v
        else:
            notes.append(f"{os.path.basename(path)}: {k} names {v}, which the engine does not list; the dialog stays hidden.")
    return out


def gen_dialog(pkg: str, d: dict, by_id: dict) -> str:
    inputs = [w for w in d["widgets"] if w["kind"] != "button"]
    buttons = [w for w in d["widgets"] if w["kind"] == "button"]
    fn = ident(d["name"], upper=True) + "Dialog"
    command = own_command(d)
    doc = by_id.get(command, {}).get("params", "")
    decls = "".join(field_decl(i, w) for i, w in enumerate(inputs))
    body = "".join(field_ui(i, w) for i, w in enumerate(inputs))
    puts = "".join(field_put(i, w) for i, w in enumerate(inputs))
    extra = "".join(f"            // egui button {kt(b['label'])}" + (f" runs {b['command']}" if b.get("command") else "") + "\n" for b in buttons if b["label"] not in ("OK", "Cancel", "Close"))
    run = f"onRun({kt(command)}, params)" if command else "/* TODO: which command this dialog runs was not found */"
    return f'''package {pkg}.dialogs

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.appthere.loki.kit.SheetDialog
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * {d["title"]}: translated from `{d["file"]}` (fn `{d["function"]}`, line {d["line"]}) by egui2compose.
 *
 * The controls and their order are the desktop dialog's. NOT translated: the starting values (the
 * desktop reads them from its own state), anything it draws by hand, and enabling rules. The
 * parameter names are guessed from the Rust fields each control was bound to: check them against
 * the command's params doc before trusting OK.
 *   command: {command or "(not found)"}
 *   params:  {doc[:300].replace("*/", "* /") if doc else "(unknown)"}
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun {fn}(onRun: (command: String, params: JsonObject) -> Unit, onDismiss: () -> Unit) {{
{decls}    SheetDialog(
        {kt(d["title"])}, "", onDismiss,
        buttons = {{
            TextButton(onClick = onDismiss) {{ Text("Cancel") }}
            TextButton(onClick = {{
                val params = buildJsonObject {{
{puts}                }}
                {run}
                onDismiss()
            }}) {{ Text("OK") }}
        }},
    ) {{
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {{
{body}{extra}        }}
    }}
}}
'''


# Lucide icons (com.composables:icons-lucide-cmp, ISC; the kit's version) for the commands the Craft
# engines share, so every generated app shows the same glyph for the same action as Loki Text does.
# Every name here exists in that package (checked against it; the Kotlin build fails otherwise).
# A command with an icon and nothing to ask is a button in the command bar; the rest stay named
# menu entries, so a wrong guess costs a glyph, never a command.
ICON_EXACT = {
    "file.new": "FilePlus", "file.export": "Download", "file.properties": "Info", "file.options": "Settings",
    "select.all": "SquareDashedMousePointer", "edit.selectAll": "SquareDashedMousePointer",
    "slide.new": "SquarePlus", "layer.new": "SquarePlus", "layer.new.layer": "SquarePlus", "artboard.new": "Frame",
    "shape.insert": "Shapes", "insert.shape": "Shapes", "insert.icon": "Smile", "insert.icons": "Smile",
    "insert.video": "Video", "insert.audio": "Music", "insert.dateTime": "Calendar", "insert.slideNumber": "Hash",
    "image.adjustments.invert": "Contrast", "image.adjustments.brightnessContrast": "SunMedium",
}
ICON_SUFFIX = {
    "undo": "Undo2", "redo": "Redo2", "cut": "Scissors", "copy": "Copy", "paste": "ClipboardPaste",
    "open": "FolderOpen", "save": "Save", "saveAs": "SaveAll", "print": "Printer",
    "find": "Search", "findReplace": "Replace", "replace": "Replace",
    "bold": "Bold", "italic": "Italic", "underline": "Underline", "strikethrough": "Strikethrough",
    "superscript": "Superscript", "subscript": "Subscript",
    "alignLeft": "TextAlignStart", "alignCenter": "TextAlignCenter", "alignRight": "TextAlignEnd", "justify": "TextAlignJustify",
    "increaseIndent": "ListIndentIncrease", "indent": "ListIndentIncrease", "decreaseIndent": "ListIndentDecrease", "outdent": "ListIndentDecrease",
    "bullets": "List", "numbering": "ListOrdered",
    "increaseFontSize": "AArrowUp", "decreaseFontSize": "AArrowDown", "grow": "AArrowUp", "shrink": "AArrowDown",
    "bringToFront": "BringToFront", "sendToBack": "SendToBack", "bringForward": "ArrowUpFromLine", "sendBackward": "ArrowDownToLine",
    "group": "Group", "groupLayers": "Group", "ungroup": "Ungroup",
    "flipHorizontal": "FlipHorizontal2", "flipVertical": "FlipVertical2", "flipCanvasHorizontal": "FlipHorizontal2", "flipCanvasVertical": "FlipVertical2",
    "rotateLeft": "RotateCcw", "rotateRight": "RotateCw", "90ccw": "RotateCcw", "90cw": "RotateCw",
    "duplicate": "CopyPlus", "delete": "Trash2", "lock": "Lock", "unlockAll": "LockOpen", "hide": "EyeOff", "showAll": "Eye",
    "sortAscending": "ArrowDownAZ", "sortDescending": "ArrowDownZA", "filter": "Funnel", "clearFilter": "FunnelX",
    "autoSum": "Sigma", "insertFunction": "SquareFunction", "wrapText": "TextWrap", "percent": "Percent",
    "increaseDecimal": "DecimalsArrowRight", "decreaseDecimal": "DecimalsArrowLeft",
    "mergeCenter": "TableCellsMerge", "mergeCells": "TableCellsMerge", "unmergeCells": "TableCellsSplit",
    "insertRows": "BetweenHorizontalStart", "insertColumns": "BetweenVerticalStart",
    "zoomIn": "ZoomIn", "zoomOut": "ZoomOut", "freezePanes": "Snowflake", "crop": "Crop",
    "formatPainter": "Paintbrush", "painter": "Paintbrush", "fill": "PaintBucket",
    "newComment": "MessageSquarePlus", "newNote": "StickyNote",
    "picture": "Image", "chart": "ChartColumn", "table": "Table", "textBox": "TextCursorInput", "link": "Link", "hyperlink": "Link",
    "mergeDown": "Merge", "flattenImage": "Layers",
}
# A tool's glyph by the first word of its name or title found here (order matters: "Magic Wand"
# before "magic", "Polygonal Lasso" by "lasso").
TOOL_ICONS = [
    ("artboard", "Frame"), ("marquee", "SquareDashed"), ("lasso", "Lasso"), ("wand", "Wand"), ("crop", "Crop"),
    ("eyedropper", "Pipette"), ("sampler", "Pipette"), ("move", "Move"), ("select", "MousePointer2"),
    ("heal", "Bandage"), ("patch", "Bandage"), ("stamp", "Stamp"), ("clone", "Stamp"), ("brush", "Brush"), ("pencil", "Pencil"),
    ("eraser", "Eraser"), ("gradient", "Blend"), ("bucket", "PaintBucket"), ("blur", "Droplet"), ("sharpen", "Triangle"),
    ("dodge", "Sun"), ("burn", "Flame"), ("sponge", "Droplets"), ("text", "Type"), ("type", "Type"), ("pen", "PenTool"),
    ("path", "Spline"), ("rect", "Square"), ("ellipse", "Circle"), ("shape", "Shapes"), ("hand", "Hand"), ("zoom", "ZoomIn"),
    ("ink", "PenLine"), ("slice", "Slice"), ("ruler", "Ruler"), ("note", "StickyNote"), ("count", "Hash"), ("rotate", "RotateCw"),
]


def icon_for(cid: str):
    """The Lucide name for a command id, or None."""
    if cid in ICON_EXACT:
        return ICON_EXACT[cid]
    return ICON_SUFFIX.get(cid.rsplit(".", 1)[-1])


def tool_icon(name: str, title: str):
    words = (name + " " + title).lower()
    return next((icon for key, icon in TOOL_ICONS if key in words), None)


def gen_icons(pkg: str, model: dict) -> str:
    ids = [c["id"] for c in model["commands"] if not c["id"].startswith(FOREIGN_PREFIX)]
    cmd = [(i, icon_for(i)) for i in ids if icon_for(i)]
    tools = [(t["name"], tool_icon(t["name"], t["title"])) for t in model["tools"] if tool_icon(t["name"], t["title"])]
    names = sorted({n for _, n in cmd} | {n for _, n in tools})
    imports = "".join(f"import com.composables.icons.lucide.{n}\n" for n in names)
    crow = "".join(f"    {kt(i)} -> Lucide.{n}\n" for i, n in cmd)
    trow = "".join(f"    {kt(i)} -> Lucide.{n}\n" for i, n in tools)
    has = lambda i: any(c == i for c, _ in cmd)
    undo = next((i for i in ("edit.undo", "history.undo") if has(i)), "")
    redo = next((i for i in ("edit.redo", "history.redo") if has(i)), "")
    return f"""package {pkg}

// Generated by egui2compose: Lucide icons for the commands and tools this engine shares with the
// other Craft apps (the same glyph as in Loki Text for the same action). Edit freely; the coverage
// test checks every id here is still one of the engine's.

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
{imports}
/** A command's icon, or null: a command without one is a named menu entry. */
fun commandIcon(id: String): ImageVector? = when (id) {{
{crow}    else -> null
}}

/** A tool's icon by its id in [TOOLS], or null. */
fun toolIcon(id: String): ImageVector? = when (id) {{
{trow}    else -> null
}}

/** The ids above that are engine commands, for the coverage test. */
val ICON_COMMANDS: Set<String> = setOf({kt_list([i for i, _ in cmd])})

/** Undo and Redo, shown beside the menu at every width when the engine has them. */
const val UNDO_COMMAND = {kt(undo)}
const val REDO_COMMAND = {kt(redo)}

@Composable
fun CommandIcon(id: String, size: Dp = 18.dp) {{
    val icon = commandIcon(id) ?: return
    Icon(icon, contentDescription = null, modifier = Modifier.size(size))
}}
"""


def chrome_of(model: dict, choice: str) -> str:
    """`workspace` (menu bar, tools, dock: the art apps) or `ribbon` (the document apps)."""
    if choice in ("ribbon", "workspace"):
        return choice
    # The desktop front ends with a ribbon have a Home tab (WordCraft, GridCraft, DeckCraft); those
    # with a menu bar, tools and panels (PhotoCraft, VectorCraft…) have none.
    return "ribbon" if "Home" in model["tabs"] else "workspace"


def gen_app_parts(pkg: str, model: dict) -> str:
    ids = {c["id"] for c in model["commands"]}
    state = next((i for i in ("document.inspect", "doc.inspect") if i in ids), "")
    return f"""package {pkg}

// Written ONCE by egui2compose for an app with the art workspace (menu bar, tools, dock), and never
// written again: this file is the app's own. It says what the generic workspace cannot know: which
// command describes the document, which panels the dock has and what they draw, how a tool is
// picked, and what the status bar says. The defaults below work for any engine; replace them.

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.appthere.loki.kit.DockPanel
import com.appthere.loki.kit.EngineClient
import com.appthere.loki.kit.PaneContent
import com.appthere.loki.kit.PaneList
import com.appthere.loki.kit.PaneRow
import com.appthere.loki.kit.RailTool
import com.appthere.loki.kit.describeResult
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.SlidersHorizontal
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/**
 * Read after every change. The answers reach every function here as `state`, an object keyed by
 * command id ({{"document.inspect": {{…}}}}), and feed the panels, the document tab and the status bar.
 */
val STATE_COMMANDS: List<String> = listOf({kt(state) if state else ""})

/** The document's description: the first state command's answer. */
fun docOf(state: JsonElement?): JsonElement? = STATE_COMMANDS.firstOrNull()?.let {{ (state as? JsonObject)?.get(it) }}

/** Commands this file runs, so the coverage test checks the engine still has them. */
val PANEL_COMMANDS: Set<String> = emptySet()

/** The panel open at the start (null: the dock starts collapsed). */
val FIRST_PANEL: String? = "properties"

/** Panels that share a column, shown as tabs together. */
val PANEL_GROUPS: List<List<String>> = emptyList()

private fun JsonElement?.str(key: String): String? = ((this as? JsonObject)?.get(key) as? JsonPrimitive)?.contentOrNull

fun documentTitle(state: JsonElement?): String = docOf(state).str("name") ?: docOf(state).str("title") ?: APP_NAME

fun documentDirty(state: JsonElement?): Boolean = ((docOf(state) as? JsonObject)?.get("dirty") as? JsonPrimitive)?.booleanOrNull == true

fun statusSegments(state: JsonElement?): List<String> = emptyList()

/** The tool palette, read once (from the engine, if it lists its tools). */
fun loadTools(engine: EngineClient): List<RailTool> = TOOLS.map {{ RailTool(it.id, it.title, icon = toolIcon(it.id)) }}

/** The engine command that picks up tool [id], or null when the tool is the front end's own. */
fun toolCommand(id: String): Pair<String, JsonObject>? =
    TOOLS.firstOrNull {{ it.id == id }}?.command?.takeIf {{ it.isNotEmpty() }}?.let {{ it to JsonObject(emptyMap()) }}

/** The tool in hand according to the engine, when it says. */
fun toolInHand(state: JsonElement?): String? = null

/** The options bar under the menus: the tool in hand and its options. */
@Composable
fun OptionsBar(tool: String, tools: List<RailTool>, state: JsonElement?, run: (String, JsonObject) -> Unit) {{
    val name = tools.flatMap {{ listOf(it) + it.alternates }}.firstOrNull {{ it.id == tool }}?.label ?: tool
    Row(Modifier.fillMaxWidth().height(36.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {{
        Text(name, style = MaterialTheme.typography.labelLarge)
    }}
}}

/** Under the tools: colour swatches, say. */
@Composable
fun ToolFooter(state: JsonElement?, run: (String, JsonObject) -> Unit) {{}}

/** Entries the app adds to its File menu (Open, Save… where the engine has them on no menu). None by default. */
val APP_ACTIONS: List<com.appthere.loki.kit.RibbonItem> = emptyList()
val APP_ACTION_IDS: Set<String> = APP_ACTIONS.map {{ it.id }}.toSet()

fun withAppActions(tabs: List<com.appthere.loki.kit.RibbonTab>): List<com.appthere.loki.kit.RibbonTab> = com.appthere.loki.kit.addToFileMenu(tabs, APP_ACTIONS)

/** Runs one of [APP_ACTIONS] (off the UI thread: it may wait on a file picker). */
suspend fun appAction(id: String, state: JsonElement?, io: com.appthere.loki.kit.FileIo) {{}}

/** The dock. The default shows what the state command answers, as lines. */
fun dockPanels(state: JsonElement?, revision: Int, run: (String, JsonObject) -> Unit): List<DockPanel> = listOf(
    DockPanel("properties", "Properties", Lucide.SlidersHorizontal) {{ m ->
        val rows = describeResult(docOf(state)).map {{ PaneRow(it.name.ifEmpty {{ it.value }}, if (it.name.isEmpty()) "" else it.value) }}
        PaneList("Properties", PaneContent(rows, "Nothing to show."), "", {{}}, {{}}, m)
    }},
)
"""


def gen_dialog_index(pkg: str, dialogs: list[dict], by_id: dict | None = None, overrides: dict | None = None) -> str:
    by_id, overrides = by_id or {}, overrides or {}
    def row(d: dict) -> str:
        kind, cmd = dialog_target(d, by_id, overrides)
        extra = {"own": "", "form": f", command = {kt(cmd)}", "hidden": ", hidden = true"}[kind]
        return f"    TranslatedDialog({kt(d['title'])}, {kt(d['file'])}{extra}) {{ onRun, onDismiss -> {ident(d['name'], upper=True)}Dialog(onRun, onDismiss) }},\n"
    rows = "".join(row(d) for d in dialogs)
    return f'''package {pkg}.dialogs

import androidx.compose.runtime.Composable
import kotlinx.serialization.json.JsonObject

// Generated by egui2compose: the dialogs translated from the desktop front end, for the app to
// open from wherever each belongs (a group's launcher, a menu entry, an engine request).

/**
 * [command] set: the menu opens that command's form (built from the engine's params doc) instead of [show].
 * [hidden]: the desktop dialog has no command to run, so the menu leaves it out; [show] is kept for when one is bound
 * (name it in dialog-commands.json and regenerate).
 */
class TranslatedDialog(val title: String, val source: String, val command: String? = null, val hidden: Boolean = false, val show: @Composable (onRun: (String, JsonObject) -> Unit, onDismiss: () -> Unit) -> Unit)

val TRANSLATED_DIALOGS: List<TranslatedDialog> = listOf(
{rows})
'''


RIBBON_LAYOUT = r'''    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
        val sizeClass = if (maxWidth < 600.dp) SizeClass.Compact else if (maxWidth < 900.dp) SizeClass.Medium else SizeClass.Expanded
        Column(Modifier.fillMaxSize()) {
            CommandBar(
                ribbon, disabled, on,
                hasIcon = { commandIcon(it) != null },
                icon = { CommandIcon(it) },
                leading = {
                    AppMenu(themeChoice, setTheme, onDialog = { d -> val c = d.command?.let { byId[it] }; if (c != null) form = c else dialog = d })
                    // Undo and Redo at every width, as in Loki Text.
                    for (id in listOf(UNDO_COMMAND, REDO_COMMAND)) byId[id]?.let { c ->
                        IconButton(onClick = { run(id) }, enabled = id !in disabled, modifier = Modifier.size(36.dp)) {
                            commandIcon(id)?.let { Icon(it, contentDescription = c.label, modifier = Modifier.size(18.dp)) }
                        }
                    }
                    IconButton(onClick = { showCommands = true }, modifier = Modifier.size(36.dp)) { Icon(Lucide.Search, contentDescription = "Search all commands", modifier = Modifier.size(18.dp)) }
                },
                // A wide window shows the whole tab, as Loki Text's ribbon does.
                expanded = sizeClass == SizeClass.Expanded,
                onRun = ::run,
            )
            // A smaller window moves a feature, it never removes one: tools and panels go above the surface.
            if (sizeClass == SizeClass.Compact) {
                ToolStrip(tool, horizontal = true) { t -> tool = t.id; if (t.command.isNotEmpty()) run(t.command) }
                PanelChips(openPanel) { openPanel = if (openPanel == it) null else it }
                openPanel?.let { p -> PanelView(p, revision, { cmd -> onEngine { execute(cmd) }.getOrNull() }, { openPanel = null }, Modifier.fillMaxWidth().height(260.dp)) }
            }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (sizeClass != SizeClass.Compact) ToolStrip(tool, horizontal = false) { t -> tool = t.id; if (t.command.isNotEmpty()) run(t.command) }
                surface(revision, Modifier.weight(1f).fillMaxHeight())
                if (sizeClass != SizeClass.Compact && PANELS.isNotEmpty()) {
                    Column(Modifier.width(320.dp).fillMaxHeight()) {
                        PanelChips(openPanel) { openPanel = if (openPanel == it) null else it }
                        openPanel?.let { p -> PanelView(p, revision, { cmd -> onEngine { execute(cmd) }.getOrNull() }, { openPanel = null }, Modifier.fillMaxWidth().weight(1f)) }
                    }
                }
            }
            HorizontalDivider()
            Text(
                status.ifEmpty { "${catalog.size} commands" }, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (status.isEmpty()) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.error, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    }'''
WORKSPACE_STATE = r'''    // The art workspace's own state: what the state command last answered, the tool palette, the open panel.
    var railTools by remember { mutableStateOf<List<RailTool>>(emptyList()) }
    var dockOpen by remember { mutableStateOf<String?>(FIRST_PANEL) }
    LaunchedEffect(engine) { railTools = onEngine { loadTools(this) }.getOrDefault(emptyList()) }
    // What the canvas's tools get: the tool in hand, the state, and the engine (each call on the lock, off the UI thread).
    val workspace = WorkspaceContext(
        tool, state, revision,
        run = { id, params, then ->
            scope.launch {
                val r = onEngine { execute(id, params) }
                r.onSuccess { revision++ }.onFailure { status = (it as? EngineException)?.message ?: it.message ?: "error" }
                then(r.getOrNull())
            }
        },
        // A question for the engine (what is under this point?), not an action: a "no" is an answer, not an error to show.
        call = { method, params, then ->
            scope.launch { then(onEngine { call(method, params) }.getOrNull()) }
        },
        refresh = { revision++ },
        status = { status = it },
    )
    LaunchedEffect(revision) {
        // `{command: answer}` for each state command; one that fails is left out.
        state = onEngine { JsonObject(STATE_COMMANDS.mapNotNull { c -> runCatching { c to execute(c) }.getOrNull() }.toMap()) }.getOrNull()
        toolInHand(state)?.let { tool = it }
    }
'''
WORKSPACE_LAYOUT = r'''    val pickTool: (RailTool) -> Unit = { t -> tool = t.id; toolCommand(t.id)?.let { (id, params) -> runWith(id, params) } }
    // Every chord a command or a tool answers to: a command's shortcut first, then the tools' letters.
    val keys = remember(shortcuts, railTools) {
        shortcuts + railTools.flatMap { listOf(it) + it.alternates }.mapNotNull { t -> parseChord(t.shortcut)?.let { it to TOOL_KEY + t.id } }.filter { it.first !in shortcuts }
    }
    // On a phone or tablet the menus open from one button as a sheet; on the desktop they are a menu bar.
    val sheet = remember { MenuSheetState() }
    val bigTargets = if (isTouchPlatform) 44.dp else 36.dp
    val quickActions: @Composable () -> Unit = {
        for (id in listOf(UNDO_COMMAND, REDO_COMMAND)) byId[id]?.let { c ->
            IconButton(onClick = { run(id) }, enabled = id !in disabled, modifier = Modifier.size(bigTargets)) {
                commandIcon(id)?.let { Icon(it, contentDescription = c.label, modifier = Modifier.size(18.dp)) }
            }
        }
        IconButton(onClick = { showCommands = true }, modifier = Modifier.size(bigTargets)) { Icon(Lucide.Search, contentDescription = "Search all commands", modifier = Modifier.size(18.dp)) }
    }
    CanvasWorkspace(
        menuBar = {
            if (isTouchPlatform) {
                TouchTopBar(
                    sheet, documentTitle(state), documentDirty(state), hasFileMenu = ribbon.any { it.name == "File" },
                    trailing = { quickActions(); AppMenu(themeChoice, setTheme, onDialog = { d -> val c = d.command?.let { byId[it] }; if (c != null) form = c else dialog = d }, settingsIcon = true) },
                )
            } else {
                MenuBar(
                    ribbon, disabled, on, hasIcon = { commandIcon(it) != null }, icon = { CommandIcon(it) }, onRun = ::run,
                    leading = { AppMenu(themeChoice, setTheme, onDialog = { d -> val c = d.command?.let { byId[it] }; if (c != null) form = c else dialog = d }) },
                    title = documentTitle(state),
                    trailing = quickActions,
                )
            }
        },
        overlay = { compact ->
            if (isTouchPlatform) MenuSheet(sheet, ribbon, disabled, on, hasIcon = { commandIcon(it) != null }, icon = { CommandIcon(it) }, onRun = ::run, compact = compact)
        },
        optionsBar = { OptionsBar(tool, railTools, state, ::runWith) },
        tools = { vertical ->
            ToolRail(railTools, tool, vertical, onPick = pickTool, footer = { ToolFooter(state, ::runWith) })
        },
        document = { DocumentTab(documentTitle(state), documentDirty(state)) },
        canvas = { m -> CompositionLocalProvider(LocalWorkspace provides workspace) { surface(revision, m) } },
        panels = dockPanels(state, revision, ::runWith),
        openPanel = dockOpen,
        onOpenPanel = { dockOpen = it },
        statusBar = { StatusBar(statusSegments(state), status, isError = status.isNotEmpty()) },
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing)
            // With a keyboard: the engine's shortcuts run its commands, a tool's letter picks it up.
            .shortcutKeys(keys, revision) { id ->
                if (id.startsWith(TOOL_KEY)) railTools.flatMap { listOf(it) + it.alternates }.firstOrNull { it.id == id.removePrefix(TOOL_KEY) }?.let(pickTool)
                else if (id !in disabled) run(id)
            },
        panelGroups = PANEL_GROUPS,
    )'''

WS_APP_ACTION = r'''if (id in APP_ACTION_IDS) {
            val io = FileIo(
                pick = { save, name -> if (save) saveAs(name) else pickFile(false) },
                publish = publishFile,
                call = { method, params -> onEngine { call(method, params) }.onFailure { status = (it as? EngineException)?.message ?: it.message ?: "error" }.getOrNull() },
                refresh = { revision++ },
                status = { status = it },
            )
            scope.launch { withContext(Dispatchers.Default) { appAction(id, state, io) } }
            return
        }'''

APP_KT = r'''package __PKG__

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.appthere.loki.kit.AllCommandsDialog
import com.appthere.loki.kit.CommandBar
import com.appthere.loki.kit.CanvasWorkspace
import com.appthere.loki.kit.FileIo
import com.appthere.loki.kit.LocalWorkspace
import com.appthere.loki.kit.WorkspaceContext
import androidx.compose.runtime.CompositionLocalProvider
import com.appthere.loki.kit.DocumentTab
import com.appthere.loki.kit.MenuBar
import com.appthere.loki.kit.StatusBar
import com.appthere.loki.kit.ToolRail
import com.appthere.loki.kit.RailTool
import com.appthere.loki.kit.CommandFormDialog
import com.appthere.loki.kit.CommandInfo
import com.appthere.loki.kit.CraftTheme
import com.appthere.loki.kit.craftTypography
import com.appthere.loki.kit.EngineClient
import com.appthere.loki.kit.EngineException
import com.appthere.loki.kit.EngineTransport
import com.appthere.loki.kit.PaneContent
import com.appthere.loki.kit.PaneList
import com.appthere.loki.kit.PaneRow
import com.appthere.loki.kit.ResultDialog
import com.appthere.loki.kit.RibbonTab
import com.appthere.loki.kit.describeResult
import com.appthere.loki.kit.parseCommands
import com.appthere.loki.kit.parseRibbon
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Menu
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.Settings
import com.appthere.loki.kit.MenuSheet
import com.appthere.loki.kit.MenuSheetState
import com.appthere.loki.kit.TouchTopBar
import com.appthere.loki.kit.isTouchPlatform
import com.appthere.loki.kit.parseChord
import com.appthere.loki.kit.shortcutKeys
import __PKG__.dialogs.TRANSLATED_DIALOGS
import __PKG__.dialogs.TranslatedDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Generated by egui2compose as the app's first shell. It is the app's to keep and change.
//
// What works as generated: every engine command is on the command bar or in the all-commands
// list; one that needs values opens a form built from its params doc; one that reports shows its
// answer; panels and tools from the desktop front end are listed; light, dark and system themes.
// What is a placeholder: the SURFACE (see [surface]) and whatever REPORT.md lists as not translated.

const val APP_NAME = __NAME__

/** The theme the app opens with: dark for an art app, as its desktop opens; else the system's. */
const val START_THEME = __THEME__

/** In the shortcut map, a tool (by its id) rather than a command. */
private const val TOOL_KEY = "tool:"

/** How much room the window gives: a phone, a tablet, a desktop. From the window's width, not the device. */
enum class SizeClass { Compact, Medium, Expanded }

/** `{"disabled": {id: reason}, "on": [id…]}` from `loki.commandState`; anything else is "nothing disabled, nothing on". */
private fun parseState(e: JsonElement?): Pair<Map<String, String>, Set<String>> {
    val o = e as? JsonObject ?: return emptyMap<String, String>() to emptySet()
    val disabled = (o["disabled"] as? JsonObject).orEmpty().mapNotNull { (id, why) -> (why as? JsonPrimitive)?.contentOrNull?.let { id to it } }.toMap()
    val on = (o["on"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
    return disabled to on
}

/**
 * The app. [transport] is the engine's one JSON call (the platform binding, or [FixtureTransport]
 * to look at the UI with no engine). [surface] draws the document: the page, canvas or timeline the
 * engine renders. It gets a number that changes after every command, to re-render on.
 */
@Composable
fun App(
    transport: EngineTransport,
    pickFile: (save: Boolean) -> String? = { null },
    /** A place to save a new file, starting from [suggestedName] (a native "Save As" or "Create document" picker); null when cancelled. */
    saveAs: (suggestedName: String) -> String? = { pickFile(true) },
    /** After the engine wrote [path]: copy it to where the person chose (Android's content URIs), if anywhere. */
    publishFile: (path: String) -> Unit = {},
    surface: @Composable (revision: Int, modifier: Modifier) -> Unit = { _, modifier -> SurfacePlaceholder(modifier) },
) = CraftTheme(LightColors, DarkColors, craftTypography(), START_THEME) { themeChoice, setTheme, _ ->
    val engine = remember(transport) { EngineClient(transport) }
    DisposableEffect(engine) { onDispose { engine.close() } }
    val scope = rememberCoroutineScope()
    // The session is not thread-safe and calls block: every call goes through this lock, off the UI thread.
    val lock = remember { Mutex() }
    var revision by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf("") }
    var catalog by remember { mutableStateOf<List<CommandInfo>>(emptyList()) }
    var ribbon by remember { mutableStateOf<List<RibbonTab>>(emptyList()) }
__SHORTCUT_STATE__
    var disabled by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var on by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showCommands by remember { mutableStateOf(false) }
    var form by remember { mutableStateOf<CommandInfo?>(null) }
    var result by remember { mutableStateOf<Pair<CommandInfo, JsonElement?>?>(null) }
    var dialog by remember { mutableStateOf<TranslatedDialog?>(null) }
    var openPanel by remember { mutableStateOf<Panel?>(null) }
    var tool by remember { mutableStateOf(TOOLS.firstOrNull()?.id.orEmpty()) }
    val byId = remember(catalog) { catalog.associateBy { it.id } }
__WS_VARS__
    suspend fun <T> onEngine(block: EngineClient.() -> T): Result<T> =
        runCatching { lock.withLock { withContext(Dispatchers.Default) { engine.block() } } }

    // Runs a command and returns why it failed, or null. A request it makes of the window is listed
    // in the status line until the app answers each kind (see the playbook, "Requests from the engine").
    suspend fun execute(c: CommandInfo, params: JsonObject, show: Boolean): String? {
        val r = onEngine { execute(c.id, params) to runCatching { uiRequests() }.getOrDefault(emptyList()) }
        val (answer, requests) = r.getOrElse { return (it as? EngineException)?.message ?: it.message ?: "error" }
        revision++
        status = requests.joinToString("; ") { "the engine asks: $it" }
        if (show && PROFILE.showsResult(c, answer)) result = c to answer
        return null
    }

    fun run(id: String) {
        __APP_ACTION__
        val c = byId[id] ?: return
        if (c.needsInput) { form = c; return }
        scope.launch { execute(c, JsonObject(emptyMap()), show = true)?.let { status = it } }
    }

    // A command with the params a panel or tool already has (no form): pick a layer, toggle its eye.
    fun runWith(id: String, params: JsonObject) {
        scope.launch {
            onEngine { execute(id, params) }.onSuccess { revision++ }.onFailure { status = (it as? EngineException)?.message ?: it.message ?: "error" }
        }
    }
__STATE__
    LaunchedEffect(engine) {
        val commands = onEngine { commands() }.getOrElse { status = "engine.commands failed: ${it.message}"; null }
        catalog = parseCommands(commands, PROFILE)
        ribbon = __RIBBON__
__SHORTCUT_LOAD__
    }
    LaunchedEffect(revision) {
        val (d, o) = parseState(onEngine { commandState() }.getOrNull())
        disabled = d
        on = o
    }

    if (showCommands) {
        AllCommandsDialog(catalog, PROFILE, null, disabled, on, icon = { CommandIcon(it) }, onRun = ::run, onOptions = { id -> form = byId[id] }, onDismiss = { showCommands = false })
    }
    form?.let { c ->
        CommandFormDialog(c, pickFile = pickFile, writesFile = { id -> "export" in id.lowercase() || "save" in id.lowercase() }, run = { p -> execute(c, p, show = true) }, onDismiss = { form = null })
    }
    result?.let { (c, answer) -> ResultDialog(c, answer, onChange = if (c.hasParams) ({ result = null; form = c }) else null, onDismiss = { result = null }) }
    dialog?.let { d ->
        d.show({ id, params -> byId[id]?.let { c -> scope.launch { execute(c, params, show = false)?.let { status = it } } } ?: run { status = "no such command: $id" } }, { dialog = null })
    }

__LAYOUT__
}

/** Where the document goes. Replace it: pass `surface` to [App] with what the engine renders. */
@Composable
fun SurfacePlaceholder(modifier: Modifier) {
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Text("The document surface goes here.\nIt is drawn by hand on the desktop and is not translated.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The app's own menu: the theme, and the dialogs translated from the desktop front end. */
@Composable
private fun AppMenu(themeChoice: String, setTheme: (String) -> Unit, onDialog: (TranslatedDialog) -> Unit, settingsIcon: Boolean = false) {
    var open by remember { mutableStateOf(false) }
    // Beside a touch top bar's Menus button this is the app's settings, so it looks like settings.
    IconButton(onClick = { open = true }, modifier = Modifier.size(if (settingsIcon) 44.dp else 36.dp)) {
        Icon(if (settingsIcon) Lucide.Settings else Lucide.Menu, contentDescription = if (settingsIcon) "Settings" else "Menu", modifier = Modifier.size(18.dp))
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            for (choice in listOf("system", "light", "dark")) {
                DropdownMenuItem(text = { Text((if (choice == themeChoice) "✓ " else "") + "Theme: " + choice.replaceFirstChar { it.uppercase() }) }, onClick = { open = false; setTheme(choice) })
            }
            if (TRANSLATED_DIALOGS.any { !it.hidden }) HorizontalDivider()
            for (d in TRANSLATED_DIALOGS.filter { !it.hidden }) DropdownMenuItem(text = { Text(d.title + "…") }, onClick = { open = false; onDialog(d) })
        }
    }
}

/** The desktop front end's tools: a column beside the surface, or a row above it in a narrow window. */
@Composable
private fun ToolStrip(current: String, horizontal: Boolean, onPick: (Tool) -> Unit) {
    if (TOOLS.isEmpty()) return
    val content: @Composable () -> Unit = {
        for (t in TOOLS) FilterChip(
            t.id == current, { onPick(t) }, label = { Text(t.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = toolIcon(t.id)?.let { icon -> { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) } },
            modifier = Modifier.padding(horizontal = 2.dp),
        )
    }
    Surface(tonalElevation = 1.dp) {
        if (horizontal) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp)) { content() }
        else Column(Modifier.width(184.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(4.dp)) { content() }
    }
}

@Composable
private fun PanelChips(open: Panel?, onToggle: (Panel) -> Unit) {
    if (PANELS.isEmpty()) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (p in PANELS) FilterChip(p == open, { onToggle(p) }, label = { Text(p.title, maxLines = 1) })
    }
}

/** A panel: what its source command answers, as lines; or a note that the desktop draws it by hand. */
@Composable
private fun PanelView(panel: Panel, revision: Int, read: suspend (String) -> JsonElement?, onClose: () -> Unit, modifier: Modifier) {
    var rows by remember(panel) { mutableStateOf<List<PaneRow>>(emptyList()) }
    LaunchedEffect(panel, revision) {
        rows = if (panel.source.isEmpty()) emptyList() else describeResult(read(panel.source)).map { PaneRow(it.name.ifEmpty { it.value }, if (it.name.isEmpty()) "" else it.value) }
    }
    val empty = if (panel.source.isEmpty()) "This panel is drawn by hand on the desktop and has not been built here yet." else "Nothing to show."
    Surface(tonalElevation = 2.dp, modifier = modifier) { PaneList(panel.title, PaneContent(rows, empty), "", {}, onClose) }
}

/**
 * A stand-in engine for looking at the UI before the FFI crate exists: it answers `engine.commands`
 * with a recorded list and refuses everything else, so menus, forms and the command list can be
 * seen and tested with nothing native.
 */
class FixtureTransport(private val commandsJson: String) : EngineTransport {
    override fun callRaw(method: String, paramsJson: String?): String = when (method) {
        "engine.commands" -> """{"ok":true,"result":$commandsJson}"""
        "loki.commandState" -> """{"ok":true,"result":{"disabled":{},"on":[]}}"""
        "loki.uiRequests" -> """{"ok":true,"result":[]}"""
        else -> """{"ok":false,"error":"preview: no engine is attached, so nothing runs"}"""
    }
    override fun close() {}
}
'''

MAIN_KT = r'''package __PKG__

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

// Generated by egui2compose. Until the FFI crate exists this opens the UI on the recorded command
// list; replace FixtureTransport with the platform binding (see the playbook, phase 1).
fun main() = application {
    val commands = object {}.javaClass.getResource("/engine-commands.json")?.readText() ?: "[]"
    Window(onCloseRequest = ::exitApplication, title = APP_NAME, state = rememberWindowState(size = DpSize(1200.dp, 800.dp))) {
        App(FixtureTransport(commands))
    }
}
'''

DIALOGS_TEST_KT = r'''package __PKG__

import __PKG__.dialogs.TRANSLATED_DIALOGS
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

// Generated by egui2compose.
/**
 * A dialog in the menu has to do something: either its own OK runs a command, or it opens that
 * command's form from the engine's params doc. One that does neither is hidden. Without this, the
 * dialogs whose command the reader could not find sat in the menu with an OK that only closed them.
 */
class DialogsWiredTest {
    private val ids = Json.parseToJsonElement(File("src/jvmTest/resources/engine-commands.json").readText()).jsonArray
        .map { it.jsonObject["id"]!!.jsonPrimitive.content }.toSet()

    @Test
    fun mappedDialogsNameARealCommand() {
        val bad = TRANSLATED_DIALOGS.filter { it.command != null && it.command !in ids }.map { "${it.title}: ${it.command}" }
        assertEquals(emptyList(), bad)
    }

    @Test
    fun noDialogInTheMenuRunsNothing() {
        val registry = File("src/commonMain/kotlin/__PATH__/dialogs/TranslatedDialogs.kt").readLines()
        val dir = File("src/commonMain/kotlin/__PATH__/dialogs")
        val dead = dir.listFiles { f -> f.name.endsWith("Dialog.kt") }!!.filter { !it.readText().contains("onRun(\"") }.map { it.name.removeSuffix(".kt") }
            .filter { fn -> registry.any { l -> l.contains("-> $fn(") && !l.contains("command =") && !l.contains("hidden = true") } }
        assertEquals(emptyList(), dead, "in the menu but runs nothing: $dead")
    }
}
'''


TEST_KT = r'''package __PKG__

import com.appthere.loki.kit.buildParams
import com.appthere.loki.kit.coverageProblems
import com.appthere.loki.kit.parseCommands
import com.appthere.loki.kit.parseParamForm
import com.appthere.loki.kit.parseRibbon
import com.appthere.loki.kit.runShotScript
import kotlinx.serialization.json.Json
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// Generated by egui2compose. The command list is `src/jvmTest/resources/engine-commands.json`:
// replace it with the engine's own `engine.commands` output and keep it in step (the playbook, phase 2).
class CoverageTest {
    private val raw = Json.parseToJsonElement(File("src/jvmTest/resources/engine-commands.json").readText())

    @Test
    fun everyCommandHasAWayToIt() {
        val named = PANELS.map { it.source }.filter { it.isNotEmpty() } + TOOLS.map { it.command }.filter { it.isNotEmpty() } +
            ICON_COMMANDS + listOf(UNDO_COMMAND, REDO_COMMAND).filter { it.isNotEmpty() }__EXTRA_NAMED__
        // Lower maxGaps as gestures are built; it may never rise.
        val problems = coverageProblems(raw, PROFILE, parseRibbon(raw, PROFILE), { _, _ -> false }, named, emptySet(), maxGaps = __GAPS__)
            // Until an engine params doc is fixed, list here the ids whose form has no fields.
            .filterNot { line -> KNOWN_BARE_FORMS.any { line.startsWith("$it needs input") } }
        assertEquals(emptyList(), problems, problems.joinToString("\n"))
    }

    @Test
    fun everyFormCanBeBuiltWithNothingFilledIn() {
        val commands = parseCommands(raw, PROFILE)
        assertTrue(commands.size >= __MIN__, "only ${commands.size} commands: is the fixture cut short?")
        for (c in commands) buildParams(parseParamForm(c.params), emptyMap())
    }

    /** `LOKI_SHOTS=/tmp/shots gradle :app:jvmTest --tests '*CoverageTest*' --rerun` draws the app off screen at three widths. */
    @Test
    fun screenshots() {
        val dir = System.getenv("LOKI_SHOTS")?.takeIf { it.isNotBlank() } ?: return
        val script = System.getenv("LOKI_SHOT_SCRIPT") ?: "size=390x780@2; wait=1500; shot=phone.png; size=800x700@1; wait=1500; shot=tablet.png; size=1280x800@1; wait=1500; shot=desktop.png"
        runShotScript(File(dir), script) { App(FixtureTransport(raw.toString())) }
    }
}

/** Commands that need input but whose params doc gives the form nothing to draw: fix the doc in the engine, then remove the id. */
val KNOWN_BARE_FORMS: Set<String> = setOf(__BARE__)
'''

BUILD_KTS = r'''// Generated by egui2compose: the desktop (JVM), Android and iOS, all on the recorded command list
// (FixtureTransport) until the FFI crate and its platform bindings exist (the playbook, phases 1 and 9).
plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
    alias(libs.plugins.androidApplication)
}

kotlin {
    jvm()
    androidTarget()
    // Built on a Mac only; elsewhere Gradle skips them (kotlin.native.ignoreDisabledTargets).
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "LokiApp"
            isStatic = true
        }
    }
    sourceSets {
        commonMain.dependencies {
            implementation("com.appthere.loki:kit")
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(libs.coroutines.core)
            implementation(libs.serialization.json)
            implementation(libs.lucide)
        }
        jvmMain.dependencies {
            implementation(compose.desktop.currentOs)
            implementation(libs.coroutines.swing)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}

compose.desktop {
    application { mainClass = "__PKG__.MainKt" }
}

android {
    namespace = "__PKG__"
    compileSdk = 35
    defaultConfig {
        applicationId = "__PKG__"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }
    // The recorded command list, which MainActivity opens with.
    sourceSets["main"].assets.srcDir("src/jvmMain/resources")
}
'''

ANDROID_MANIFEST = r'''<?xml version="1.0" encoding="utf-8"?>
<!-- Generated by egui2compose. -->
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:label=__LABEL__ android:theme="@android:style/Theme.Material.Light.NoActionBar">
        <!-- Resizing the window (a Chromebook, split screen, rotation) must not recreate the activity: once there is an
             engine, the open document lives in its session. -->
        <activity android:name=".MainActivity" android:exported="true" android:windowSoftInputMode="adjustResize"
            android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|density|keyboard|keyboardHidden|navigation|uiMode|layoutDirection|fontScale">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
'''

MAIN_ACTIVITY_KT = r'''package __PKG__

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

// Generated by egui2compose. Until the FFI crate exists this opens the UI on the recorded command
// list (the app's assets); replace FixtureTransport with the platform binding (the playbook, phase 1).
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val commands = runCatching { assets.open("engine-commands.json").bufferedReader().use { it.readText() } }.getOrDefault("[]")
        setContent { App(FixtureTransport(commands)) }
    }
}
'''

IOS_MAIN_KT = r'''@file:OptIn(ExperimentalForeignApi::class)

package __PKG__

import androidx.compose.ui.window.ComposeUIViewController
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSBundle
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.stringWithContentsOfFile
import platform.UIKit.UIViewController

// Generated by egui2compose. Until the FFI crate exists this opens the UI on the recorded command
// list, which the Xcode host app copies into its bundle as engine-commands.json; replace
// FixtureTransport with the platform binding (the playbook, phase 9).

/** Called from the Xcode host app: the whole app. */
fun MainViewController(): UIViewController {
    val path = NSBundle.mainBundle.pathForResource("engine-commands", "json")
    val commands = path?.let { NSString.stringWithContentsOfFile(it, NSUTF8StringEncoding, null) } ?: "[]"
    return ComposeUIViewController { App(FixtureTransport(commands)) }
}
'''

CHECK_SH = r'''#!/bin/sh
# Generated by egui2compose. Every check for __NAME__'s Compose front end. Needs Loki Kit's build beside
# it (__KIT_BUILD__), the Android SDK (ANDROID_HOME) and JDK 17 or later. On Linux, run it under
# `xvfb-run --auto-servernum` when there is no display.
set -eu
cd "$(dirname "$0")/.."
# The coverage and dialog tests run on the JVM. They don't build what is only for Android, so its Kotlin is
# compiled, and its manifest and resources are processed. iOS builds on a Mac only.
./gradlew :app:jvmTest :app:compileDebugKotlinAndroid :app:processDebugResources --console=plain
'''

SETTINGS_KTS = r'''// Generated by egui2compose.
rootProject.name = __SLUG__

pluginManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
    versionCatalogs {
        // One set of versions for the suite: the kit's.
        create("libs") { from(files(__CATALOG__)) }
    }
}

// Loki Kit, until it has a home of its own: the build that holds it.
includeBuild(__KIT_BUILD__)

include(":app")
'''

ROOT_BUILD_KTS = r'''plugins {
    alias(libs.plugins.kotlinMultiplatform) apply false
    alias(libs.plugins.kotlinSerialization) apply false
    alias(libs.plugins.composeMultiplatform) apply false
    alias(libs.plugins.composeCompiler) apply false
    alias(libs.plugins.androidApplication) apply false
}
'''


# --------------------------------------------------------------------------------------------
# The report
# --------------------------------------------------------------------------------------------

def gen_report(model: dict, notes: list[str]) -> str:
    cmds, dialogs = model["commands"], model["dialogs"]
    on_menu = [c for c in cmds if c["menu"]]
    with_params = [c for c in cmds if c["params"].strip() not in ("", "{}")]
    odd_docs = [c for c in cmds if c["params"].strip() and not c["params"].strip().startswith("{")]
    widgets = [w for d in dialogs for w in d["widgets"] if w["kind"] != "button"]
    with_cmd = [d for d in dialogs if d["commands"]]
    by_id = {c["id"]: c for c in cmds}
    matched = 0
    for d in dialogs:
        cmd = next((b.get("command") for b in d["widgets"] if b.get("command")), None) or (d["commands"][0] if d["commands"] else None)
        doc = by_id.get(cmd, {}).get("params", "")
        matched += sum(1 for w in d["widgets"] if w["kind"] != "button" and w["key"] and re.search(r'["{,\s]%s"?\s*\??\s*[:,}?]' % re.escape(w["key"]), doc))
    L = []
    L.append(f"# egui → Compose: {model['name']}\n")
    L.append(f"Generated by `egui2compose.py` from `{model['repoName']}`. This is a start to finish by hand, not a port.\n")
    L.append("## What was read\n")
    for n in notes:
        L.append(f"* {n}")
    L.append("")
    L.append("| | Count |")
    L.append("|---|---|")
    L.append(f"| Commands | {len(cmds)} |")
    L.append(f"| …on a menu or ribbon tab | {len(on_menu)} |")
    L.append(f"| …on no menu (reached from the all-commands list, a panel or a gesture) | {len(cmds) - len(on_menu)} |")
    L.append(f"| …that take parameters | {len(with_params)} |")
    L.append(f"| Top-level menus / tabs | {len(model['tabs'])} |")
    L.append(f"| Panels | {len(model['panels'])} ({sum(1 for p in model['panels'] if p.get('source'))} with a source command found) |")
    L.append(f"| Tools | {len(model['tools'])} ({sum(1 for t in model['tools'] if t.get('command'))} with a command found) |")
    L.append(f"| Dialog functions with input widgets | {model['dialogsFound']} ({len(dialogs)} translated) |")
    L.append(f"| Input widgets translated | {len(widgets)} |")
    L.append(f"| …whose guessed parameter name is in the command's params doc | {matched} |")
    L.append(f"| Dialogs whose command was found | {len(with_cmd)} of {len(dialogs)} |")
    kinds = [v[0] for v in model.get("dialogTargets", {}).values()]
    L.append(f"| Dialogs in the menu: OK runs its command / opens a command's form / hidden (no command) | {kinds.count('own')} / {kinds.count('form')} / {kinds.count('hidden')} |")
    L.append(f"| Theme colours found | {len(model['theme']['tokens'])} |")
    L.append(f"| Front-end-only methods of the desktop app | {len(model['frontEndMethods'])} |")
    L.append("")
    L.append("## Is the engine ready? (the playbook, §1)\n")
    L.append(f"* Command registry with id, label, menu, shortcut, params: **{'yes' if cmds else 'not found'}**.")
    L.append(f"* Params docs that are prose rather than `{{…}}`: {len(odd_docs)}" + (" (" + ", ".join(c['id'] for c in odd_docs[:8]) + ("…" if len(odd_docs) > 8 else "") + ")" if odd_docs else "") + ". These get a form with only a JSON box.")
    L.append(f"* Headless backend: {'found (`' + model['headless'] + '`)' if model['headless'] else '**not found by name**; the FFI crate needs one'}.")
    L.append(f"* Requests to the front end (a queue commands push to): {'found' if model['uiRequests'] else '**not found**; commands that need a picker or dialog will do nothing until the engine has one'}.")
    L.append("")
    L.append("## What was translated\n")
    L.append("* `Profile.kt`: the tabs in the desktop's order, and first guesses at the pointer, state-reader and typing sets.")
    L.append("* `Theme.kt`: light and dark schemes from the desktop theme's accent and backgrounds.")
    L.append("* `Workspace.kt`: the panels and tools the desktop declares.")
    L.append(f"* `Icons.kt`: Lucide icons for {sum(1 for c in model['commands'] if not c['id'].startswith(FOREIGN_PREFIX) and icon_for(c['id']))} commands (as buttons in the command bar when they ask for nothing) and {sum(1 for t in model['tools'] if tool_icon(t['name'], t['title']))} tools, by the ids the Craft engines share; the rest are named menu entries.")
    L.append(f"* `dialogs/`: {len(dialogs)} dialogs, each with the desktop dialog's controls in its order.")
    L.append("* `App.kt`: a responsive shell on Loki Kit: command bar, all-commands list, generated forms, results, panels, tools, themes.")
    L.append("* `CoverageTest.kt`: the test that every command has a way to it, and off-screen screenshots.\n")
    L.append("## What was NOT translated (the work that is left)\n")
    L.append("* **The surface.** The canvas, page or timeline is painted by hand in egui. `App(surface = …)` takes its replacement; the engine's renderer supplies the pixels (the playbook, phase 5).")
    L.append("* **The FFI crate and platform bindings.** The app runs on `FixtureTransport` (a recorded command list, nothing executes) until they exist (phase 1).")
    L.append("* **Dialog behaviour.** Starting values, enabling rules, live previews and anything a dialog draws itself. Parameter names are guesses: see the table below.")
    L.append("* **Hand-drawn panels.** A panel with no source command shows a note. Each needs its own composable.")
    L.append("* **Custom widgets, context menus, drag and drop, docking layouts, keyboard handling, icons, translations.**")
    if model["frontEndMethods"]:
        L.append("* **Front-end-only behaviour** the desktop exposes on its control channel, each with no engine command behind it: " + ", ".join(f"`{m}`" for m in model["frontEndMethods"][:40]) + ("…" if len(model["frontEndMethods"]) > 40 else "") + ".")
    L.append("")
    if model["panels"]:
        L.append("## Panels\n")
        L.append("| Panel | Source command |")
        L.append("|---|---|")
        for p in model["panels"]:
            L.append(f"| {p['title']} | {'`' + p['source'] + '`' if p.get('source') else '— (hand-drawn: build it)'} |")
        L.append("")
    if dialogs:
        L.append("## Dialogs\n")
        L.append("| Dialog | From | Inputs | Command | Names matched | Menu |")
        L.append("|---|---|---|---|---|---|")
        for d in dialogs:
            cmd = next((b.get("command") for b in d["widgets"] if b.get("command")), None) or (d["commands"][0] if d["commands"] else None)
            doc = by_id.get(cmd, {}).get("params", "")
            ins = [w for w in d["widgets"] if w["kind"] != "button"]
            ok = sum(1 for w in ins if w["key"] and re.search(r'["{,\s]%s"?\s*\??\s*[:,}?]' % re.escape(w["key"]), doc))
            kind, tcmd = model.get("dialogTargets", {}).get(ident(d["name"], upper=True), ("own", cmd))
            menu = {"own": "OK runs it", "form": f"opens `{tcmd}` form", "hidden": "hidden"}[kind]
            L.append(f"| {d['title']} | `{d['file']}:{d['line']}` | {len(ins)} | {'`' + cmd + '`' if cmd else '—'} | {ok} of {len(ins)} | {menu} |")
        L.append("")
        L.append("\"Names matched\" counts the controls whose guessed parameter name appears in the command's params doc. A low count means the dialog's OK button will send keys the command does not know: fix the names in the generated file. A dialog with no command is hidden from the menu; bind it by naming a command in `dialog-commands.json` beside the project and regenerating.\n")
    L.append("## Next\n")
    L.append("1. Replace `app/src/jvmTest/resources/engine-commands.json` with the engine's own `engine.commands` output and run `scripts/check.sh` (the JVM tests and the Android compile). The coverage test's lines are the to-do list.")
    L.append("2. Follow `docs/kmp-responsive-ui-playbook.md` in Loki Text from phase 1 (the FFI crate). Phases 3 and 4 are what this script did.")
    L.append("3. Look at it: `LOKI_SHOTS=/tmp/shots ./gradlew :app:jvmTest --tests '*CoverageTest*' --rerun`.")
    return "\n".join(L) + "\n"


# --------------------------------------------------------------------------------------------
# Putting it together
# --------------------------------------------------------------------------------------------

def find_first(root: str, pattern: str, exts=(".rs",)) -> str:
    rx = re.compile(pattern)
    for d, dirs, files in os.walk(root):
        dirs[:] = [x for x in dirs if x not in ("target", ".git")]
        for f in sorted(files):
            if f.endswith(exts):
                p = os.path.join(d, f)
                if not is_test_path(p) and rx.search(read_text(p)):
                    return os.path.relpath(p, root)
    return ""


def guess_command(name: str, title: str, ids: set, kinds: tuple) -> str:
    """An engine command for a panel or tool, by name: `layers.list` for the Layers panel, `tool.pen` for the Pen tool."""
    stems = {name[:1].lower() + name[1:], name.lower(), re.sub(r"\W", "", title).lower(), title.lower().replace(" ", "_")}
    stems |= {s[:-1] for s in list(stems) if s.endswith("s")} | {s + "s" for s in list(stems)}
    low = {i.lower(): i for i in ids}
    for stem in stems:
        for k in kinds:
            for cand in (k.replace("*", stem),):
                if cand.lower() in low:
                    return low[cand.lower()]
    return ""


def build_model(args, notes: list[str]) -> dict:
    repo = os.path.abspath(args.repo)
    engine_src = os.path.join(repo, args.engine)
    ui_src = os.path.join(repo, args.ui)
    for label, p in (("engine crate", engine_src), ("egui crate", ui_src)):
        if not os.path.isdir(p):
            raise SystemExit(f"egui2compose: no {label} at {p} (use --engine / --ui to say where it is)")
    commands = load_commands(args.commands, notes) if args.commands else scan_commands(engine_src, notes)
    if not commands:
        raise SystemExit("egui2compose: found no commands. Pass --commands with the engine's own `engine.commands` JSON.")
    ids = {c["id"] for c in commands}
    tabs = menu_order(ui_src, commands)

    ui_ids = set()
    for path in rust_files(ui_src):
        ui_ids |= {i for i in re.findall(r'"([a-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)"', read_text(path)) if i in ids}
    sets = classify_commands(commands, ui_ids)

    enums = scan_enums([ui_src, engine_src], ("Panel", "PanelKind", "PanelId", "Pane", "PaneKind", "Tool", "ToolKind", "ToolId", "Dialog", "DialogKind"))
    panels, tools = [], []
    for name in ("PanelKind", "Panel", "PanelId", "PaneKind", "Pane"):
        if name in enums and not panels:
            for v in enums[name]["variants"]:
                panels.append({"name": v["name"], "title": v["title"], "source": guess_command(v["name"], v["title"], ids, ("*.list", "*.state", "*.get", "*.info", "*s.list", "*.inspect"))})
    for name in ("Tool", "ToolKind", "ToolId"):
        if name in enums and not tools:
            for v in enums[name]["variants"]:
                tools.append({"name": v["name"], "title": v["title"], "command": guess_command(v["name"], v["title"], ids, ("tool.*", "tools.*", "tool.select.*", "tools.select.*", "*.tool", "draw.*"))})
    declared_dialogs = [v["name"] for n in ("Dialog", "DialogKind") if n in enums for v in enums[n]["variants"]]

    all_dialogs = scan_dialogs(ui_src, ids, 100000)
    dialogs = all_dialogs[:args.max_dialogs]
    # Two dialogs must not share a Kotlin name.
    seen = {}
    for d in dialogs:
        base = ident(d["name"], upper=True)
        seen[base] = seen.get(base, 0) + 1
        if seen[base] > 1:
            d["name"] = f"{d['name']}_{seen[base]}"
    theme = scan_theme(ui_src)
    name = args.name or humanize(os.path.basename(repo.rstrip("/")))
    if dialogs or declared_dialogs:
        notes.append(f"The desktop front end declares {len(declared_dialogs)} dialogs in an enum and has {len(all_dialogs)} functions that draw input widgets; the {len(dialogs)} with the most inputs were translated (--max-dialogs).")
    return {
        "name": name, "repoName": os.path.basename(repo.rstrip("/")), "tabs": tabs, "commands": commands, "sets": sets,
        "panels": panels, "tools": tools, "declaredDialogs": declared_dialogs, "dialogs": dialogs, "dialogsFound": len(all_dialogs),
        "theme": theme, "palette": pick_palette(theme), "frontEndMethods": scan_front_end_methods(ui_src),
        "headless": find_first(os.path.join(repo, "crates"), r"pub struct Headless\b"),
        "uiRequests": bool(find_first(engine_src, r"ui_requests|push_ui_request|UiRequest\b")),
    }


def write(path: str, text: str):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8") as f:
        f.write(text)


def xml_attr(s: str) -> str:
    """A quoted XML attribute value."""
    return '"' + s.replace("&", "&amp;").replace('"', "&quot;").replace("<", "&lt;").replace(">", "&gt;") + '"'


WRAPPER_FILES = ("gradlew", "gradlew.bat", os.path.join("gradle", "wrapper", "gradle-wrapper.jar"), os.path.join("gradle", "wrapper", "gradle-wrapper.properties"))


def copy_wrapper(kit_build: str, out: str):
    """The kit build's Gradle wrapper, so the project builds with the Gradle the kit does and needs none installed."""
    for name in WRAPPER_FILES:
        src = os.path.join(kit_build, name)
        if os.path.isfile(src):
            os.makedirs(os.path.dirname(os.path.join(out, name)), exist_ok=True)
            shutil.copyfile(src, os.path.join(out, name))
    gradlew = os.path.join(out, "gradlew")
    if os.path.isfile(gradlew):
        os.chmod(gradlew, 0o755)


def emit(model: dict, args, notes: list[str]):
    out = os.path.abspath(args.out)
    pkg = args.package or "com.appthere.loki." + re.sub(r"[^a-z0-9]", "", model["repoName"].lower())
    src = os.path.join(out, "app", "src", "commonMain", "kotlin", *pkg.split("."))
    kit_build = os.path.abspath(args.kit)
    if not os.path.isfile(os.path.join(kit_build, "kit", "build.gradle.kts")):
        raise SystemExit(f"egui2compose: no Loki Kit at {kit_build}/kit (use --kit to name the folder that holds it)")
    # Paths in the generated build are relative to it when they can be, so the project works from
    # any checkout of the two repositories side by side, not only on the machine that generated it.
    def rel(path: str) -> str:
        try:
            return os.path.relpath(path, out).replace(os.sep, "/")
        except ValueError:  # another drive (Windows)
            return path
    by_id = {c["id"]: c for c in model["commands"]}
    fixture = [{"id": c["id"], "label": c["label"], "menu": c["menu"], "shortcut": c["shortcut"], "params": c["params"], "undoable": c["mutates"]} for c in model["commands"]]
    fixture_text = "[\n" + ",\n".join(json.dumps(c, ensure_ascii=False) for c in fixture) + "\n]\n"
    if getattr(args, "commands", None):
        # The engine's own list, as it gave it: an FFI crate's fixture test writes the same text,
        # and the kit reads every listing shape, so a translation would only lose fields (`enabled`).
        with open(args.commands, encoding="utf-8") as f:
            fixture_text = f.read()
    bare = [c["id"] for c in model["commands"] if needs_input_without_fields(c["params"])]

    write(os.path.join(src, "Profile.kt"), gen_profile(pkg, model))
    write(os.path.join(src, "Theme.kt"), gen_theme(pkg, model))
    write(os.path.join(src, "Workspace.kt"), gen_workspace(pkg, model))
    write(os.path.join(src, "Icons.kt"), gen_icons(pkg, model))
    chrome = chrome_of(model, getattr(args, "chrome", "auto"))
    model["chrome"] = chrome
    workspace = chrome == "workspace"
    app_kt = (APP_KT.replace("__LAYOUT__", WORKSPACE_LAYOUT if workspace else RIBBON_LAYOUT)
              .replace("__APP_ACTION__", WS_APP_ACTION if workspace else "")
              .replace("__WS_VARS__", "    // What the state commands last answered (the art workspace's panels, tools and File actions read it).\n    var state by remember { mutableStateOf<JsonElement?>(null) }\n" if workspace else "")
              .replace("__SHORTCUT_STATE__\n", "    var shortcuts by remember { mutableStateOf<Map<com.appthere.loki.kit.Chord, String>>(emptyMap()) }\n" if workspace else "")
              .replace("__SHORTCUT_LOAD__\n", "        shortcuts = commands?.let { runCatching { com.appthere.loki.kit.parseShortcuts(it) }.getOrNull() }.orEmpty()\n" if workspace else "")
              .replace("__RIBBON__", "withAppActions(parseRibbon(commands, PROFILE))" if workspace else "parseRibbon(commands, PROFILE)")
              .replace("__STATE__", WORKSPACE_STATE if workspace else "")
              .replace("__THEME__", kt("dark" if workspace else "system")))
    write(os.path.join(src, "App.kt"), app_kt.replace("__PKG__", pkg).replace("__NAME__", kt(model["name"])))
    parts = os.path.join(src, "AppParts.kt")
    if workspace and not os.path.exists(parts):
        write(parts, gen_app_parts(pkg, model))
    for d in model["dialogs"]:
        write(os.path.join(src, "dialogs", ident(d["name"], upper=True) + "Dialog.kt"), gen_dialog(pkg, d, by_id))
    overrides = model.get("dialogOverrides", {})
    write(os.path.join(src, "dialogs", "TranslatedDialogs.kt"), gen_dialog_index(pkg, model["dialogs"], by_id, overrides))
    write(os.path.join(out, "app", "src", "jvmTest", "kotlin", *pkg.split("."), "DialogsWiredTest.kt"), DIALOGS_TEST_KT.replace("__PKG__", pkg).replace("__PATH__", "/".join(pkg.split("."))))
    write(os.path.join(out, "app", "src", "jvmMain", "kotlin", *pkg.split("."), "Main.kt"), MAIN_KT.replace("__PKG__", pkg))
    write(os.path.join(out, "app", "src", "jvmMain", "resources", "engine-commands.json"), fixture_text)
    write(os.path.join(out, "app", "src", "jvmTest", "resources", "engine-commands.json"), fixture_text)
    write(os.path.join(out, "app", "src", "jvmTest", "kotlin", *pkg.split("."), "CoverageTest.kt"),
          TEST_KT.replace("__PKG__", pkg).replace("__GAPS__", str(len(model["sets"]["pointer"]))).replace("__MIN__", str(max(1, len(model["commands"]) * 9 // 10)))
          .replace("__BARE__", kt_list(bare))
          .replace("__EXTRA_NAMED__", " +\n            PANEL_COMMANDS + STATE_COMMANDS" if workspace else ""))
    write(os.path.join(out, "app", "build.gradle.kts"), BUILD_KTS.replace("__PKG__", pkg))
    write(os.path.join(out, "app", "src", "androidMain", "AndroidManifest.xml"), ANDROID_MANIFEST.replace("__LABEL__", xml_attr(model["name"])))
    write(os.path.join(out, "app", "src", "androidMain", "kotlin", *pkg.split("."), "MainActivity.kt"), MAIN_ACTIVITY_KT.replace("__PKG__", pkg))
    write(os.path.join(out, "app", "src", "iosMain", "kotlin", *pkg.split("."), "MainViewController.kt"), IOS_MAIN_KT.replace("__PKG__", pkg))
    check = os.path.join(out, "scripts", "check.sh")
    write(check, CHECK_SH.replace("__NAME__", re.sub(r"[^\w .-]", "", model["name"])).replace("__KIT_BUILD__", re.sub(r"[^\w ./-]", "", rel(kit_build))))
    os.chmod(check, 0o755)
    copy_wrapper(kit_build, out)
    write(os.path.join(out, "settings.gradle.kts"), SETTINGS_KTS.replace("__SLUG__", kt(re.sub(r"[^a-z0-9-]", "-", model["repoName"].lower()) + "-compose"))
          .replace("__CATALOG__", kt(rel(os.path.join(kit_build, "gradle", "libs.versions.toml")))).replace("__KIT_BUILD__", kt(rel(kit_build))))
    write(os.path.join(out, "build.gradle.kts"), ROOT_BUILD_KTS)
    props = os.path.join(kit_build, "gradle.properties")
    if os.path.isfile(props):
        shutil.copyfile(props, os.path.join(out, "gradle.properties"))
    write(os.path.join(out, ".gitignore"), "build/\n.gradle/\n.kotlin/\nlocal.properties\ntarget/\n# Everything the script read; rerunning it writes this again.\nui-model.json\n")
    write(os.path.join(out, "ui-model.json"), json.dumps(model, ensure_ascii=False, indent=1))
    write(os.path.join(out, "REPORT.md"), gen_report(model, notes))


def needs_input_without_fields(params: str) -> bool:
    """Does this doc name a required key in a way only the JSON box can take: alternatives of whole shapes with no readable key?"""
    p = params.strip()
    if not p.startswith("{"):
        return False
    close = match_close(p, 0)
    if close < 0:
        return False
    body = p[1:close].strip()
    return bool(re.match(r"^\|\s*\{", p[close + 1:].strip())) and not re.search(r'"?[A-Za-z_]\w*"?\s*\??\s*[:,}]|^"?[A-Za-z_]\w*"?\??$', body)


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(description="Start a Compose Multiplatform front end for a Craft app from its egui one.", epilog="See the module docstring and docs/egui2compose.md.")
    ap.add_argument("--repo", required=True, help="the Craft repository to read")
    ap.add_argument("--out", required=True, help="where to write the Gradle project (created; existing generated files are overwritten)")
    ap.add_argument("--commands", help="the engine's own `engine.commands` JSON; without it commands are read from source")
    ap.add_argument("--name", help="the app's name (default: from the repository's folder)")
    ap.add_argument("--package", help="the Kotlin package (default: com.appthere.loki.<repo>)")
    ap.add_argument("--engine", default="crates/engine/src", help="the engine crate's source, relative to --repo")
    ap.add_argument("--ui", default="crates/ui-egui/src", help="the egui crate's source, relative to --repo")
    ap.add_argument("--kit", default=os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."), help="the folder that holds Loki Kit (its `kit/` and `gradle/`)")
    ap.add_argument("--dialog-commands", help="JSON {\"DialogName\": \"engine.command\"}: dialogs the desktop front end gives no command get that command's form (default: <out>/dialog-commands.json when it exists)")
    ap.add_argument("--max-dialogs", type=int, default=40, help="translate at most this many dialogs, those with the most inputs first")
    ap.add_argument("--chrome", choices=["auto", "ribbon", "workspace"], default="auto",
                    help="the window: a ribbon (document apps) or the art workspace (menu bar, tools, dock); auto follows the desktop front end")
    ap.add_argument("--model-only", action="store_true", help="write only ui-model.json and REPORT.md")
    args = ap.parse_args(argv)
    args.max_dialogs = max(0, min(args.max_dialogs, 500))
    notes: list[str] = []
    model = build_model(args, notes)
    by_id = {c["id"]: c for c in model["commands"]}
    overrides = load_dialog_commands(args.dialog_commands or os.path.join(os.path.abspath(args.out), "dialog-commands.json"), by_id, notes)
    model["dialogOverrides"] = overrides
    model["dialogTargets"] = {ident(d["name"], upper=True): list(dialog_target(d, by_id, overrides)) for d in model["dialogs"]}
    if args.model_only:
        out = os.path.abspath(args.out)
        write(os.path.join(out, "ui-model.json"), json.dumps(model, ensure_ascii=False, indent=1))
        write(os.path.join(out, "REPORT.md"), gen_report(model, notes))
    else:
        emit(model, args, notes)
    c = model["commands"]
    print(f"{model['name']}: {len(c)} commands, {len(model['tabs'])} tabs, {len(model['panels'])} panels, {len(model['tools'])} tools, "
          f"{len(model['dialogs'])}/{model['dialogsFound']} dialogs, {len(model['theme']['tokens'])} theme colours -> {os.path.abspath(args.out)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
