@echo off
setlocal
set TOOLS=%~dp0tools
if not exist "%TOOLS%" mkdir "%TOOLS%"
cd /d "%TOOLS%"
echo [1/4] downloading JDK 17...
curl -sL -o jdk17.zip "https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse"
if not exist jdk17 mkdir jdk17
tar -xf jdk17.zip -C jdk17
echo [2/4] downloading Android cmdline-tools...
curl -sL -o cmdtools.zip "https://dl.google.com/android/repository/commandlinetools-win-11076708_latest.zip"
if not exist android-sdk-tmp mkdir android-sdk-tmp
tar -xf cmdtools.zip -C android-sdk-tmp
if not exist android-sdk\cmdline-tools mkdir android-sdk\cmdline-tools
if exist android-sdk\cmdline-tools\latest rmdir /s /q android-sdk\cmdline-tools\latest
move android-sdk-tmp\cmdline-tools android-sdk\cmdline-tools\latest >nul
set "JAVA_HOME="
for /d %%D in ("%TOOLS%\jdk17\jdk-17*") do set "JAVA_HOME=%%~fD"
set "PATH=%JAVA_HOME%\bin;%PATH%"
echo JAVA_HOME=%JAVA_HOME%
java -version 2>&1
echo [3/4] accepting licenses...
(echo y&echo y&echo y&echo y&echo y&echo y&echo y&echo y&echo y&echo y&echo y&echo y)&call "%TOOLS%\android-sdk\cmdline-tools\latest\bin\sdkmanager.bat" --sdk_root="%TOOLS%\android-sdk" --licenses > licenses.log 2>&1
echo [4/4] installing SDK packages (large download, be patient)...
call "%TOOLS%\android-sdk\cmdline-tools\latest\bin\sdkmanager.bat" --sdk_root="%TOOLS%\android-sdk" "platform-tools" "platforms;android-35" "build-tools;35.0.0" "ndk;26.1.10909125" "cmake;3.22.1" > sdk_install.log 2>&1
echo SDK_INSTALL_EXIT=%ERRORLEVEL%
echo TOOLCHAIN_DONE
