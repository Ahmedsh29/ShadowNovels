#!/usr/bin/env bash
# ShadowNovels PC companion installer (Linux/macOS).
# Installs a per-user copy, a launcher, and a `shadownovels-pc` command.
# No autostart. Remove everything later with uninstall.sh.
set -euo pipefail

SRC="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
OS="$(uname -s)"

command -v python3 >/dev/null 2>&1 || {
  echo "error: python3 not found. Install Python 3.9+ first: https://www.python.org/downloads/" >&2
  exit 1
}
PYTHON3="$(command -v python3)"

if [ "$OS" = "Darwin" ]; then
  APP_DIR="$HOME/Library/Application Support/ShadowNovels"
  BIN_DIR="$HOME/.local/bin"
  LAUNCHER="$HOME/Applications/ShadowNovels Reader.app"
  mkdir -p "$APP_DIR" "$BIN_DIR" "$HOME/Applications"
  rsync -a --delete --exclude '__pycache__' "$SRC"/ "$APP_DIR"/

  rm -rf "$LAUNCHER"
  mkdir -p "$LAUNCHER/Contents/MacOS" "$LAUNCHER/Contents/Resources"
  cat > "$LAUNCHER/Contents/MacOS/shadownovels-pc" <<EOF
#!/bin/sh
exec "$PYTHON3" "$APP_DIR/shadownovels.py" --library "\$HOME/Books/Novels" --port "\${PORT:-8765}"
EOF
  chmod +x "$LAUNCHER/Contents/MacOS/shadownovels-pc"
  cat > "$LAUNCHER/Contents/Info.plist" <<'EOF'
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>CFBundleName</key><string>ShadowNovels Reader</string>
  <key>CFBundleExecutable</key><string>shadownovels-pc</string>
  <key>CFBundlePackageType</key><string>APPL</string>
  <key>CFBundleShortVersionString</key><string>1.0</string>
  <key>CFBundleIdentifier</key><string>com.shadownovels.pc</string>
</dict>
</plist>
EOF
  ln -sf "$LAUNCHER/Contents/MacOS/shadownovels-pc" "$BIN_DIR/shadownovels-pc"
else
  APP_DIR="$HOME/.local/share/shadownovels"
  BIN_DIR="$HOME/.local/bin"
  APPS_DIR="$HOME/.local/share/applications"
  mkdir -p "$APP_DIR" "$BIN_DIR" "$APPS_DIR"
  rsync -a --delete --exclude '__pycache__' "$SRC"/ "$APP_DIR"/

  cat > "$BIN_DIR/shadownovels-pc" <<EOF
#!/bin/sh
exec "$PYTHON3" "$APP_DIR/shadownovels.py" --library "\$HOME/Books/Novels" --port "\${PORT:-8765}" "\$@"
EOF
  chmod +x "$BIN_DIR/shadownovels-pc"

  cat > "$APPS_DIR/shadownovels-pc.desktop" <<EOF
[Desktop Entry]
Name=ShadowNovels Reader
Comment=Read EPUBs from ~/Books/Novels with synced progress
Exec=$BIN_DIR/shadownovels-pc
Icon=shadownovels
Terminal=false
Type=Application
Categories=Office;Viewer;
EOF
fi

mkdir -p "$HOME/Books/Novels"

cat <<EOF
Installed ShadowNovels PC companion:
  app:      $APP_DIR
  command:  shadownovels-pc   (in $BIN_DIR)
  library:  ~/Books/Novels    (default; override with --library)

Run it:
  shadownovels-pc
  shadownovels-pc --library ~/Books --port 8765
Then open http://127.0.0.1:8765 in your browser.

No autostart was configured. To remove everything: $APP_DIR/uninstall.sh
EOF

case ":$PATH:" in
  *":$BIN_DIR:"*) ;;
  *) echo "note: $BIN_DIR is not on your PATH. Add it to your shell profile, e.g.:"; echo "  export PATH=\"\$HOME/.local/bin:\$PATH\"" ;;
esac
