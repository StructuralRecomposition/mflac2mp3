# mflac2mp3 — Windows 安装脚本（PowerShell）
$ErrorActionPreference = "Stop"

$Src  = $PSScriptRoot
$Dest = Join-Path $env:LOCALAPPDATA "mflac2mp3"

Write-Host "安装到 $Dest" -ForegroundColor Cyan
New-Item -ItemType Directory -Force -Path $Dest | Out-Null
Copy-Item (Join-Path $Src "mflac2mp3.py")     $Dest -Force
Copy-Item (Join-Path $Src "qqmusic_decrypt.py") $Dest -Force

# 找 Python
$pyCmd = $null
if (Get-Command py -ErrorAction SilentlyContinue) {
    $pyCmd = "py -3"
} elseif (Get-Command python -ErrorAction SilentlyContinue) {
    $pyCmd = "python"
} else {
    Write-Host "未找到 Python，请先安装：winget install Python.Python.3.12" -ForegroundColor Red
    exit 1
}

# 启动器 mflac2mp3.cmd
$cmdPath = Join-Path $Dest "mflac2mp3.cmd"
@"
@echo off
$pyCmd "$Dest\mflac2mp3.py" %*
if "%~1"=="" pause
"@ | Set-Content -Path $cmdPath -Encoding ASCII

# 加入用户 PATH
$userPath = [Environment]::GetEnvironmentVariable("Path", "User")
if ($userPath -notlike "*$Dest*") {
    [Environment]::SetEnvironmentVariable("Path", "$userPath;$Dest", "User")
    Write-Host "已把 $Dest 加入用户 PATH（需重开终端生效）" -ForegroundColor Yellow
}

# 发送到…（拖放入口）
try {
    $ws = New-Object -ComObject WScript.Shell
    $lnkPath = Join-Path ([Environment]::GetFolderPath("SendTo")) "MFLAC 转换.lnk"
    $lnk = $ws.CreateShortcut($lnkPath)
    $lnk.TargetPath = $cmdPath
    $lnk.WorkingDirectory = $Dest
    $lnk.IconLocation = "%SystemRoot%\System32\shell32.dll,138"
    $lnk.Description = "QQ 音乐 mflac/mgg 转换"
    $lnk.Save()
    Write-Host "已创建“发送到 → MFLAC 转换”快捷入口" -ForegroundColor Green
} catch {
    Write-Host "创建 SendTo 快捷方式失败（可忽略）：$_" -ForegroundColor Yellow
}

if (-not (Get-Command ffmpeg -ErrorAction SilentlyContinue)) {
    Write-Host "未找到 ffmpeg：转码会失败。请安装：winget install Gyan.FFmpeg" -ForegroundColor Yellow
}

Write-Host "完成。重开终端后试试：mflac2mp3 --help" -ForegroundColor Green
