@echo off
chcp 65001 >nul
echo === Blacklight: Ascension Custom BGM Resource Pack Builder ===
if not exist "input_ost" mkdir "input_ost"
if not exist "output" mkdir "output"
python build_ost_pack.py --input input_ost --output output\Blacklight-Custom-BGM-Pack.zip
if errorlevel 1 (
    echo [ERROR] Build failed. Ensure Python 3.10+ and FFmpeg are installed and audio files are placed in input_ost\
    pause
    exit /b 1
)
python verify_pack.py output\Blacklight-Custom-BGM-Pack.zip
pause
