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
PORT="${PORT:-8765}"
LIB="${1:-$HOME/Books/Novels}"
URL="http://127.0.0.1:${PORT}/"
READY_URL="$URL/api/books"

ready() {
  curl -fsS --max-time 5 "$READY_URL" >/dev/null 2>&1
}

if ! ready; then
  nohup python3 "$DIR/shadownovels.py" --library "$LIB" --port "$PORT" >/tmp/shadownovels-pc.log 2>&1 &
  SERVER_PID=$!
  # Wait until the server actually answers (library scan included) before
  # opening the browser — up to 30s, failing fast if the server dies.
  START=$SECONDS
  until ready; do
    if ! kill -0 "$SERVER_PID" 2>/dev/null; then
      echo "ShadowNovels PC server failed to start. Log: /tmp/shadownovels-pc.log" >&2
      exit 1
    fi
    if [ $((SECONDS - START)) -ge 30 ]; then
      echo "Timed out waiting for the ShadowNovels PC server. Log: /tmp/shadownovels-pc.log" >&2
      exit 1
    fi
    sleep 0.3
  done
fi
exec xdg-open "$URL"
