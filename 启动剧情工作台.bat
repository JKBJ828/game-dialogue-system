@echo off
setlocal
cd /d "%~dp0"
echo Starting Game Dialogue Workbench (MySQL + Backend + Frontend)...
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0local-stack.ps1" start
if errorlevel 1 (
    echo.
    echo Failed to start. Check the messages above or .local\logs\
    pause
    exit /b 1
)
echo.
echo Ready! Opening http://127.0.0.1:5173/
start "" "http://127.0.0.1:5173/"
exit /b 0
