@echo off
cd /d "%~dp0"
where pythonw >nul 2>&1
if %errorlevel%==0 (
    start "" pythonw admin_dashboard.py
    exit /b 0
)
python admin_dashboard.py
if %errorlevel% neq 0 (
    echo.
    echo Failed to start ENT Prep Admin Dashboard. Ensure Python 3.12+ with cryptography, Pillow, and qrcode is installed.
    pause
)
