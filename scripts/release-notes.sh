#!/bin/sh
# SPDX-FileCopyrightText: 2026 anderewrey
# SPDX-License-Identifier: GPL-3.0-or-later
#
# What CHANGELOG.md holds under "Since last release": the text of the next GitHub release. Fails
# when there is nothing. docs/RELEASING.md, Release notes.
#   scripts/release-notes.sh < CHANGELOG.md
set -eu
notes=$(awk '/^## /{ on = ($0 == "## Since last release"); next } on' | sed '/./,$!d')
[ -n "$notes" ] || { echo "CHANGELOG.md has nothing under \"Since last release\"" >&2; exit 1; }
printf '%s\n' "$notes"
