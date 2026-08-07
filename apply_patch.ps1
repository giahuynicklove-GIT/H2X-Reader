param([string]$Target="E:\mupdf")
$ErrorActionPreference="Stop"
$here=Split-Path -Parent $MyInvocation.MyCommand.Path
Copy-Item "$here\app\*" "$Target\app" -Recurse -Force
Copy-Item "$here\lib\*" "$Target\lib" -Recurse -Force
Write-Host "H2X Reader v0.4.1 applied." -ForegroundColor Green
