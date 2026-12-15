@echo off
cd /d "%~dp0"
set "editor=tools\TalentEditor\bin\Release\net10.0-windows\TalentEditor.exe"
if not exist "%editor%" (
  dotnet build tools\TalentEditor\TalentEditor.csproj -c Release
  if errorlevel 1 (
    pause
    exit /b 1
  )
)
start "" "%editor%"
