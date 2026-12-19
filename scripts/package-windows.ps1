param(
    [string]$Version = "",
    [ValidateSet("release", "preview")]
    [string]$Edition = "release",
    [switch]$ResetDist,
    [string]$SbomPath = ""
)

$ErrorActionPreference = "Stop"

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
Set-Location $repoRoot

if ([string]::IsNullOrWhiteSpace($Version)) {
    $props = Get-Content (Join-Path $repoRoot "gradle.properties") -Raw
    if ($props -match '(?m)^\s*baimiao\.version\s*=\s*([^\r\n#]+)') {
        $Version = $Matches[1].Trim()
    } else {
        throw "Could not read baimiao.version from gradle.properties"
    }
}

$bundleRoot = Join-Path $repoRoot "build\compose\binaries\main-release"
if (-not (Test-Path $bundleRoot)) {
    throw "Missing jpackage output directory: $bundleRoot"
}

$dist = Join-Path $repoRoot "dist"
if ($ResetDist -and (Test-Path $dist)) { Remove-Item $dist -Recurse -Force }
if (-not (Test-Path $dist)) { New-Item -ItemType Directory -Path $dist | Out-Null }

$editionPart = if ($Edition -eq "preview") { "-preview" } else { "" }
$baseName = "Baimiao-$Version$editionPart-windows-x64"
$packageName = if ($Edition -eq "preview") { "BaimiaoPreview" } else { "Baimiao" }

# Remove previous outputs for this same edition/version so a rerun never leaves stale assets.
Get-ChildItem -Path $dist -File -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -like "$baseName*" } |
    ForEach-Object { Remove-Item $_.FullName -Force }

# 1) Portable app image zip (jpackage app-image with bundled runtime).
$appRoot = Join-Path $bundleRoot "app"
if (-not (Test-Path $appRoot)) { throw "Missing app image directory: $appRoot" }
$portableSource = $appRoot
$children = @(Get-ChildItem -Path $appRoot -Force)
if ($children.Count -eq 1 -and $children[0].PSIsContainer -and -not (Test-Path (Join-Path $appRoot "runtime"))) {
    $portableSource = $children[0].FullName
}
$portableZip = Join-Path $dist "$baseName-portable.zip"
Compress-Archive -Path (Join-Path $portableSource "*") -DestinationPath $portableZip -CompressionLevel Optimal
Write-Host "Portable zip ($Edition): $portableZip (source: $portableSource, exe: $packageName.exe)"

# 2) MSI / EXE installers produced by jpackage.
$installers = Get-ChildItem -Path $bundleRoot -Recurse -File |
    Where-Object { ($_.Extension -in @(".msi", ".exe")) -and ($_.FullName -notlike "*\app\*") }
foreach ($installer in $installers) {
    $ext = $installer.Extension.ToLowerInvariant()
    $target = Join-Path $dist "$baseName$ext"
    Copy-Item $installer.FullName $target -Force
    Write-Host "Installer ($Edition): $target (from $($installer.FullName))"
}

# 3) Optional SBOM asset (stable unversioned system name; per-edition when preview).
if (-not [string]::IsNullOrWhiteSpace($SbomPath) -and (Test-Path $SbomPath)) {
    $sbomName = if ($Edition -eq "preview") {
        "Baimiao-preview-windows-x64-sbom.spdx.json"
    } else {
        "Baimiao-windows-x64-sbom.spdx.json"
    }
    $sbomTarget = Join-Path $dist $sbomName
    Copy-Item $SbomPath $sbomTarget -Force
    Write-Host "SBOM: $sbomTarget"
}

# 4) SHA-256 manifest over every asset currently in dist (both editions when run twice).
$assets = Get-ChildItem -Path $dist -File | Where-Object { $_.Name -ne "SHA256SUMS.txt" } | Sort-Object Name
if ($assets.Count -eq 0) { throw "No Windows artifacts were produced" }
$lines = foreach ($asset in $assets) {
    $hash = (Get-FileHash -Algorithm SHA256 -Path $asset.FullName).Hash.ToLowerInvariant()
    "$hash  $($asset.Name)"
}
$checksumFile = Join-Path $dist "SHA256SUMS.txt"
$lines | Set-Content -Path $checksumFile -Encoding ascii
Write-Host "Checksums written to $checksumFile ($($assets.Count) assets)"
Get-ChildItem -Path $dist -File | Sort-Object Name | ForEach-Object { Write-Host ("  {0}  {1} bytes" -f $_.Name, $_.Length) }

# Required outputs for the edition that was just built.
$required = @(
    (Join-Path $dist "$baseName-portable.zip"),
    (Join-Path $dist "$baseName.msi"),
    (Join-Path $dist "$baseName.exe")
)
foreach ($path in $required) {
    if (-not (Test-Path $path)) { throw "Required $Edition asset was not produced: $path" }
}
