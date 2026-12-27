@echo off
chcp 65001 >nul <nul
setlocal EnableExtensions
cd /d "%~dp0.."
call "%~dp0env.cmd"

if not defined JAVA (
    echo [ERROR] java not found. Install JDK 8 or newer and add its bin folder
    echo         to PATH or set JAVA_HOME environment variable.
    exit /b 1
)
if not exist "out\lesson06\task1\Main.class" (
    call "%~dp0build.cmd"
    if errorlevel 1 exit /b 1
)

rem Урок 6, задача 1 — клиент отправки картинки.
rem Usage: scripts\run-task1.cmd [host] [port]
"%JAVA%" -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp "out" lesson06.task1.Main %*
exit /b %ERRORLEVEL%
