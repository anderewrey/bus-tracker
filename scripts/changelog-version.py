#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 anderewrey
# SPDX-License-Identifier: GPL-3.0-or-later
"""Moves a released version's notes, in CHANGELOG.md, from "Since last release" to a section of their own.

A line that isn't in the released notes came after the released build: it stays where it is.
docs/RELEASING.md, Release notes.
  scripts/release-notes.sh < CHANGELOG.md | scripts/changelog-version.py 0.24
"""
import re
import sys

SINCE = "## Since last release\n"
version = sys.argv[1]
notes = sys.stdin.read().strip()
text = open("CHANGELOG.md").read()
if f"\n## {version}\n" in text:
    sys.exit(f"CHANGELOG.md already has a section {version}")
before, rest = text.split(SINCE)
since, *older = re.split(r"^(?=## )", rest, maxsplit=1, flags=re.M)

released = {line for line in notes.splitlines() if line and not line.startswith("#")}
later = "\n".join(line for line in since.splitlines() if line not in released)
# A heading left with nothing under it goes away.
later = re.sub(r"^### .*\n*(?=### |\Z)", "", later, flags=re.M).strip()

sections = [later, f"## {version}", notes, *older]
open("CHANGELOG.md", "w").write(before + SINCE + "\n" + "\n\n".join(s for s in sections if s))
