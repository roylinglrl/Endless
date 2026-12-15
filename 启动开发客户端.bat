@echo off
setlocal
pushd "%~dp0" || exit /b 1
if exist "%USERPROFILE%\.jdks\temurin-25.0.2\bin\java.exe" set "JAVA_HOME=%USERPROFILE%\.jdks\temurin-25.0.2"
if defined JAVA_HOME set "PATH=%JAVA_HOME%\bin;%PATH%"
call .\gradlew.bat runClient
set "clientExit=%ERRORLEVEL%"
popd
if not "%clientExit%"=="0" pause
exit /b %clientExit%
