@echo off
rem Compile l'APK et l'AAB signes. Prerequis : Android Studio (JDK + SDK)
rem et un fichier keystore.properties a cote de ce script (voir README).
cd /d "%~dp0"
if not defined JAVA_HOME if exist "C:\Program Files\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=C:\Program Files\Android\Android Studio\jbr"
if not exist local.properties if exist "%LOCALAPPDATA%\Android\Sdk" (
  echo sdk.dir=%LOCALAPPDATA:\=\\%\\Android\\Sdk> local.properties
)
call gradlew.bat assembleRelease bundleRelease
if errorlevel 1 (echo. & echo ECHEC de la compilation. & pause & exit /b 1)
copy /y app\build\outputs\apk\release\app-release.apk pve-mobile.apk >nul
copy /y app\build\outputs\bundle\release\app-release.aab pve-mobile.aab >nul
echo.
echo APK : %~dp0pve-mobile.apk
echo AAB (Play Store) : %~dp0pve-mobile.aab
pause
