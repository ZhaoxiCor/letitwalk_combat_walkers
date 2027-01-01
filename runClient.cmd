@echo off
setlocal
cd /d "%~dp0" || exit /b 1
set "GRADLE_USER_HOME=%USERPROFILE%\.gradle"
set "JDK21=%GRADLE_USER_HOME%\jdks\eclipse_adoptium-21-amd64-windows.2"
if exist "%JDK21%\bin\javac.exe" set "JAVA_HOME=%JDK21%"

set "TASK=runClient"
if /i "%~1"=="--compile-only" set "TASK=classes :compileJava --rerun"
if not "%~1"=="" if "%TASK%"=="runClient" (
    echo Usage: runClient.cmd [--compile-only]
    exit /b 2
)
call "%~dp0gradlew.bat" --init-script "%~dp0gradle\client-local.init.gradle" --no-configuration-cache -x fetchDependencies -x verifyDependencies %TASK%
set "RESULT=%ERRORLEVEL%"
if not "%RESULT%"=="0" if "%TASK%"=="runClient" (
    echo.
    echo Client launch failed. See the output above and run\client\logs\latest.log if available.
    pause
)
exit /b %RESULT%
