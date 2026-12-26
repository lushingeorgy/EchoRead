@echo off
rem Uses the project-local JDK from tools_install.bat when present;
rem otherwise falls back to JAVA_HOME / PATH.
if exist "%~dp0tools\jdk17" for /d %%D in ("%~dp0tools\jdk17\jdk-17*") do set "JAVA_HOME=%%~fD"
if defined JAVA_HOME set "PATH=%JAVA_HOME%\bin;%PATH%"
rem This machine's endpoint security currently blocks java.exe from writing
rem outside the workspace, so keep Gradle's home and temp dirs inside it.
rem Remove these lines if that restriction is ever lifted.
set "GRADLE_USER_HOME=%~dp0.gradle-home"
set "TMP=%~dp0.gradle-home\tmp"
set "TEMP=%~dp0.gradle-home\tmp"
set "GRADLE_OPTS=-Djava.io.tmpdir=%~dp0.gradle-home\tmp"
set "ORG_GRADLE_PROJECT_kotlin_compiler_execution_strategy=in-process"
rem Endpoint security also blocks java.exe writes outside the project tree,
rem and AGP wants to write its debug keystore under %USERPROFILE%\.android.
rem Redirect every JVM's user.home into the tree so ~/.android lands inside
rem the workspace, and seed it from the canonical debug keystore so debug
rem signing stays consistent across worktrees.
set "JAVA_TOOL_OPTIONS=-Duser.home=%~dp0.android-home"
if not exist "%~dp0.android-home\.android" mkdir "%~dp0.android-home\.android"
if not exist "%~dp0.android-home\.android\debug.keystore" if exist "%USERPROFILE%\.android\debug.keystore" copy /y "%USERPROFILE%\.android\debug.keystore" "%~dp0.android-home\.android\debug.keystore" >nul
cd /d "%~dp0"
call "%~dp0gradlew.bat" --no-daemon --console=plain --continue :app:lintDebug :app:assembleDebug
echo FINAL_EXIT=%ERRORLEVEL%
