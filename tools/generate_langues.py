#!/usr/bin/env python3
"""Génère les locales Kotlin depuis web/webroot/langues/*.json.

Chaque langue est écrite dans son propre fichier GeneratedLocale<Nom>.kt pour rester sous la
limite de taille des classes JVM ; GeneratedLocales.kt ne contient que MapLocale et la liste.
"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LANGDIR = ROOT / "web" / "webroot" / "langues"
OUTDIR = ROOT / "core" / "src" / "commonMain" / "kotlin" / "com" / "centyllion" / "i18n"
OUT = OUTDIR / "GeneratedLocales.kt"
ORDER = [
    ("English", "en-US"), ("French", "fr-FR"), ("Italian", "it-IT"), ("German", "de-DE"),
    ("Spanish", "es-ES"), ("Portuguese", "pt-PT"), ("Arabic", "ar-SA"),
    ("Chinese", "zh-CN"), ("Japanese", "ja-JP"), ("Korean", "ko-KR"),
    ("Vietnamese", "vi-VN"), ("Indonesian", "id-ID"), ("Swahili", "sw-KE"),
    ("Hindi", "hi-IN"), ("Bengali", "bn-BD"), ("Thai", "th-TH"),
    ("Urdu", "ur-PK"), ("Hausa", "ha-NG"), ("Amharic", "am-ET"),
    ("Turkish", "tr-TR"), ("Persian", "fa-IR"), ("Polish", "pl-PL"),
    ("Ukrainian", "uk-UA"), ("Romanian", "ro-RO"), ("Wolof", "wo-SN"),
    ("Kinyarwanda", "rw-RW"), ("Quechua", "qu-PE"), ("Guarani", "gn-PY"),
]

def esc(s: str) -> str:
    return (s.replace("\\", "\\\\").replace('"', '\\"').replace("$", "\\$")
            .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t"))

def emit_map(lines, prefix: str, data: dict) -> list[str]:
    items = list(data.items())
    names = []
    for ci in range(0, len(items), 120):
        chunk = items[ci:ci + 120]
        fn = f"{prefix}_{ci // 120}"
        names.append(f"{fn}()")
        lines.append(f"private fun {fn}(): Map<String, String> = mapOf(")
        for i, (k, v) in enumerate(chunk):
            comma = "," if i < len(chunk) - 1 else ""
            lines.append(f'    "{esc(k)}" to "{esc(str(v))}"{comma}')
        lines.append(")")
        lines.append("")
    return names

def main() -> None:
    head = ["package com.centyllion.i18n", "",
            "/** Généré par tools/generate_langues.py — ne pas éditer à la main. */"]
    for obj, code in ORDER:
        mod = json.loads((LANGDIR / f"{code}.json").read_text(encoding="utf-8"))
        values = dict(mod.get("interface", {}))
        values.update(mod.get("tutorials", {}))
        lines = list(head)
        if_names = emit_map(lines, f"values_{obj}", values)
        term_names = emit_map(lines, f"terms_{obj}", mod.get("terminology", {}))
        cmd_names = emit_map(lines, f"cmds_{obj}", mod.get("commands", {}))
        def expr(names): return " + ".join(names) if names else "emptyMap()"
        lines.append(
            f'val {obj}: Locale by lazy {{ MapLocale("{esc(mod["code"])}", "{esc(mod["label"])}", "{esc(mod["flag"])}", '
            f'{str(mod.get("direction") == "rtl").lower()}, ' + expr(if_names) + ", " + expr(term_names) + ", " + expr(cmd_names) + ") }"
        )
        (OUTDIR / f"GeneratedLocale{obj}.kt").write_text("\n".join(lines) + "\n", encoding="utf-8")
    out = ["package com.centyllion.i18n", "",
           "/** Généré par tools/generate_langues.py depuis les modules JSON de web/webroot/langues — ne pas éditer à la main. */",
           "class MapLocale(",
           "    override val name: String,", "    override val label: String,",
           "    override val flag: String,", "    private val rtl: Boolean,",
           "    private val values: Map<String, String>,",
           "    override val terminology: Map<String, String>,",
           "    override val commands: Map<String, String>,",
           ") : Locale {",
           "    override val isRtl: Boolean get() = rtl",
           "    override fun value(key: String): String? {",
           "        if (Locales.terminology) terminology[key]?.let { return it }",
           "        if (Locales.interfacePedagogy) return values[key]",
           "        return null",
           "    }",
           "}", "",
           "object GeneratedLocales {",
           "    val locales: List<Locale> = listOf(" + ", ".join(o for o, _ in ORDER) + ")",
           "}"]
    OUT.write_text("\n".join(out) + "\n", encoding="utf-8")
    print(f"écrit {len(ORDER)} fichiers de locale + {OUT.name}")

if __name__ == "__main__":
    main()
