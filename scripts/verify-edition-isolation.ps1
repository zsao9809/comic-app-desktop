param(
    [Parameter(Mandatory = $true)]
    [ValidateSet("release", "preview")]
    [string]$Edition
)

$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.IO.Compression.FileSystem

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
Set-Location $repoRoot

$appRoot = Join-Path $repoRoot "build\compose\binaries\main-release\app"
if (-not (Test-Path $appRoot)) { throw "Missing app image directory: $appRoot" }
$packageName = if ($Edition -eq "preview") { "BaimiaoPreview" } else { "Baimiao" }
$exe = Get-ChildItem -Path $appRoot -Recurse -File -Filter "$packageName.exe" | Select-Object -First 1
if ($null -eq $exe) { throw "Missing expected executable $packageName.exe under $appRoot" }

$jars = @(Get-ChildItem -Path $appRoot -Recurse -File -Filter "*.jar" | Where-Object { $_.FullName -like "*\app\*" })
if ($jars.Count -eq 0) { throw "No application jars found under $appRoot" }

$previewClassMarkers = @(
    "com/baimiao/desktop/preview/",
    "ManhuasheSource.class",
    "ZaimanhuaSource.class",
    "CopyMangaSource.class",
    "JmcomicSource.class",
    "JmConstants.class",
    "JmImageFetcher",
    "JmImageDownloader",
    "DemoSource.class",
    "PreviewImageLoader"
)
$previewStringMarkers = @(
    "jmimg://",
    "com.JMComic3.app",
    "311s.com",
    "5um.net",
    "v4api.zaimanhua.com",
    "v3api.zaimanhua.com",
    "api.copy4000.com",
    "api.copy202601.com",
    "api.copy202602.com",
    "api.manga2026.xyz",
    "api.mangacopy.com",
    "copy4000.com",
    "copy202601.com",
    "copy202602.com",
    "mangacopy.com",
    "mangafunb.fun"
)
$serviceEntry = "META-INF/services/com.baimiao.desktop.data.source.PreviewSourceProvider"

$hasService = $false
$hasPreviewClass = $false
$hasMainClass = $false
$violations = New-Object System.Collections.Generic.List[string]

foreach ($jar in $jars) {
    $zip = [System.IO.Compression.ZipFile]::OpenRead($jar.FullName)
    try {
        foreach ($entry in $zip.Entries) {
            $name = $entry.FullName
            if ($name -eq $serviceEntry) { $hasService = $true }
            if ($name -eq "com/baimiao/desktop/MainKt.class") { $hasMainClass = $true }
            $isPreviewName = $false
            foreach ($marker in $previewClassMarkers) {
                if ($name.Contains($marker)) { $isPreviewName = $true; break }
            }
            if ($isPreviewName) { $hasPreviewClass = $true }

            if ($Edition -eq "release") {
                if ($isPreviewName) { $violations.Add("preview class entry in release jar: $name") }
                if ($name -eq $serviceEntry) { $violations.Add("preview ServiceLoader entry in release jar: $name") }
                if ($name.EndsWith(".class") -or $name.EndsWith(".properties") -or $name.EndsWith(".txt") -or $name.EndsWith(".json")) {
                    $stream = $entry.Open()
                    try {
                        $memory = New-Object System.IO.MemoryStream
                        $stream.CopyTo($memory)
                        $text = [System.Text.Encoding]::GetEncoding(28591).GetString($memory.ToArray())
                        foreach ($marker in $previewStringMarkers) {
                            if ($text.Contains($marker)) {
                                $violations.Add("preview marker '$marker' in release jar entry: $name")
                            }
                        }
                    } finally { $stream.Dispose() }
                }
            }
        }
    } finally { $zip.Dispose() }
}

if (-not $hasMainClass) { throw "MainKt.class not found in $Edition jars" }
if ($Edition -eq "release") {
    if ($violations.Count -gt 0) {
        $violations | Select-Object -First 30 | ForEach-Object { Write-Host "VIOLATION: $_" }
        throw "Release isolation check failed with $($violations.Count) violation(s)"
    }
    if ($hasService -or $hasPreviewClass) { throw "Preview artifacts detected in release build" }
    Write-Host "Release isolation OK: no preview classes, service entries, endpoints or jmimg markers in application jars ($($jars.Count) jars scanned)."
} else {
    if (-not $hasService) { throw "Preview build is missing $serviceEntry" }
    if (-not $hasPreviewClass) { throw "Preview build is missing preview source classes" }
    Write-Host "Preview isolation OK: preview provider and preview source classes present ($($jars.Count) jars scanned)."
}
