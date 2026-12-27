# SPDX-FileCopyrightText: 2026 anderewrey
# SPDX-License-Identifier: GPL-3.0-or-later
#
# What the unit tests reach, as a Markdown table, from the report of
# ./gradlew createDebugUnitTestCoverageReport (DESIGN.md §8, Tests).
import re
import xml.etree.ElementTree as ET

REPORT = "app/build/reports/coverage/test/debug/report.xml"
APP = "io/github/anderewrey/bustracker/"
# Tied to Android: the unit tests can't run them. A new file isn't here, so it shows at 0 % first.
EXCLUDED = (
    "ui/", "AppLog.kt", "BusTrackerApp.kt", "ConfigTransfer.kt", "MainActivity.kt", "Session.kt", "Updates.kt",
    "data/AppSettings.kt", "data/Prefs.kt", "data/Store.kt",
    "monitor/Channels.kt", "monitor/Geo.kt", "monitor/MonitorService.kt", "monitor/Scheduler.kt",
)


def percent(covered, total):
    return f"{100 * covered // total} %" if total else "–"


rows, sums = [], {"LINE": [0, 0], "BRANCH": [0, 0]}
xml = re.sub(r"<!DOCTYPE[^>]*>", "", open(REPORT, encoding="utf-8").read())
for package in ET.fromstring(xml).iter("package"):
    for source in package.iter("sourcefile"):
        name = f"{package.get('name')}/{source.get('name')}".removeprefix(APP)
        counts = {c.get("type"): (int(c.get("covered")), int(c.get("covered")) + int(c.get("missed"))) for c in source.findall("counter")}
        if "LINE" not in counts or name.startswith(EXCLUDED):
            continue
        for kind, total in sums.items():
            for i, n in enumerate(counts.get(kind, (0, 0))):
                total[i] += n
        rows.append((name, percent(*counts["LINE"]), percent(*counts.get("BRANCH", (0, 0)))))

print("| Unit test coverage | Lines | Branches |\n|---|---|---|")
for row in sorted(rows):
    print("| {} | {} | {} |".format(*row))
print(f"| **Total**, without the files tied to Android | {percent(*sums['LINE'])} | {percent(*sums['BRANCH'])} |")
