#!/usr/bin/env bash
# Remove the per-user ShadowNovels installation made by install.sh.
set -euo pipefail
OS="$(uname -s)"
if [ "$OS" = "Darwin" ]; then
  rm -rf "$HOME/Library/Application Support/ShadowNovels"
  rm -rf "$HOME/Applications/ShadowNovels Reader.app"
else
  rm -rf "$HOME/.local/share/shadownovels"
  rm -f "$HOME/.local/share/applications/shadownovels-pc.desktop"
fi
rm -f "$HOME/.local/bin/shadownovels-pc"
echo "Removed ShadowNovels PC companion. Your library (~/Books/Novels) was left untouched."
