@echo off
setlocal
cd /d "%~dp0"
echo Stopping Game Dialogue Workbench (data will be preserved)...
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0local-stack.ps1" stop
if errorlevel 1 (
    echo.
    echo Failed to stop cleanly. Check the messages above.
    pause
    exit /b 1
)
echo All services stopped.
timeout /t 2 >nul
exit /b 0
