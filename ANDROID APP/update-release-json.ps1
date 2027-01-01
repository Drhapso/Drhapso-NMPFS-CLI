<#
.SYNOPSIS
    Actualiza ANDROID APP/version.json con el enlace de Telegram, el tag del release
    de GitHub, las URLs de descarga por ABI y sus hashes SHA-256 antes de hacer commit.

.EXAMPLE
    .\update-release-json.ps1

.EXAMPLE
    .\update-release-json.ps1 -Tag "v1.1.0" -TelegramUrl "https://t.me/appsBK/204" -Changelog "Mejoras en YT Music" -DryRun
#>
[CmdletBinding()]
param(
    [string]$Tag,
    [string]$TelegramUrl,
    [string]$VersionName,
    [int]$VersionCode = 0,
    [string]$Changelog,
    [string]$ApkDir = "C:\Users\Drhapso\Documents\PROYECTOS IA INDEPENDIENTES\APKs_Listos",
    [string]$Repo = "Drhapso/Drhapso-NMPFS-CLI",
    [switch]$IncludeUniversal,
    [switch]$DryRun
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$jsonPath = Join-Path $scriptDir "version.json"
$gradlePath = Join-Path $scriptDir "app\build.gradle.kts"
$repoRoot = Split-Path -Parent $scriptDir

# --- Leer valores actuales de build.gradle.kts y version.json ---
$gradleVerCode = 1
$gradleVerName = "1.0.0"
if (Test-Path $gradlePath) {
    $gradleContent = Get-Content $gradlePath -Raw -Encoding UTF8
    if ($gradleContent -match 'versionCode\s*=\s*(\d+)') {
        $gradleVerCode = [int]$Matches[1]
    }
    if ($gradleContent -match 'versionName\s*=\s*"([^"]+)"') {
        $gradleVerName = $Matches[1]
    }
}

$existing = $null
if (Test-Path $jsonPath) {
    try {
        $existing = Get-Content $jsonPath -Raw -Encoding UTF8 | ConvertFrom-Json
    } catch {
        Write-Warning "No se pudo leer el version.json actual; se creara uno nuevo."
    }
}

$defaultTag = ""
if ($existing -and $existing.releasePageUrl -match '/releases/tag/([^/\s]+)$') {
    $defaultTag = $Matches[1]
}
if (-not $defaultTag) { $defaultTag = "v$gradleVerName" }

$defaultTelegram = if ($existing -and $existing.telegramUrl) { [string]$existing.telegramUrl } else { "" }
$defaultChangelog = if ($existing -and $existing.changelog) { [string]$existing.changelog } else { "" }

# --- Entradas interactivas si no se pasaron por parametro ---
Write-Host ""
Write-Host "=== Actualizador de version.json (NMPFS Android) ===" -ForegroundColor Cyan
Write-Host "Repo: https://github.com/$Repo"
Write-Host "build.gradle.kts -> versionCode=$gradleVerCode | versionName=$gradleVerName"
Write-Host ""

if ([string]::IsNullOrWhiteSpace($Tag)) {
    while ($true) {
        $inputTag = Read-Host "Tag exacto del release en GitHub (sin espacios, ej. v1.1.0) [$defaultTag]"
        $candidateTag = if ([string]::IsNullOrWhiteSpace($inputTag)) { $defaultTag } else { $inputTag.Trim() }
        if ($candidateTag -match '\s') {
            Write-Host "  El tag de GitHub no debe llevar espacios (ej. usa 'v1.1.0' o 'Update-2.0.0.1')." -ForegroundColor Yellow
            continue
        }
        $Tag = $candidateTag
        break
    }
} else {
    $Tag = $Tag.Trim()
}

if ($VersionCode -le 0) {
    $suggestedCode = $gradleVerCode
    while ($true) {
        $inputCode = Read-Host "versionCode (NUMERO ENTERO interno, ej. $($gradleVerCode + 1)) [$suggestedCode]"
        if ([string]::IsNullOrWhiteSpace($inputCode)) {
            $VersionCode = $suggestedCode
            break
        }
        if ($inputCode.Trim() -match '^\d+$' -and [int]$inputCode.Trim() -gt 0) {
            $VersionCode = [int]$inputCode.Trim()
            break
        }
        Write-Host "  '$inputCode' parece una version con puntos. Aqui va solo un numero entero (ej. 2, 3, 4). La version '1.1.0' se pide en el siguiente paso (versionName)." -ForegroundColor Yellow
    }
}

if ([string]::IsNullOrWhiteSpace($VersionName)) {
    $inputName = Read-Host "versionName (texto visible, ej. 1.1.0) [$gradleVerName]"
    $VersionName = if ([string]::IsNullOrWhiteSpace($inputName)) { $gradleVerName } else { $inputName.Trim() }
} else {
    $VersionName = $VersionName.Trim()
}

if (-not $PSBoundParameters.ContainsKey("TelegramUrl")) {
    $promptTg = if ($defaultTelegram) { "Enlace de Telegram [$defaultTelegram]" } else { "Enlace de Telegram (ej. https://t.me/appsBK/204)" }
    $inputTg = Read-Host $promptTg
    $TelegramUrl = if ([string]::IsNullOrWhiteSpace($inputTg)) { $defaultTelegram } else { $inputTg.Trim() }
} else {
    $TelegramUrl = $TelegramUrl.Trim()
}

if ($TelegramUrl -and -not ($TelegramUrl -match '^https://t\.me/.+')) {
    Write-Warning "El enlace de Telegram no empieza con 'https://t.me/': $TelegramUrl"
    $confirmTg = Read-Host "Continuar de todas formas? (s/N)"
    if ($confirmTg -notin @("s", "S", "si", "SI")) {
        throw "Operacion cancelada."
    }
}

if (-not $PSBoundParameters.ContainsKey("Changelog")) {
    Write-Host "Changelog actual: $defaultChangelog" -ForegroundColor DarkGray
    $inputLog = Read-Host "Nuevo changelog (usa \n para saltos, Enter para mantener)"
    $Changelog = if ([string]::IsNullOrWhiteSpace($inputLog)) { $defaultChangelog } else { $inputLog.Replace('\n', "`n").Trim() }
} else {
    $Changelog = $Changelog.Replace('\n', "`n").Trim()
}

# --- Buscar carpeta de APKs ---
if (-not (Test-Path $ApkDir)) {
    $fallbackDir = Join-Path $scriptDir "app\build\outputs\apk\debug"
    if (Test-Path $fallbackDir) {
        Write-Warning "No existe '$ApkDir'. Usando '$fallbackDir'."
        $ApkDir = $fallbackDir
    } else {
        throw "No se encontro la carpeta de APKs: $ApkDir"
    }
}

$abis = @("arm64-v8a", "armeabi-v7a", "x86_64")
if ($IncludeUniversal) { $abis += "universal" }

$apksMap = [ordered]@{}
$summaryRows = @()

foreach ($abi in $abis) {
    $candidate = Get-ChildItem -Path $ApkDir -Filter "*.apk" -File |
        Where-Object {
            $_.Name -match "NMPFS" -and $_.Name -match [regex]::Escape($abi)
        } |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1

    if (-not $candidate) {
        $candidate = Get-ChildItem -Path $ApkDir -Filter "*.apk" -File |
            Where-Object {
                $_.Name -match "^app-$([regex]::Escape($abi))-"
            } |
            Sort-Object LastWriteTime -Descending |
            Select-Object -First 1
    }

    if (-not $candidate) {
        Write-Warning "No se encontro APK para ABI '$abi' en '$ApkDir' (se omitira)."
        continue
    }

    $sha256 = (Get-FileHash -Path $candidate.FullName -Algorithm SHA256).Hash.ToLowerInvariant()
    $downloadUrl = "https://github.com/$Repo/releases/download/$Tag/$($candidate.Name)"

    $apksMap[$abi] = [ordered]@{
        url    = $downloadUrl
        sha256 = $sha256
    }

    $summaryRows += [PSCustomObject]@{
        ABI    = $abi
        APK    = $candidate.Name
        MB     = [math]::Round($candidate.Length / 1MB, 2)
        SHA256 = $sha256
    }
}

if ($apksMap.Count -eq 0) {
    throw "No se encontro ningun APK de NMPFS en '$ApkDir'."
}

$releasePageUrl = "https://github.com/$Repo/releases/tag/$Tag"
$payload = [ordered]@{
    versionCode    = $VersionCode
    versionName    = $VersionName
    changelog      = $Changelog
    telegramUrl    = $TelegramUrl
    releasePageUrl = $releasePageUrl
    apks           = $apksMap
}

$jsonText = ($payload | ConvertTo-Json -Depth 6) + "`n"

# --- Mostrar resumen ---
Write-Host ""
Write-Host "=== Resumen ===" -ForegroundColor Green
Write-Host "versionCode   : $VersionCode"
Write-Host "versionName   : $VersionName"
Write-Host "releasePageUrl: $releasePageUrl"
Write-Host "telegramUrl   : $TelegramUrl"
Write-Host "APKs folder   : $ApkDir"
Write-Host ""
$summaryRows | Format-Table -AutoSize

if ($DryRun) {
    Write-Host "[DryRun] No se modifico version.json. Contenido generado:" -ForegroundColor Yellow
    Write-Host $jsonText
    exit 0
}

# Escribir UTF-8 sin BOM (compatible con kotlinx.serialization)
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)
[System.IO.File]::WriteAllText($jsonPath, $jsonText, $utf8NoBom)

# Verificar sintaxis JSON releyendo el archivo
$null = Get-Content $jsonPath -Raw -Encoding UTF8 | ConvertFrom-Json
Write-Host "Actualizado y validado: $jsonPath" -ForegroundColor Green
Write-Host ""
Write-Host "Siguientes pasos:" -ForegroundColor Cyan
Write-Host "  1. Sube estos mismos APKs al release tag '$Tag' en GitHub."
Write-Host "  2. Ejecuta:"
Write-Host "       git -C `"$repoRoot`" add `"ANDROID APP/version.json`""
Write-Host "       git -C `"$repoRoot`" commit -m `"chore: release $Tag (v$VersionName)`""
Write-Host "       git -C `"$repoRoot`" push origin main"
