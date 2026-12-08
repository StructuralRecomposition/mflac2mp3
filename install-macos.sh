#!/usr/bin/env bash
# mflac2mp3 — macOS 安装脚本
set -euo pipefail

SRC="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEST="$HOME/.local/share/mflac2mp3"

say() { printf '\033[1m%s\033[0m\n' "$*"; }
warn() { printf '\033[33m%s\033[0m\n' "$*"; }
die() { printf '\033[31m%s\033[0m\n' "$*" >&2; exit 1; }

command -v python3 >/dev/null 2>&1 || die "未找到 python3，请先安装：brew install python"
command -v ffmpeg >/dev/null 2>&1 || warn "未找到 ffmpeg：转码会失败，请先执行 brew install ffmpeg"

say "安装到 $DEST"
mkdir -p "$DEST"
cp "$SRC/mflac2mp3.py" "$SRC/qqmusic_decrypt.py" "$DEST/"
chmod +x "$DEST/mflac2mp3.py"

# 选择可写的 bin 目录
if [ -w /usr/local/bin ]; then
  BIN=/usr/local/bin
else
  BIN="$HOME/.local/bin"
  mkdir -p "$BIN"
  case ":$PATH:" in *":$BIN:"*) ;; *) warn "请把 $BIN 加入 PATH";; esac
fi
ln -sf "$DEST/mflac2mp3.py" "$BIN/mflac2mp3"
say "命令行已就位：$BIN/mflac2mp3"

# 拖拽 App
if command -v osacompile >/dev/null 2>&1; then
  APPDIR="$HOME/Applications"
  mkdir -p "$APPDIR"
  TMP="$(mktemp -t mflac2mp3).applescript"
  cat > "$TMP" <<APPLESCRIPT
on open theFiles
	set mgr to "$BIN/mflac2mp3"
	set homeDir to POSIX path of (path to home folder)
	set outdir to homeDir & "Music/QQMusicDecrypted/"
	set okCount to 0
	set failList to ""
	repeat with f in theFiles
		set p to POSIX path of f
		try
			do shell script quoted form of mgr & " -o " & quoted form of outdir & " " & quoted form of p
			set okCount to okCount + 1
		on error errMsg
			set failList to failList & p & " — " & errMsg & linefeed
		end try
	end repeat
	if failList is "" then
		set r to display dialog "转换完成：" & okCount & " 个文件" & linefeed & "输出目录：~/Music/QQMusicDecrypted" buttons {"好", "在 Finder 中显示"} default button 2 with title "MFLAC 转换"
		if button returned of r is "在 Finder 中显示" then
			do shell script "open " & quoted form of outdir
		end if
	else
		display dialog "完成 " & okCount & " 个，失败：" & linefeed & failList buttons {"好"} default button 1 with title "MFLAC 转换"
	end if
end open

on run
	display dialog "把 .mflac / .mgg / .qmc* 文件（或整个文件夹）拖到本图标上即可转换。" & linefeed & linefeed & "默认输出 320k MP3 到 ~/Music/QQMusicDecrypted。" buttons {"好"} default button 1 with title "MFLAC 转换"
end run
APPLESCRIPT
  rm -rf "$APPDIR/MFLAC 转换.app"
  osacompile -o "$APPDIR/MFLAC 转换.app" "$TMP"
  rm -f "$TMP"
  say "拖拽 App 已生成：$APPDIR/MFLAC 转换.app"
fi

say "完成。试试：mflac2mp3 --help"
