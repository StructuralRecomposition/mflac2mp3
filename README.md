# mflac2mp3

[![ci](https://github.com/StructuralRecomposition/mflac2mp3/actions/workflows/ci.yml/badge.svg)](https://github.com/StructuralRecomposition/mflac2mp3/actions/workflows/ci.yml)

把 QQ 音乐下载的加密音频（`.mflac` / `.mgg` / `.qmc*` / `.tkm` 等）还原成普通的 **FLAC / MP3 / WAV**。
提供 **macOS / Windows / Linux 命令行**，以及 **Android 手机 App**。

```
mflac2mp3 歌曲.mflac            # → 320k MP3
mflac2mp3 --flac 专辑目录/       # → 无损 FLAC
```

> **⚠️ 仅限自用**
> 本工具只应用于解密**你本人账号有权限访问、且用于个人备份**的音频。
> 请勿传播解密结果或用于商业用途。绕过 DRM 可能违反 QQ 音乐用户协议及当地著作权法，
> 风险自负。详见 [DISCLAIMER.md](DISCLAIMER.md)。

---

## 支持的格式

| 加密格式 | 密钥来源 | 能否离线 |
| --- | --- | --- |
| `.qmc0/.qmc2/.qmc3/.qmcflac/.qmcogg`（QMC1） | 内嵌 / 静态表 | ✅ 纯离线 |
| `.mflac/.mgg/.mgg1`（QMC2，尾部 `QTag`） | 内嵌 ekey（TEA 包装） | ✅ 纯离线 |
| `.mflac/.mgg`（`musicex`，Mac ≥ 19.57 / Win ≥ 22.x） | 账号凭据 → `GetEVkey` 接口 | ❌ 需联网 + 登录 |
| iMusic 缓存 `<id>-13.mgg`（无尾块） | 数据库 + 接口 | ❌ 需联网 + 登录 |

输出格式：`mp3`(320k，默认) / `flac` / `wav` / `m4a`(AAC 256k) / `ogg`。
标签（标题、歌手、专辑）会自动写入；封面暂不支持。

## 依赖

- Python 3.9+
- [ffmpeg](https://ffmpeg.org/)（转码用）
  - macOS: `brew install ffmpeg`
  - Windows: `winget install Gyan.FFmpeg`
  - Debian/Ubuntu: `sudo apt install ffmpeg`

## 安装

先 `git clone` 本仓库，然后：

**macOS**

```bash
./install-macos.sh
```

会安装命令行到 `/usr/local/bin/mflac2mp3`（不可写则退到 `~/.local/bin`），
并在 `~/Applications` 生成可拖拽的「MFLAC 转换.app」。

**Windows**（PowerShell）

```powershell
powershell -ExecutionPolicy Bypass -File .\install-windows.ps1
```

会安装到 `%LOCALAPPDATA%\mflac2mp3`，加入用户 PATH，
并在右键「发送到」里添加「MFLAC 转换」入口（选中文件 → 发送到即可）。

**Linux**

```bash
./install-linux.sh
```

安装到 `~/.local/bin/mflac2mp3`，并注册桌面菜单项。

也可以不安装，直接运行：

```bash
python3 mflac2mp3.py --help
```

## 用法

```
mflac2mp3 [选项] <文件或目录>...

  -o, --out DIR     输出目录（默认 ~/Music/QQMusicDecrypted）
  --mp3             输出 MP3 320k（默认）
  --flac            输出 FLAC 无损
  --wav             输出 WAV
  --m4a / --ogg     其它格式
  -r, --recursive   递归子目录
  --overwrite       覆盖已有文件
  --no-tag          不写标签
  --dry-run         只识别格式，不调接口
  --authst / --uin  手动指定账号凭据（见下）
  --open            完成后打开输出目录
```

目录、文件可以混着传，自动跳过不认识的格式。

## Android App

`android/` 是原生 Kotlin App（minSdk 26，无第三方解密库），在手机上直接扫描并转换：

- **自动扫描** QQ 音乐 / Download / Music 等目录（需"所有文件访问"权限），或 **选择文件夹**（SAF，只授权单个目录）
- 列表实时标记 **可离线 / 需密钥**
- 转换结果写入 `Music/QQMusicDecrypted`
- 支持从文件管理器「分享」或「打开方式」把文件丢进来
- 纯本地处理，不联网

构建 / 安装：

```bash
cd android
gradle :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

CI 会在 Ubuntu 上跑单测并产出 APK（`.github/workflows/android.yml`，产物见 Actions artifacts）。

**限制**：`musicex`（Mac ≥19.57 / Win ≥22.x）不把密钥写在文件里，App 无法离线解密，
会明确提示改用电脑端。Android 客户端下载的老格式（`QTag` / `QMC1`）可完全离线转换。

## 密钥从哪来

这是整个工具唯一"联网"的部分，按平台不同：

**macOS（自动）** — 读取 QQ 音乐客户端本地登录态
`~/Library/Containers/com.tencent.QQMusicMac/.../Preferences/com.tencent.QQMusicMac.plist`
中的 `AutoLoginUserInfo`（NSKeyedArchiver），取出 `uin` + `authst`，调用官方客户端同款
`music.vkey.GetEVkey` 接口换取本次文件的 ekey。凭据只在内存中使用，不落盘、不外传。

**Windows（自动）** — 新版客户端不把 authst 写进配置文件，改为读取 `QQMusic.exe`
进程内存（`ctypes`，需与客户端同一用户运行）。原理同上。

**Linux（手动）** — 官方没有 Linux 客户端，因此：

- 老格式（QMC1 / QTag 内嵌密钥）可以完全离线转换；
- `musicex` 新格式需要账号凭据，用 `--uin` + `--authst` 传入，例如：

  ```bash
  mflac2mp3 --uin 123456789 --authst "<authst>" 歌曲.mflac
  ```

  凭据可以在已登录的 Mac/Windows 客户端上取得（同一账号通用）。

**凭据过期**：接口返回 `500001` 时，打开 QQ 音乐重新登录即可刷新。

## 常见问题

**Q：转出来是杂音 / 文件损坏？**
多半是 ekey 不对（换过账号、凭据过期）。重新登录后重试。

**Q：提示"未内嵌密钥"？**
这是 `musicex` 新格式，必须联网取密钥。检查网络、代理和登录态。

**Q：能批量吗？**
可以，直接传目录或 `*.mflac`，默认串行 + 每次请求间隔 0.15s。

**Q：有封面吗？**
暂不支持。文件本身不含封面，需要额外从接口拉取专辑图再写入 ID3。

## 工作原理

1. 解析文件尾部的格式标记（`QTag` / `musicex` / 静态表），确定加密代际与 song mid；
2. 需要 ekey 时，用账号凭据调 `GetEVkey` 取回；
3. ekey 经腾讯魔改 TEA（16 轮 tweaked CBC）解包，得到 QMC2 的流密码密钥；
4. 按 QMC2 的 Map/RC4 变体逐字节解密，还原原始 FLAC/OGG；
5. 交给 ffmpeg 转码、写标签。

更细的逆向记录见 [TECHNICAL.md](TECHNICAL.md)（来自上游项目）。

## 许可与致谢

解密引擎来自 [dylan121322/qqmusic-decrypt](https://github.com/dylan121322/qqmusic-decrypt)
（AGPL-3.0），本仓库在其之上增加了跨平台 CLI、安装脚本与 CI。
整体以 **AGPL-3.0** 发布，详见 [LICENSE](LICENSE) 与 [NOTICE](NOTICE)。

格式逆向的早期工作来自 [unlock-music](https://git.unlock-music.dev/um) 社区
（原 GitHub 仓库已于 2022 年被 DMCA 下架）。
