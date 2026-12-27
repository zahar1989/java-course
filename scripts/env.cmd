@echo off
rem Helper script: defines JAVAC, JAVA and RELEASE_OPT variables. Called by other scripts.
set "JAVAC="
for %%I in (javac.exe) do if not "%%~$PATH:I"=="" set "JAVAC=%%~$PATH:I"
if not defined JAVAC if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javac.exe" set "JAVAC=%JAVA_HOME%\bin\javac.exe"

set "JAVA="
if defined JAVAC for %%I in ("%JAVAC%") do if exist "%%~dpIjava.exe" set "JAVA=%%~dpIjava.exe"
if not defined JAVA for %%I in (java.exe) do if not "%%~$PATH:I"=="" set "JAVA=%%~$PATH:I"
if not defined JAVA if defined JAVA_HOME if exist "%JAVA_HOME%\bin\java.exe" set "JAVA=%JAVA_HOME%\bin\java.exe"

rem JDK 9+ can target Java 8 bytecode with --release 8; JDK 8 does it by default.
set "RELEASE_OPT="
if not defined JAVAC exit /b 0
"%JAVAC%" --release 8 -version >nul 2>&1
if not errorlevel 1 set "RELEASE_OPT=--release 8 -Xlint:-options"
exit /b 0
