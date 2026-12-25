@echo off
rem Builds the app. Usage: build.cmd assembleDebug   or   build.cmd assembleRelease
rem Your own paths (JAVA_HOME, GRADLE_USER_HOME, GRADLE) go in build.local.cmd, which git ignores.
if exist "%~dp0build.local.cmd" call "%~dp0build.local.cmd"
if not defined GRADLE set GRADLE=gradle
cd /d "%~dp0"
call "%GRADLE%" %1 -q > build.log 2>&1
echo exit=%ERRORLEVEL% >> build.log
