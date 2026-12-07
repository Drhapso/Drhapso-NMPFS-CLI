@echo off
setlocal EnableExtensions
chcp 65001 >nul
title Drhapso Download Center - NMPFS

:: Verificar privilegios de Administrador y solicitar elevacion UAC si faltan
net session >nul 2>&1
if %errorlevel% neq 0 (
    echo Solicitando permisos de Administrador para NMPFS...
    if "%~1"=="" (
        powershell -NoProfile -ExecutionPolicy Bypass -Command "Start-Process -FilePath '%~f0' -Verb RunAs"
    ) else (
        powershell -NoProfile -ExecutionPolicy Bypass -Command "Start-Process -FilePath '%~f0' -ArgumentList '%*' -Verb RunAs"
    )
    exit /b
)

:: Volver al directorio del proyecto (System32 es el predeterminado al elevar)
cd /d "%~dp0"

set "NMPFS_EXE=%~dp0.venv\Scripts\nmpfs.exe"
if not exist "%NMPFS_EXE%" (
    echo [ERROR] No se encontro el ejecutable en:
    echo "%NMPFS_EXE%"
    pause
    exit /b 1
)

"%NMPFS_EXE%" %*
if %errorlevel% neq 0 (
    echo.
    echo NMPFS finalizo con codigo de error %errorlevel%.
    pause
)
exit /b %errorlevel%
