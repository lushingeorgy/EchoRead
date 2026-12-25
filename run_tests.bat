@echo off
rem EchoRead automated test runner - spec.md section 2.4 quality gates.
rem
rem   run_tests.bat          native desktop test suite (fast; MSVC only,
rem                          no Android SDK needed)
rem   run_tests.bat full     native suite + gradle lintDebug + assembleDebug
rem
rem Exit code: 0 = all selected gates passed, 1 = any failure.
setlocal EnableExtensions
set "ROOT=%~dp0"
set "MODE=%~1"
set "FAIL=0"

echo === EchoRead automated tests (mode: %MODE%) ===

rem ---- native desktop test suite: app/src/main/cpp/test/native_test.cpp ----
set "VCVARS="
for %%R in ("C:\Program Files (x86)\Microsoft Visual Studio" "C:\Program Files\Microsoft Visual Studio") do (
    if exist "%%~R" for /d %%V in ("%%~R\*") do (
        if exist "%%~fV\VC\Auxiliary\Build\vcvars64.bat" set "VCVARS=%%~fV\VC\Auxiliary\Build\vcvars64.bat"
        for %%E in (BuildTools Community Professional Enterprise) do (
            if exist "%%~fV\%%E\VC\Auxiliary\Build\vcvars64.bat" set "VCVARS=%%~fV\%%E\VC\Auxiliary\Build\vcvars64.bat"
        )
    )
)
if not defined VCVARS (
    echo [NATIVE] FAIL: no Visual Studio with MSVC vcvars64.bat found
    exit /b 1
)
if not exist "%ROOT%build_native" mkdir "%ROOT%build_native"
call "%VCVARS%" >nul 2>&1
cd /d "%ROOT%build_native"
cl /nologo /std:c++17 /EHsc /W3 /utf-8 /Od /I"%ROOT%app\src\main\cpp\include" "%ROOT%app\src\main\cpp\src\text_processor.cpp" "%ROOT%app\src\main\cpp\src\sentence_splitter.cpp" "%ROOT%app\src\main\cpp\src\message_queue.cpp" "%ROOT%app\src\main\cpp\src\player_controller.cpp" "%ROOT%app\src\main\cpp\src\chat_screen_parser.cpp" "%ROOT%app\src\main\cpp\test\native_test.cpp" /Fe:native_test.exe
if errorlevel 1 (
    echo [NATIVE] FAIL: build failed
    exit /b 1
)
.\native_test.exe
rem String-compare the exit code: a crashed test process exits with a
rem negative signed value (e.g. 0xC0000005), which "if errorlevel 1" misses.
set "RC=%ERRORLEVEL%"
if not "%RC%"=="0" (
    echo [NATIVE] FAIL: test suite reported failures ^(exit %RC%^)
    set "FAIL=1"
) else (
    echo [NATIVE] PASS
)

if /i not "%MODE%"=="full" goto :summary

rem ---- gradle gates: lintDebug + assembleDebug (project-local JDK, ----
rem ---- workspace-local gradle home; see build_apk.bat notes)        ----
for /d %%D in ("%ROOT%tools\jdk17\jdk-17*") do (
    set "JAVA_HOME=%%~fD"
    set "PATH=%%~fD\bin;%PATH%"
)
set "GRADLE_USER_HOME=%ROOT%.gradle-home"
if not exist "%GRADLE_USER_HOME%\tmp" mkdir "%GRADLE_USER_HOME%\tmp"
set "TMP=%GRADLE_USER_HOME%\tmp"
set "TEMP=%GRADLE_USER_HOME%\tmp"
set "GRADLE_OPTS=-Djava.io.tmpdir=%GRADLE_USER_HOME%\tmp"
set "ORG_GRADLE_PROJECT_kotlin_compiler_execution_strategy=in-process"
rem Endpoint security blocks java.exe writes outside the project tree, and
rem AGP wants its debug keystore under %USERPROFILE%\.android. Same pattern
rem as build_apk.bat: redirect user.home into the tree and seed the keystore.
set "JAVA_TOOL_OPTIONS=-Duser.home=%ROOT%.android-home"
if not exist "%ROOT%.android-home\.android" mkdir "%ROOT%.android-home\.android"
if not exist "%ROOT%.android-home\.android\debug.keystore" if exist "%USERPROFILE%\.android\debug.keystore" copy /y "%USERPROFILE%\.android\debug.keystore" "%ROOT%.android-home\.android\debug.keystore" >nul
cd /d "%ROOT%"
call "%ROOT%gradlew.bat" --no-daemon --console=plain --continue :app:lintDebug :app:assembleDebug
set "GRC=%ERRORLEVEL%"
if not "%GRC%"=="0" (
    echo [GRADLE] FAIL: lint/assembleDebug failed ^(exit %GRC%^)
    set "FAIL=1"
) else (
    echo [GRADLE] PASS
)

:summary
echo.
if "%FAIL%"=="0" (
    echo ALL SELECTED GATES PASSED
    exit /b 0
) else (
    echo GATES FAILED
    exit /b 1
)
