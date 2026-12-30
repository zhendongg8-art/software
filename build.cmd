@echo off
setlocal
cd /d "%~dp0"
if not defined JAVA_HOME if exist "D:\xiazai\Android Studio Setup\jbr\bin\java.exe" set "JAVA_HOME=D:\xiazai\Android Studio Setup\jbr"
if not defined JAVA_HOME if exist "%ProgramFiles%\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=%ProgramFiles%\Android\Android Studio\jbr"
call gradlew.bat :app:assembleDebug
if errorlevel 1 exit /b 1
echo [OK] APK: "%~dp0app\build\outputs\apk\debug\app-debug.apk"
