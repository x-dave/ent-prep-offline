@echo off
cd /d "%~dp0"
python admin_web.py --host 127.0.0.1 --port 8765
if %errorlevel% neq 0 (
    echo.
    echo Failed to start ENT Prep Browser Admin Portal. Ensure Python 3.10+ with cryptography, Pillow, and qrcode is installed.
    pause
)
