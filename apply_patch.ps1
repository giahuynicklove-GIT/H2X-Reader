param([string]$Target="E:\mupdf")
$ErrorActionPreference="Stop"
$here=Split-Path -Parent $MyInvocation.MyCommand.Path
Copy-Item "$here\app\*" "$Target\app" -Recurse -Force
Copy-Item "$here\lib\*" "$Target\lib" -Recurse -Force

# Preserve the user's real H2X production logo. The patch intentionally does not ship a fake bitmap.
$AppLogo = Join-Path $Target "app\src\main\res\drawable\h2x_reader_logo.png"
$LibLogoDir = Join-Path $Target "lib\src\main\res\drawable"
$LibLogo = Join-Path $LibLogoDir "h2x_reader_logo.png"
if (Test-Path $AppLogo) {
    New-Item -ItemType Directory -Force -Path $LibLogoDir | Out-Null
    Copy-Item $AppLogo $LibLogo -Force
    Write-Host "Using existing production logo: $AppLogo" -ForegroundColor Cyan
} elseif (-not (Test-Path $LibLogo)) {
    Write-Warning "h2x_reader_logo.png was not found. Copy your exact H2X logo to app\src\main\res\drawable\h2x_reader_logo.png and run this patch again."
}
$LibGradle = Join-Path $Target "lib\build.gradle"
if (Test-Path $LibGradle) {
    $gradleText = Get-Content $LibGradle -Raw
    if ($gradleText -notmatch "h2x-ocr.gradle") {
        Add-Content -Path $LibGradle -Value "`n// H2X Reader on-device OCR`napply from: 'h2x-ocr.gradle'`n"
        Write-Host "Enabled H2X OCR Gradle dependency." -ForegroundColor Cyan
    }
} else {
    Write-Warning "lib\build.gradle was not found. Add: apply from: 'h2x-ocr.gradle'"
}
Write-Host "H2X Reader v2.3.1 On-device OCR patch applied." -ForegroundColor Green
