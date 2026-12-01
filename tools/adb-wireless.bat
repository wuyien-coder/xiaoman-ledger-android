@echo off
setlocal EnableExtensions
set "ADB=D:\android-build-tools\android-sdk\platform-tools\adb.exe"
set "CFG=%~dp0adb-wireless.cfg"
set "APK=%~dp0..\app\build\outputs\apk\debug\app-debug.apk"

if "%~1"=="" goto usage
if /i "%~1"=="status" goto status
if /i "%~1"=="pair" goto pair
if /i "%~1"=="connect" goto connect
if /i "%~1"=="quick" goto quick
if /i "%~1"=="save" goto save
if /i "%~1"=="install" goto install
if /i "%~1"=="launch" goto launch
if /i "%~1"=="log" goto log
if /i "%~1"=="usb2wifi" goto usb2wifi
goto usage

:pair
if "%~2"=="" goto usage
echo %~3| "%ADB%" pair %~2
goto end

:connect
if "%~2"=="" goto usage
"%ADB%" connect %~2
echo %~2> "%CFG%"
goto status

:quick
if not exist "%CFG%" (
  echo No saved device. Run: adb-wireless.bat connect IP:PORT
  goto end
)
set /p TARGET=<"%CFG%"
"%ADB%" connect %TARGET%
goto status

:save
if "%~2"=="" goto usage
echo %~2> "%CFG%"
echo Saved %~2
goto end

:status
"%ADB%" devices -l
goto end

:install
"%ADB%" wait-for-device >nul
"%ADB%" install -r "%APK%"
goto end

:launch
"%ADB%" wait-for-device >nul
"%ADB%" shell am start -n com.xiaoman.ledger/.MainActivity
goto end

:log
"%ADB%" wait-for-device >nul
"%ADB%" logcat
goto end

:usb2wifi
"%ADB%" tcpip 5555
echo USB mode switched. Unplug cable, then run: adb-wireless.bat connect PHONE_IP:5555
goto end

:usage
echo.
echo Xiaoman Ledger - ADB Wireless Helper
echo.
echo Usage: adb-wireless.bat ^<command^> [args]
echo.
echo   status                    List connected ADB devices
echo   pair IP:PAIR_PORT CODE    Pair device (Android 11+, pair port)
echo   connect IP:PORT           Connect and remember endpoint
echo   quick                     Reconnect with saved endpoint
echo   save IP:PORT              Save endpoint without connecting
echo   install                   Install app-debug.apk
echo   launch                    Launch MainActivity
echo   log                       Show logcat
echo   usb2wifi                  Android 10-: switch USB to tcpip 5555
echo.
goto end

:end
endlocal
