# Builds the Windows installer: target\installer\Local RAG-<version>.msi
# Needs: JDK 21+ (with jpackage), Maven, Node/npm (the UI is built from ui\),
# and the WiX Toolset 3.x on PATH for .msi (JDK 21's jpackage uses WiX 3).
# Without WiX, run with -AppImage to get a portable zip instead.
param(
    [string]$AppVersion = "1.0.0",
    [switch]$AppImage
)
$ErrorActionPreference = "Stop"

Set-Location (Join-Path $PSScriptRoot "..")
$UiDir = "ui"

Write-Host "==> Building the UI"
Push-Location $UiDir
npm ci; if ($LASTEXITCODE -ne 0) { throw "npm ci failed" }
npm run build; if ($LASTEXITCODE -ne 0) { throw "UI build failed" }
Pop-Location

Write-Host "==> Building the app (UI bundled inside)"
mvn -B clean package; if ($LASTEXITCODE -ne 0) { throw "Maven build failed" }

$Jar = (Get-ChildItem target\local-rag-poc-*.jar | Select-Object -First 1).Name
Remove-Item -Recurse -Force target\jpackage-input, target\installer -ErrorAction SilentlyContinue
New-Item -ItemType Directory target\jpackage-input | Out-Null
Copy-Item "target\$Jar" target\jpackage-input\

$common = @(
    "--name", "Local RAG",
    "--app-version", $AppVersion,
    "--vendor", "Local RAG",
    "--description", "Private answers from your own documents",
    "--input", "target\jpackage-input",
    "--main-jar", $Jar,
    "--dest", "target\installer",
    "--java-options", "--add-modules=jdk.incubator.vector",
    "--java-options", "-Xmx2g",
    "--arguments", "--rag.desktop.enabled=true"
)

Write-Host "==> Packaging with jpackage"
if ($AppImage) {
    jpackage --type app-image @common
    if ($LASTEXITCODE -ne 0) { throw "jpackage failed" }
    Compress-Archive -Path "target\installer\Local RAG" -DestinationPath "target\installer\Local-RAG-$AppVersion-windows.zip"
} else {
    # Per-user install: no admin rights needed; Start menu and desktop shortcuts.
    # The upgrade UUID must stay the same across versions so new installers replace old ones.
    jpackage --type msi @common `
        --win-per-user-install `
        --win-menu --win-menu-group "Local RAG" `
        --win-shortcut `
        --win-upgrade-uuid "b37e79fc-dd78-4cf7-910f-180df8985413"
    if ($LASTEXITCODE -ne 0) { throw "jpackage failed" }
}

Write-Host "==> Done:"
Get-ChildItem target\installer
