#!/usr/bin/env python3
"""Generates POWERS.md from the Java sources."""
import os, re

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
src = ""
for fn in ("PowersAM.java", "PowersNZ.java"):
    src += open(os.path.join(ROOT, "src/main/java/dev/soulbound", fn), encoding="utf-8").read() + "\n"

head = re.compile(r"r\('([A-Z])',\s*\"([^\"]+)\",\s*\"(#[0-9A-Fa-f]{6})\"")
a1 = re.compile(r'^\s*"([^"]+)", "([^"]+)", (\d+), c -> \{', re.M)
a2 = re.compile(r'^\s*"([^"]+)", "([^"]+)", (\d+), (\d+), c -> \{', re.M)

tokens = []
for m in head.finditer(src): tokens.append((m.start(), "H", m))
for m in a2.finditer(src): tokens.append((m.start(), "U", m))
for m in a1.finditer(src): tokens.append((m.start(), "N", m))
tokens.sort(key=lambda t: t[0])

rows, cur = [], None
for _, kind, m in tokens:
    if kind == "H":
        cur = {"l": m.group(1), "name": m.group(2), "hex": m.group(3)}
        rows.append(cur)
    elif kind == "N" and cur is not None and "n1" not in cur:
        cur.update(n1=m.group(1), d1=m.group(2), cd1=m.group(3))
    elif kind == "U" and cur is not None and "n2" not in cur:
        cur.update(n2=m.group(1), d2=m.group(2), cd2=m.group(3), sec=m.group(4))

out = ["# The 26 Powers", "",
       "Cooldowns below are **base** values (Tier I). Tier II = 90 %, Tier III = 80 % of the cooldown (configurable in config.yml); "
       "damage / duration / range also scale up with tier. Ultimate durations are clamped to 60-300 seconds.", "",
       "| | Power | Ability I – Normal | Ability II – Ultimate (needs a bound blade) |",
       "|---|---|---|---|"]
for r in rows:
    out.append("| **%s** | %s `%s` | **%s** (%ss) – %s | **%s** (%ss cd, %ss duration) – %s |" % (
        r["l"], r["name"], r["hex"], r["n1"], r["cd1"], r["d1"], r["n2"], r["cd2"], r["sec"], r["d2"]))
open(os.path.join(ROOT, "POWERS.md"), "w", encoding="utf-8").write("\n".join(out) + "\n")
print("POWERS.md:", len(rows), "powers")
assert len(rows) == 26 and all("n2" in r for r in rows), "parse problem"
