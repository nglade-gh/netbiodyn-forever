#!/usr/bin/env python3
"""Génère core/.../i18n/GeneratedLocales.kt depuis web/webroot/langues/*.json.

Les modules JSON sont la source de vérité des traductions d'interface. Après ajout ou
modification d'un module, lancer ce script (ou ./gradlew) puis recompiler.
"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
LANGDIR = ROOT / "web" / "webroot" / "langues"
OUT = ROOT / "core" / "src" / "commonMain" / "kotlin" / "com" / "centyllion" / "i18n" / "GeneratedLocales.kt"
ORDER = [
    ("English", "en-US"), ("French", "fr-FR"), ("Italian", "it-IT"), ("German", "de-DE"),
    ("Spanish", "es-ES"), ("Portuguese", "pt-PT"), ("Arabic", "ar-SA"),
    ("Chinese", "zh-CN"), ("Japanese", "ja-JP"), ("Korean", "ko-KR"),
]

def esc(s: str) -> str:
    return (s.replace("\\", "\\\\").replace('"', '\\"').replace("$", "\\$")
            .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t"))

def main() -> None:
    lines = ["package com.centyllion.i18n", "",
             "/** Généré par tools/generate_langues.py depuis les modules JSON de web/webroot/langues — ne pas éditer à la main. */",
             "class MapLocale(",
             "    override val name: String,", "    override val label: String,",
             "    override val flag: String,", "    private val rtl: Boolean,",
             "    private val values: Map<String, String>,", ") : Locale {",
             "    override val isRtl: Boolean get() = rtl",
             "    override fun value(key: String): String? = values[key]", "}", ""]
    for obj, code in ORDER:
        mod = json.loads((LANGDIR / f"{code}.json").read_text(encoding="utf-8"))
        values = dict(mod.get("interface", {}))
        values.update(mod.get("tutorials", {}))
        iface = list(values.items())
        chunks = [iface[i:i + 150] for i in range(0, len(iface), 150)]
        names = []
        for ci, chunk in enumerate(chunks):
            fn = f"map_{obj}_{ci}"
            names.append(fn)
            lines.append(f"private fun {fn}(): Map<String, String> = mapOf(")
            for i, (k, v) in enumerate(chunk):
                comma = "," if i < len(chunk) - 1 else ""
                lines.append(f'    "{esc(k)}" to "{esc(str(v))}"{comma}')
            lines.append(")"); lines.append("")
        lines.append(f'val {obj}: Locale by lazy {{ MapLocale("{esc(mod["code"])}", "{esc(mod["label"])}", "{esc(mod["flag"])}", '
                     f'{str(mod.get("direction") == "rtl").lower()}, ' + " + ".join(f"{n}()" for n in names) + ") }")
        lines.append("")
    lines.append("object GeneratedLocales {")
    lines.append("    val locales: List<Locale> = listOf(" + ", ".join(o for o, _ in ORDER) + ")")
    lines.append("}")
    OUT.write_text("\n".join(lines) + "\n", encoding="utf-8")
    print(f"écrit {OUT} ({OUT.stat().st_size} octets)")

if __name__ == "__main__":
    main()
