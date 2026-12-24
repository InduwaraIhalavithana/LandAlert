"""Writes the Flyway migration that loads the divisions, from fixtures/divisions/.

A migration that has run must never change: for new names, write a new migration by hand.
Run from the project folder: python scripts/make_division_sql.py
"""
import csv
from pathlib import Path

root = Path(__file__).resolve().parent.parent
source = root / "fixtures" / "divisions"
target = root / "api/src/main/resources/db/migration/V2__load_divisions.sql"


def quote(text):
    return "'" + text.replace("'", "''") + "'"


def script(name):
    if any("\u0d80" <= c <= "\u0dff" for c in name):
        return "si"
    return "ta" if any("\u0b80" <= c <= "\u0bff" for c in name) else "en"


divisions, aliases = [], {}
with open(source / "dsds.tsv", encoding="utf-8", newline="") as f:
    for row in csv.DictReader(f, delimiter="\t"):
        names = {"si": [], "ta": [], "en": []}
        for name in row["other_names"].split(","):
            names[script(name)].append(name.strip())
        assert len(names["si"]) == len(names["ta"]) == 1, row["id"]
        divisions.append((row["id"], row["district_id"], row["name"], names["si"][0], names["ta"][0]))
        for name in names["en"]:
            aliases[(name, row["id"])] = "Other spelling in lk_admin_regions"
with open(source / "aliases.csv", encoding="utf-8", newline="") as f:
    for row in csv.DictReader(f):
        aliases.setdefault((row["alias"], row["code"]), row["why"])
assert len(divisions) == 340

lines = ["-- Made by scripts/make_division_sql.py from fixtures/divisions/ (lk_admin_regions, MIT). Do not edit."]
lines += [f"INSERT INTO division VALUES ({', '.join(map(quote, d))});" for d in divisions]
lines += [f"INSERT INTO division_alias VALUES ({quote(a)}, {quote(c)}, {quote(why)});" for (a, c), why in aliases.items()]
target.write_text("\n".join(lines) + "\n", encoding="utf-8", newline="\n")
print(f"{len(divisions)} divisions, {len(aliases)} aliases")
