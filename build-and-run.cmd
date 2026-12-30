@echo off
setlocal EnableDelayedExpansion
cd /d "%~dp0"
call build.cmd
if errorlevel 1 exit /b 1
set "SF_ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
if not exist "%SF_ADB%" set "SF_ADB=adb"
set "SF_SERIAL=%~1"
if not defined SF_SERIAL (
  set /a SF_COUNT=0
  for /f "skip=1 tokens=1,2" %%A in ('"%SF_ADB%" devices') do (
    if "%%B"=="device" (
      set /a SF_COUNT+=1
      set "SF_SERIAL=%%A"
    )
  )
  if not "!SF_COUNT!"=="1" (
    echo [INFO] Select one connected device: build-and-run.cmd DEVICE_SERIAL
    "%SF_ADB%" devices
    exit /b 1
  )
)
"%SF_ADB%" -s "%SF_SERIAL%" install -r "%~dp0app\build\outputs\apk\debug\app-debug.apk"
if errorlevel 1 exit /b 1
"%SF_ADB%" -s "%SF_SERIAL%" shell am start -n cn.csu.studyflow/com.example.studyflow.MainActivity
exit /b %ERRORLEVEL%
