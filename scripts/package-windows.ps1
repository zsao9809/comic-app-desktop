param(
    [string]$Version = ""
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
if (Test-Path $dist) { Remove-Item $dist -Recurse -Force }
New-Item -ItemType Directory -Path $dist | Out-Null

$baseName = "Baimiao-$Version-windows-x64"

# 1) Portable app image zip (jpackage app-image with bundled runtime).
$appRoot = Join-Path $bundleRoot "app"
if (Test-Path $appRoot) {
    # Compose Desktop may place the jpackage image directly in "app" or in "app/<packageName>".
    # Zip the image root so extracting yields Baimiao.exe / runtime at the top level.
    $portableSource = $appRoot
    $children = @(Get-ChildItem -Path $appRoot -Force)
    if ($children.Count -eq 1 -and $children[0].PSIsContainer -and -not (Test-Path (Join-Path $appRoot "runtime"))) {
        $portableSource = $children[0].FullName
    }
    $portableZip = Join-Path $dist "$baseName-portable.zip"
    Compress-Archive -Path (Join-Path $portableSource "*") -DestinationPath $portableZip -CompressionLevel Optimal
    Write-Host "Portable zip: $portableZip (source: $portableSource)"
} else {
    Write-Warning "No app image found at $appRoot; skipping portable zip"
}

# 2) MSI / EXE installers produced by jpackage. Find them regardless of subfolder layout.
$installers = Get-ChildItem -Path $bundleRoot -Recurse -File |
    Where-Object { ($_.Extension -in @(".msi", ".exe")) -and ($_.FullName -notlike "*\app\*") }

foreach ($installer in $installers) {
    $ext = $installer.Extension.ToLowerInvariant()
    $target = Join-Path $dist "$baseName$ext"
    if (Test-Path $target) { Remove-Item $target -Force }
    Copy-Item $installer.FullName $target
    Write-Host "Installer: $target (from $($installer.FullName))"
}

# 3) SHA-256 manifest whose file names exactly match the uploaded assets.
$assets = Get-ChildItem -Path $dist -File | Sort-Object Name
if ($assets.Count -eq 0) { throw "No Windows artifacts were produced" }
$lines = foreach ($asset in $assets) {
    $hash = (Get-FileHash -Algorithm SHA256 -Path $asset.FullName).Hash.ToLowerInvariant()
    "$hash  $($asset.Name)"
}
$checksumFile = Join-Path $dist "SHA256SUMS.txt"
$lines | Set-Content -Path $checksumFile -Encoding ascii
Write-Host "Checksums written to $checksumFile"
Get-ChildItem -Path $dist -File | ForEach-Object { Write-Host ("  {0}  {1} bytes" -f $_.Name, $_.Length) }
$hasInstaller = (Test-Path (Join-Path $dist "$baseName.msi")) -or (Test-Path (Join-Path $dist "$baseName.exe"))
if (-not $hasInstaller) { throw "Neither MSI nor EXE installer was produced" }
if (-not (Test-Path (Join-Path $dist "$baseName-portable.zip"))) { throw "Portable zip was not produced" }
