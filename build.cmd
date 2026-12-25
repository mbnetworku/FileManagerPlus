@echo off
rem Builds the app. Usage: build.cmd assembleDebug   or   build.cmd assembleRelease
set JAVA_HOME=D:\Android\re2\tools\jdk-17
set GRADLE_USER_HOME=D:\Android\re2\.gradle-mbfm
cd /d D:\Android\re2\MBFileManagerTV
call D:\Android\re2\tools\gradle-8.7\bin\gradle.bat %1 -q > build.log 2>&1
echo exit=%ERRORLEVEL% >> build.log
