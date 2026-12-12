@echo off
setlocal EnableExtensions EnableDelayedExpansion
chcp 65001 >nul
title Drhapso Download Center - NMPFS

:: Volver al directorio del proyecto
cd /d "%~dp0"

:: Detectar ejecutable nmpfs en varias ubicaciones posibles
set "NMPFS_EXE="
set "SEARCH_PATHS=%~dp0.venv\Scripts\nmpfs.exe;%~dp0.venv\Scripts\nmpfs;%~dp0venv\Scripts\nmpfs.exe;%~dp0venv\Scripts\nmpfs;%LOCALAPPDATA%\Programs\Python\Python*\Scripts\nmpfs.exe;%APPDATA%\Python\Python*\Scripts\nmpfs.exe"

for %%P in (%SEARCH_PATHS%) do (
    if exist "%%P" (
        set "NMPFS_EXE=%%P"
        goto :found_exe
    )
)

:: Intentar con python -m nmpfs como fallback
python -c "import nmpfs" >nul 2>&1
if %errorlevel% equ 0 (
    set "USE_MODULE=1"
    goto :run_module
)

:found_exe
if defined NMPFS_EXE (
    "%NMPFS_EXE%" %*
    exit /b %errorlevel%
)

:run_module
if defined USE_MODULE (
    python -m nmpfs %*
    exit /b %errorlevel%
)

:: Si nada funciona, mostrar error con instrucciones
echo [ERROR] No se encontro NMPFS instalado.
echo.
echo Opciones de instalacion:
echo 1. Ejecutar el instalador de Windows: .\install-windows.ps1
echo 2. O manualmente:
echo    python -m venv .venv
echo    .venv\Scripts\pip install -e .
echo    .venv\Scripts\pip install yt-dlp
echo 3. Verificar que yt-dlp y ffmpeg esten en PATH
echo.
pause
exit /b 1
