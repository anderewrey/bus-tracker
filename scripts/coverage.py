# SPDX-FileCopyrightText: 2026 anderewrey
# SPDX-License-Identifier: GPL-3.0-or-later
#
# What the unit tests reach, as a Markdown table, from the report of
# ./gradlew createDebugUnitTestCoverageReport (DESIGN.md §8, Tests).
import re
import xml.etree.ElementTree as ET

REPORT = "app/build/reports/coverage/test/debug/report.xml"
APP = "io/github/anderewrey/bustracker/"


def percent(covered, total):
    return f"{100 * covered // total} %" if total else "–"


rows, sums = [], {"LINE": [0, 0], "BRANCH": [0, 0]}
xml = re.sub(r"<!DOCTYPE[^>]*>", "", open(REPORT, encoding="utf-8").read())
for package in ET.fromstring(xml).iter("package"):
    for source in package.iter("sourcefile"):
        name = f"{package.get('name')}/{source.get('name')}".removeprefix(APP)
        counts = {c.get("type"): (int(c.get("covered")), int(c.get("covered")) + int(c.get("missed"))) for c in source.findall("counter")}
        if "LINE" not in counts:
            continue
        for kind, total in sums.items():
            for i, n in enumerate(counts.get(kind, (0, 0))):
                total[i] += n
        rows.append((name, percent(*counts["LINE"]), percent(*counts.get("BRANCH", (0, 0)))))

print("| Unit test coverage | Lines | Branches |\n|---|---|---|")
for row in sorted(rows):
    print("| {} | {} | {} |".format(*row))
print(f"| **Total** | {percent(*sums['LINE'])} | {percent(*sums['BRANCH'])} |")
