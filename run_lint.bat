@echo off
rem Uses the project-local JDK from tools_install.bat when present;
rem otherwise falls back to JAVA_HOME / PATH.
if exist "%~dp0tools\jdk17" for /d %%D in ("%~dp0tools\jdk17\jdk-17*") do set "JAVA_HOME=%%~fD"
if defined JAVA_HOME set "PATH=%JAVA_HOME%\bin;%PATH%"
cd /d "%~dp0"
call "%~dp0gradlew.bat" --no-daemon --console=plain --continue :app:lintDebug :app:assembleDebug
echo FINAL_EXIT=%ERRORLEVEL%
