<#>
.SYNOPSIS
    Instalador automático de Drhapso Download Center NMPFS para Windows

.DESCRIPTION
    Este script instala automáticamente todas las dependencias necesarias para NMPFS:
    - Python 3.9+ (si no está instalado)
    - ffmpeg (via winget/chocolatey/scoop o descarga directa)
    - Entorno virtual Python
    - NMPFS y yt-dlp

.NOTES
    Autor: Drhapso
    Proyecto: NoMoreSpotiPaid
#>

param(
    [switch]$NoPythonInstall,
    [switch]$NoFFmpegInstall,
    [switch]$ForceReinstall
)

$ErrorActionPreference = "Stop"
$ScriptDir = Split-Path -Parent $MyInvocation.MyCommand.Definition
$VenvDir = Join-Path $ScriptDir ".venv"
$VenvPython = Join-Path $VenvDir "Scripts\python.exe"
$VenvPip = Join-Path $VenvDir "Scripts\pip.exe"
$VenvNmpfs = Join-Path $VenvDir "Scripts\nmpfs.exe"

Write-Host "==================================================" -ForegroundColor Cyan
Write-Host "  Drhapso Download Center - NMPFS (Instalador Windows)" -ForegroundColor Cyan
Write-Host "==================================================" -ForegroundColor Cyan
Write-Host ""

# Función para verificar si un comando existe
function Test-CommandExists($cmd) {
    try {
        $null = Get-Command $cmd -ErrorAction Stop
        return $true
    } catch {
        return $false
    }
}

# Función para instalar Python si no existe
function Install-Python {
    if (Test-CommandExists "python") {
        $version = python --version 2>&1
        Write-Host "[*] Python detectado: $version" -ForegroundColor Green
        # Verificar versión >= 3.9
        if ($version -match "Python (\d+)\.(\d+)") {
            $major = [int]$matches[1]
            $minor = [int]$matches[2]
            if ($major -gt 3 -or ($major -eq 3 -and $minor -ge 9)) {
                return $true
            }
        }
        Write-Host "[!] Python versión antigua detectada. Se requiere 3.9+" -ForegroundColor Yellow
    } else {
        Write-Host "[!] Python no encontrado" -ForegroundColor Yellow
    }

    if ($NoPythonInstall) {
        Write-Host "[!] Omitiendo instalación de Python (--NoPythonInstall)" -ForegroundColor Yellow
        return $false
    }

    Write-Host "[*] Intentando instalar Python 3.11+..." -ForegroundColor Cyan
    
    # Intentar con winget (Windows 10 1809+ / Windows 11)
    if (Test-CommandExists "winget") {
        Write-Host "[*] Instalando Python via winget..." -ForegroundColor Cyan
        try {
            winget install --id Python.Python.3.11 --source winget --accept-source-agreements --accept-package-agreements --silent
            if (Test-CommandExists "python") {
                Write-Host "[OK] Python instalado via winget" -ForegroundColor Green
                return $true
            }
        } catch {
            Write-Host "[!] winget falló, probando chocolatey..." -ForegroundColor Yellow
        }
    }
    
    # Intentar con chocolatey
    if (Test-CommandExists "choco") {
        Write-Host "[*] Instalando Python via chocolatey..." -ForegroundColor Cyan
        try {
            choco install python3 --version=3.11.9 -y
            if (Test-CommandExists "python") {
                Write-Host "[OK] Python instalado via chocolatey" -ForegroundColor Green
                return $true
            }
        } catch {
            Write-Host "[!] chocolatey falló, probando scoop..." -ForegroundColor Yellow
        }
    }
    
    # Intentar con scoop
    if (Test-CommandExists "scoop") {
        Write-Host "[*] Instalando Python via scoop..." -ForegroundColor Cyan
        try {
            scoop install python
            if (Test-CommandExists "python") {
                Write-Host "[OK] Python instalado via scoop" -ForegroundColor Green
                return $true
            }
        } catch {
            Write-Host "[!] scoop falló" -ForegroundColor Yellow
        }
    }
    
    # Descarga directa como último recurso
    Write-Host "[*] Descargando instalador de Python desde python.org..." -ForegroundColor Cyan
    try {
        $url = "https://www.python.org/ftp/python/3.11.9/python-3.11.9-amd64.exe"
        $installer = Join-Path $env:TEMP "python-3.11.9-amd64.exe"
        Invoke-WebRequest -Uri $url -OutFile $installer -UseBasicParsing
        $args = "/quiet InstallAllUsers=1 PrependPath=1 Include_test=0"
        Start-Process -FilePath $installer -ArgumentList $args -Wait -NoNewWindow
        Remove-Item -Force $installer -ErrorAction SilentlyContinue
        $env:PATH = [System.Environment]::GetEnvironmentVariable("Path","Machine") + ";" + [System.Environment]::GetEnvironmentVariable("Path","User")
        if (Test-CommandExists "python") {
            Write-Host "[OK] Python instalado via descarga directa" -ForegroundColor Green
            return $true
        }
    } catch {
        Write-Host "[ERROR] No se pudo instalar Python automáticamente." -ForegroundColor Red
        Write-Host "    Descarga manualmente desde: https://www.python.org/downloads/windows/" -ForegroundColor Yellow
        return $false
    }
    return $false
}

# Función para instalar ffmpeg
function Install-FFmpeg {
    if (Test-CommandExists "ffmpeg") {
        Write-Host "[*] ffmpeg detectado: $(ffmpeg -version | Select-Object -First 1)" -ForegroundColor Green
        return $true
    }
    
    if ($NoFFmpegInstall) {
        Write-Host "[!] Omitiendo instalación de ffmpeg (--NoFFmpegInstall)" -ForegroundColor Yellow
        return $false
    }
    
    Write-Host "[*] ffmpeg no encontrado. Intentando instalar..." -ForegroundColor Cyan
    
    # winget
    if (Test-CommandExists "winget") {
        Write-Host "[*] Instalando ffmpeg via winget..." -ForegroundColor Cyan
        try {
            winget install --id Gyan.FFmpeg --source winget --accept-source-agreements --accept-package-agreements --silent
            if (Test-CommandExists "ffmpeg") {
                Write-Host "[OK] ffmpeg instalado via winget" -ForegroundColor Green
                return $true
            }
        } catch {
            Write-Host "[!] winget falló para ffmpeg, probando chocolatey..." -ForegroundColor Yellow
        }
    }
    
    # chocolatey
    if (Test-CommandExists "choco") {
        Write-Host "[*] Instalando ffmpeg via chocolatey..." -ForegroundColor Cyan
        try {
            choco install ffmpeg -y
            if (Test-CommandExists "ffmpeg") {
                Write-Host "[OK] ffmpeg instalado via chocolatey" -ForegroundColor Green
                return $true
            }
        } catch {
            Write-Host "[!] chocolatey falló para ffmpeg, probando scoop..." -ForegroundColor Yellow
        }
    }
    
    # scoop
    if (Test-CommandExists "scoop") {
        Write-Host "[*] Instalando ffmpeg via scoop..." -ForegroundColor Cyan
        try {
            scoop install ffmpeg
            if (Test-CommandExists "ffmpeg") {
                Write-Host "[OK] ffmpeg instalado via scoop" -ForegroundColor Green
                return $true
            }
        } catch {
            Write-Host "[!] scoop falló para ffmpeg" -ForegroundColor Yellow
        }
    }
    
    # Descarga directa de ffmpeg (Gyan builds)
    Write-Host "[*] Descargando ffmpeg (Gyan full build)..." -ForegroundColor Cyan
    try {
        $url = "https://www.gyan.dev/ffmpeg/builds/ffmpeg-git-full.7z"
        $archive = Join-Path $env:TEMP "ffmpeg.7z"
        $extractDir = Join-Path $env:TEMP "ffmpeg_extract"
        
        Invoke-WebRequest -Uri $url -OutFile $archive -UseBasicParsing
        
        if (Test-CommandExists "7z") {
            7z x $archive -o$extractDir -y | Out-Null
        } elseif (Test-CommandExists "Expand-Archive") {
            Expand-Archive -Path $archive -DestinationPath $extractDir -Force
        } else {
            throw "No hay herramienta para extraer .7z (instala 7-Zip)"
        }
        
        # Buscar binarios
        $ffmpegExe = Get-ChildItem -Recurse -Filter "ffmpeg.exe" $extractDir | Select-Object -First 1
        $ffprobeExe = Get-ChildItem -Recurse -Filter "ffprobe.exe" $extractDir | Select-Object -First 1
        
        if ($ffmpegExe -and $ffprobeExe) {
            $targetDir = Join-Path $env:LOCALAPPDATA "Microsoft\WinGet\Links"
            if (-not (Test-Path $targetDir)) {
                $targetDir = Join-Path $env:USERPROFILE "bin"
                New-Item -ItemType Directory -Force -Path $targetDir | Out-Null
                # Agregar al PATH de usuario
                $userPath = [System.Environment]::GetEnvironmentVariable("Path","User")
                if ($userPath -notlike "*$targetDir*") {
                    [System.Environment]::SetEnvironmentVariable("Path", $userPath + ";$targetDir", "User")
                }
            }
            Copy-Item $ffmpegExe.FullName -Destination (Join-Path $targetDir "ffmpeg.exe") -Force
            Copy-Item $ffprobeExe.FullName -Destination (Join-Path $targetDir "ffprobe.exe") -Force
            $env:PATH += ";$targetDir"
            Write-Host "[OK] ffmpeg instalado en $targetDir" -ForegroundColor Green
            Remove-Item -Recurse -Force $extractDir -ErrorAction SilentlyContinue
            Remove-Item -Force $archive -ErrorAction SilentlyContinue
            return $true
        }
    } catch {
        Write-Host "[ERROR] No se pudo instalar ffmpeg automáticamente: $_" -ForegroundColor Red
        Write-Host "    Descarga manualmente desde: https://www.gyan.dev/ffmpeg/builds/" -ForegroundColor Yellow
    }
    return $false
}

# 1. Verificar/instalar Python
if (-not (Install-Python)) {
    Write-Host "[ERROR] Python 3.9+ es requerido. Instálalo manualmente y vuelve a ejecutar." -ForegroundColor Red
    exit 1
}

# 2. Verificar/instalar ffmpeg
$ffmpegOk = Install-FFmpeg
if (-not $ffmpegOk) {
    Write-Host "[ADVERTENCIA] ffmpeg no disponible. Algunas funciones (conversión de formatos) no funcionarán." -ForegroundColor Yellow
    Write-Host "    Puedes instalarlo después y reiniciar la terminal." -ForegroundColor Yellow
}

# 3. Crear entorno virtual
Write-Host "[*] Creando entorno virtual en $VenvDir..." -ForegroundColor Cyan
if (Test-Path $VenvDir -and $ForceReinstall) {
    Write-Host "[*] Eliminando entorno virtual existente..." -ForegroundColor Yellow
    Remove-Item -Recurse -Force $VenvDir -ErrorAction SilentlyContinue
}

if (-not (Test-Path $VenvDir)) {
    python -m venv "$VenvDir"
    if (-not (Test-Path $VenvPython)) {
        Write-Host "[ERROR] No se pudo crear el entorno virtual" -ForegroundColor Red
        exit 1
    }
} else {
    Write-Host "[*] Entorno virtual ya existe, saltando creación" -ForegroundColor Yellow
}

# 4. Actualizar pip e instalar NMPFS + yt-dlp
Write-Host "[*] Actualizando pip e instalando NMPFS + yt-dlp..." -ForegroundColor Cyan
& $VenvPython -m pip install --upgrade pip -q
& $VenvPip install -e "$ScriptDir" -q
& $VenvPip install yt-dlp -q

# 5. Verificar instalación
if (Test-Path $VenvNmpfs) {
    Write-Host "[OK] NMPFS instalado correctamente" -ForegroundColor Green
} else {
    # Verificar si se creó como script sin .exe
    $nmpfsScript = Join-Path $VenvDir "Scripts\nmpfs"
    if (Test-Path $nmpfsScript) {
        Write-Host "[OK] NMPFS instalado (script)" -ForegroundColor Green
    } else {
        Write-Host "[ADVERTENCIA] No se encontró nmpfs.exe, pero la instalación puede haber funcionado" -ForegroundColor Yellow
    }
}

# 6. Ejecutar diagnóstico
Write-Host ""
Write-Host "[*] Ejecutando diagnóstico del sistema..." -ForegroundColor Cyan
& $VenvPython -m nmpfs --doctor

Write-Host ""
Write-Host "==================================================" -ForegroundColor Cyan
Write-Host "  INSTALACIÓN COMPLETADA" -ForegroundColor Green
Write-Host "==================================================" -ForegroundColor Cyan
Write-Host ""
Write-Host "Para usar NMPFS:" -ForegroundColor White
Write-Host "  1. Doble clic en NMPFS.bat en esta carpeta" -ForegroundColor White
Write-Host "  2. O desde PowerShell/CMD:" -ForegroundColor White
Write-Host "     .\NMPFS.bat" -ForegroundColor Gray
Write-Host "     .\NMPFS.bat `"https://open.spotify.com/track/...`" -f mp3 -y" -ForegroundColor Gray
Write-Host ""
Write-Host "Para agregar al PATH permanentemente (opcional):" -ForegroundColor White
Write-Host "  [System.Environment]::SetEnvironmentVariable('Path', \$env:PATH + ';$ScriptDir', 'User')" -ForegroundColor Gray
Write-Host ""
Read-Host -Prompt "Presiona Enter para salir"