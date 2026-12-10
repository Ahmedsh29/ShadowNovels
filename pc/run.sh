#!/usr/bin/env bash
# Copyright (C) 2026 Ahmedsh29
#
# This file is part of ShadowNovels.
#
# ShadowNovels is free software: you can redistribute it and/or modify it
# under the terms of the GNU General Public License as published by the
# Free Software Foundation, version 3 of the License.
#
# ShadowNovels is distributed in the hope that it will be useful, but
# WITHOUT ANY WARRANTY; without even the implied warranty of
# MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
# General Public License for more details.
#
# You should have received a copy of the GNU General Public License
# along with ShadowNovels. If not, see <https://www.gnu.org/licenses/>.

set -euo pipefail
DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
exec python3 "$DIR/shadownovels.py" --library "${1:-$HOME/Books/Novels}" --port "${PORT:-8765}"
