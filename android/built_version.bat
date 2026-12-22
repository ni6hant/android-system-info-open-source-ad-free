@echo off
REM ===========================================================================
REM Builds a signed release APK and a Play Store AAB for any Android project.
REM
REM Drop built_version.bat and signing.init.gradle together in a project and
REM run built_version.bat - no project files need to be edited.
REM
REM Signing material is read from keystore.properties:
REM   default folder below, or pass a path, or set BIHARI_KEYSTORE_PROPERTIES.
REM
REM Usage:
REM   built_version.bat
REM   built_version.bat "D:\...\keystore.properties"
REM   built_version.bat "D:\...\some_app_folder"
REM
REM Outputs are copied to dist\ as <project>-<version>.apk / .aab.
REM ===========================================================================
setlocal

REM ----------------------------- configuration -------------------------------
REM Absolute path of the folder holding the signing material.
set "DEFAULT_KEYSTORE_DIR=D:\@Projects\@AndroidApps\@KeyStore\for_making_apps"
REM Set to 1 to add --offline (no network, populated Gradle cache).
if /i "%BIHARI_GRADLE_OFFLINE%"=="1" (set "GRADLE_ARGS=--offline") else (set "GRADLE_ARGS=")
REM ---------------------------------------------------------------------------

cd /d "%~dp0"

set "SIGNING_SCRIPT=%~dp0signing.init.gradle"
if not exist "%SIGNING_SCRIPT%" (
    echo ERROR: signing.init.gradle must sit next to this file:
    echo        %SIGNING_SCRIPT%
    exit /b 1
)

set "KEYSTORE_PROPERTIES="
if not "%~1"=="" (
    if exist "%~1\" (
        set "KEYSTORE_PROPERTIES=%~1\keystore.properties"
    ) else (
        set "KEYSTORE_PROPERTIES=%~1"
    )
) else (
    set "KEYSTORE_PROPERTIES=%DEFAULT_KEYSTORE_DIR%\keystore.properties"
)
if not "%BIHARI_KEYSTORE_PROPERTIES%"=="" set "KEYSTORE_PROPERTIES=%BIHARI_KEYSTORE_PROPERTIES%"

if not exist "%KEYSTORE_PROPERTIES%" (
    echo ERROR: keystore.properties not found at:
    echo        %KEYSTORE_PROPERTIES%
    echo.
    echo Usage: built_version.bat ["absolute\path\to\keystore.properties" ^| "folder"]
    if exist "%DEFAULT_KEYSTORE_DIR%" (
        echo Contents of %DEFAULT_KEYSTORE_DIR%:
        dir /b "%DEFAULT_KEYSTORE_DIR%"
    ) else (
        echo The default signing folder does not exist:
        echo        %DEFAULT_KEYSTORE_DIR%
    )
    exit /b 1
)

REM The init script reads this environment variable.
set "BIHARI_KEYSTORE_PROPERTIES=%KEYSTORE_PROPERTIES%"

REM Standard single-module layout (app\build.gradle...) or the root itself.
if exist "app\build.gradle.kts" (
    set "MODULE_DIR=app"
    set "TASK_PREFIX=:app:"
) else if exist "app\build.gradle" (
    set "MODULE_DIR=app"
    set "TASK_PREFIX=:app:"
) else (
    set "MODULE_DIR=."
    set "TASK_PREFIX="
)

echo Building signed artifacts with signing from:
echo   %KEYSTORE_PROPERTIES%
echo.

call gradlew.bat %GRADLE_ARGS% --init-script "%SIGNING_SCRIPT%" %TASK_PREFIX%assembleRelease %TASK_PREFIX%bundleRelease
if errorlevel 1 (
    echo.
    echo BUILD FAILED.
    exit /b 1
)

set "APK=%MODULE_DIR%\build\outputs\apk\release\app-release.apk"
set "AAB=%MODULE_DIR%\build\outputs\bundle\release\app-release.aab"
set "META=%MODULE_DIR%\build\outputs\apk\release\output-metadata.json"

set "VERSION_NAME=unknown"
set "VERSION_CODE=unknown"
if exist "%META%" (
    for /f "tokens=2 delims=:" %%A in ('findstr /c:"versionName" "%META%"') do set "VERSION_NAME=%%A"
    for /f "tokens=2 delims=:" %%A in ('findstr /c:"versionCode" "%META%"') do set "VERSION_CODE=%%A"
)
set "VERSION_NAME=%VERSION_NAME: =%"
set "VERSION_NAME=%VERSION_NAME:"=%"
set "VERSION_NAME=%VERSION_NAME:,=%"
set "VERSION_CODE=%VERSION_CODE: =%"
set "VERSION_CODE=%VERSION_CODE:"=%"
set "VERSION_CODE=%VERSION_CODE:,=%"

for %%I in ("%CD%") do set "PROJECT_NAME=%%~nxI"
REM Prefer rootProject.name from settings (this script lives in android\, so
REM the folder name alone would wrongly produce "android-2.0.0.apk").
if exist "settings.gradle.kts" (
    for /f "tokens=2 delims==" %%A in ('findstr /c:"rootProject.name" settings.gradle.kts') do set "PROJECT_NAME=%%A"
)
if exist "settings.gradle" (
    for /f "tokens=2 delims==" %%A in ('findstr /c:"rootProject.name" settings.gradle') do set "PROJECT_NAME=%%A"
)
set "PROJECT_NAME=%PROJECT_NAME: =%"
set "PROJECT_NAME=%PROJECT_NAME:"=%"
set "PROJECT_NAME=%PROJECT_NAME:'=%"
set "DIST=%CD%\dist"
if not exist "%DIST%" mkdir "%DIST%"

if exist "%APK%" (
    copy /y "%APK%" "%DIST%\%PROJECT_NAME%-%VERSION_NAME%.apk" >nul
    echo   %DIST%\%PROJECT_NAME%-%VERSION_NAME%.apk - install or GitHub release
) else (
    echo WARNING: no release APK produced at %APK%
)
if exist "%AAB%" (
    copy /y "%AAB%" "%DIST%\%PROJECT_NAME%-%VERSION_NAME%.aab" >nul
    echo   %DIST%\%PROJECT_NAME%-%VERSION_NAME%.aab - upload to Play Console
) else (
    echo WARNING: no release AAB produced at %AAB%
)

echo.
echo DONE - version %VERSION_NAME% ^(%VERSION_CODE%^).
echo Increase the app's versionCode before the next Play Store upload.
endlocal
