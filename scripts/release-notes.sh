#!/bin/sh
# SPDX-FileCopyrightText: 2026 anderewrey
# SPDX-License-Identifier: GPL-3.0-or-later
#
# A version's section of CHANGELOG.md, without its heading: the text of its GitHub release.
# Fails when there is no such section or it is empty. docs/RELEASING.md, Release notes.
#   scripts/release-notes.sh 0.23 < CHANGELOG.md
set -eu
notes=$(awk -v v="$1" '/^## /{ on = ($2 == v); next } on' | sed '/./,$!d')
[ -n "$notes" ] || { echo "CHANGELOG.md has nothing for version $1" >&2; exit 1; }
printf '%s\n' "$notes"
