#!/usr/bin/env bash
# mflac2mp3 — Linux 安装脚本
set -euo pipefail

SRC="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEST="$HOME/.local/share/mflac2mp3"
BIN="$HOME/.local/bin"

say() { printf '\033[1m%s\033[0m\n' "$*"; }
warn() { printf '\033[33m%s\033[0m\n' "$*"; }
die() { printf '\033[31m%s\033[0m\n' "$*" >&2; exit 1; }

command -v python3 >/dev/null 2>&1 || die "未找到 python3，请先安装（apt install python3 / dnf install python3）"
if ! command -v ffmpeg >/dev/null 2>&1; then
  warn "未找到 ffmpeg：转码会失败。请安装：apt install ffmpeg / dnf install ffmpeg / pacman -S ffmpeg"
fi

say "安装到 $DEST"
mkdir -p "$DEST" "$BIN"
cp "$SRC/mflac2mp3.py" "$SRC/qqmusic_decrypt.py" "$DEST/"
chmod +x "$DEST/mflac2mp3.py"
ln -sf "$DEST/mflac2mp3.py" "$BIN/mflac2mp3"

case ":$PATH:" in
  *":$BIN:"*) ;;
  *) warn "请把 $BIN 加入 PATH，例如在 ~/.bashrc 中追加：export PATH=\"\$HOME/.local/bin:\$PATH\"" ;;
esac

# 桌面入口
APPS="$HOME/.local/share/applications"
mkdir -p "$APPS"
cat > "$APPS/mflac2mp3.desktop" <<DESKTOP
[Desktop Entry]
Type=Application
Name=MFLAC 转换
Comment=QQ 音乐加密音频转换（mflac/mgg → mp3/flac）
Exec=$BIN/mflac2mp3 %F
Terminal=true
Categories=AudioVideo;Audio;
MimeType=application/octet-stream;
DESKTOP
command -v update-desktop-database >/dev/null 2>&1 && update-desktop-database "$APPS" >/dev/null 2>&1 || true

say "命令行已就位：$BIN/mflac2mp3"
say "注意：Linux 无官方 QQ 音乐客户端，无法自动读取登录凭据。"
say "      带内嵌密钥的老格式可直接转换；musicex 新格式需用 --authst/--uin 手动传入。"
say "完成。试试：mflac2mp3 --help"
