#!/usr/bin/env python3
"""mflac2mp3 — QQ 音乐加密音频（.mflac/.mgg/.qmc*）批量解密与转码。

跨平台：macOS / Windows / Linux。解密与转码引擎见同目录 qqmusic_decrypt.py
（AGPL-3.0，来自 dylan121322/qqmusic-decrypt）。

仅用于解密你本人账号有权限、用于个人备份的音频。
"""
from __future__ import annotations

import argparse
import os
import subprocess
import sys

VERSION = "1.0.0"

HERE = os.path.dirname(os.path.realpath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)


def _load_core():
    try:
        import qqmusic_decrypt as core  # noqa: WPS433 (运行时同目录导入)
        return core
    except ImportError as exc:  # pragma: no cover
        sys.stderr.write(
            "无法加载解密引擎 qqmusic_decrypt.py：%s\n"
            "请确认它与 mflac2mp3.py 在同一目录，或重新运行安装脚本。\n" % exc
        )
        raise SystemExit(3)


def default_out_dir() -> str:
    home = os.path.expanduser("~")
    if sys.platform.startswith("linux"):
        xdg = os.environ.get("XDG_MUSIC_DIR", "")
        if xdg and os.path.isdir(xdg):
            return os.path.join(xdg, "QQMusicDecrypted")
    if os.name == "nt":
        base = os.environ.get("USERPROFILE") or home
        return os.path.join(base, "Music", "QQMusicDecrypted")
    return os.path.join(home, "Music", "QQMusicDecrypted")


def reveal(path: str) -> None:
    """在文件管理器中打开目录（失败静默）。"""
    try:
        if sys.platform == "darwin":
            subprocess.run(["open", path], check=False)
        elif os.name == "nt":
            os.startfile(path)  # type: ignore[attr-defined]
        else:
            subprocess.run(["xdg-open", path], check=False)
    except Exception:  # noqa: BLE001
        pass


def build_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(
        prog="mflac2mp3",
        description="QQ 音乐加密音频转换：.mflac / .mgg / .qmc* → mp3 / flac / wav 等",
        epilog="示例：mflac2mp3 ~/Downloads/*.mflac    mflac2mp3 --flac 专辑目录/",
    )
    p.add_argument("paths", nargs="*", help="待转换的文件或目录")
    p.add_argument("-o", "--out", default=None, help="输出目录（默认 ~/Music/QQMusicDecrypted）")
    fmt = p.add_mutually_exclusive_group()
    fmt.add_argument("--mp3", dest="fmt", action="store_const", const="mp3", help="输出 MP3 320k（默认）")
    fmt.add_argument("--flac", dest="fmt", action="store_const", const="flac", help="输出 FLAC 无损")
    fmt.add_argument("--wav", dest="fmt", action="store_const", const="wav", help="输出 WAV")
    fmt.add_argument("--m4a", dest="fmt", action="store_const", const="m4a", help="输出 AAC 256k")
    fmt.add_argument("--ogg", dest="fmt", action="store_const", const="ogg", help="输出 Ogg Vorbis")
    p.set_defaults(fmt="mp3")
    p.add_argument("-r", "--recursive", action="store_true", help="递归扫描子目录")
    p.add_argument("--overwrite", action="store_true", help="覆盖已存在的输出文件")
    p.add_argument("--no-tag", action="store_true", help="不写入标题/歌手/专辑标签")
    p.add_argument("--dry-run", action="store_true", help="只识别格式，不调用接口、不写文件")
    p.add_argument("--authst", default=None, help="手动传入 authst（Linux / 无客户端时使用）")
    p.add_argument("--uin", default=None, help="手动传入 uin（配合 --authst）")
    p.add_argument("--open", action="store_true", help="完成后打开输出目录")
    p.add_argument("-V", "--version", action="version", version="mflac2mp3 " + VERSION)
    return p


def main(argv=None) -> int:
    # Windows 控制台默认编码可能不是 UTF-8，避免中文输出报错
    if os.name == "nt":
        for stream in (sys.stdout, sys.stderr):
            try:
                stream.reconfigure(encoding="utf-8", errors="replace")
            except Exception:  # noqa: BLE001
                pass

    parser = build_parser()
    args = parser.parse_args(argv)

    if not args.paths:
        parser.print_help()
        return 2

    core = _load_core()
    out_dir = os.path.abspath(os.path.expanduser(args.out or default_out_dir()))

    core_args = ["--out-dir", out_dir, "--format", args.fmt]
    if args.recursive:
        core_args.append("--recursive")
    if args.overwrite:
        core_args.append("--overwrite")
    if args.no_tag:
        core_args.append("--no-tag")
    if args.dry_run:
        core_args.append("--dry-run")
    if args.authst:
        core_args += ["--authst", args.authst]
    if args.uin:
        core_args += ["--uin", args.uin]
    core_args += [os.path.abspath(os.path.expanduser(p)) for p in args.paths]

    rc = core.main(core_args)

    if rc == 0 and args.open:
        reveal(out_dir)
    return rc


if __name__ == "__main__":
    raise SystemExit(main())
