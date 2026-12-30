@echo off
setlocal
cd /d "%~dp0"
call mvnw.cmd -B -ntp clean package
set "result=%errorlevel%"
if "%result%"=="0" echo Ready: target\Mayak-0.9.1.jar
if /i not "%~1"=="--no-pause" pause
exit /b %result%
