@echo off
setlocal EnableExtensions DisableDelayedExpansion
pushd "%~dp0" || exit /b 1
set "MODE=%~1"
if not "%~2"=="" goto usage
if "%MODE%"=="" set "MODE=paper"
if "%MODE%"=="--help" goto help
if "%MODE%"=="-h" goto help
if "%MODE%"=="demo" goto detect
if "%MODE%"=="paper" goto detect
if "%MODE%"=="--plan" goto detect
goto usage

:detect
set "JDK="
if defined JAVA_HOME call :checkJdk "%JAVA_HOME%"
if not defined JDK for /f "delims=" %%F in ('where javac.exe 2^>nul') do if not defined JDK call :checkJdk "%%~dpF.."
if not defined JDK for /d %%D in ("%ProgramFiles%\Java\jdk-21*" "%ProgramFiles%\Eclipse Adoptium\jdk-21*" "%ProgramFiles%\Microsoft\jdk-21*" "%ProgramFiles%\Amazon Corretto\jdk21*" "%USERPROFILE%\.jdks\*21*") do if not defined JDK call :checkJdk "%%~fD"
if not defined JDK (
    echo JDK 21 required. Install it and set JAVA_HOME to the JDK directory. 1>&2
    goto error
)
set "JAVA_HOME=%JDK%"
set "PATH=%JAVA_HOME%\bin;%PATH%"
set "MAVEN_SKIP_RC=true"
where mvn.cmd >nul 2>&1
if errorlevel 1 (
    echo Install Apache Maven 3.9 or later and add mvn.cmd to PATH. 1>&2
    goto error
)
call mvn.cmd -v
if errorlevel 1 goto error
if "%MODE%"=="--plan" goto plan

if exist ".venv\" (
    set "PYTHON=.venv\Scripts\python.exe"
    goto checkPython
)
if defined PYTHON goto checkPython
py -3.12 -c "import sys; sys.exit(sys.version_info[:2] != (3, 12))" >nul 2>&1
if not errorlevel 1 (
    py -3.12 run.py "%MODE%"
    goto result
)
set "PYTHON=python.exe"

:checkPython
"%PYTHON%" -c "import sys; sys.exit(sys.version_info[:2] != (3, 12))" >nul 2>&1
if errorlevel 1 (
    echo Python 3.12 required. Check PYTHON or install Python 3.12 with the py launcher. 1>&2
    if exist ".venv\" echo Rename the incompatible .venv directory before retrying. 1>&2
    goto error
)
"%PYTHON%" run.py "%MODE%"
goto result

:plan
call mvn.cmd compile
if errorlevel 1 goto error
call mvn.cmd exec:java -Dexec.mainClass=quantum.Main -Dexec.args=--plan
goto result

:checkJdk
if not exist "%~f1\bin\javac.exe" exit /b 1
if not exist "%~f1\bin\java.exe" exit /b 1
"%~f1\bin\javac.exe" -version 2>&1 | findstr /R /C:"^javac 21\>" >nul
if errorlevel 1 exit /b 1
"%~f1\bin\java.exe" -XshowSettings:properties -version 2>&1 | findstr /L /C:"java.specification.version = 21" >nul
if errorlevel 1 exit /b 1
set "JDK=%~f1"
exit /b 0

:help
echo Usage: run.bat [paper^|demo^|--plan]
popd
exit /b 0
:usage
echo Usage: run.bat [paper^|demo^|--plan] 1>&2
popd
exit /b 2
:result
set "RC=%errorlevel%"
goto finish
:error
set "RC=1"
:finish
popd
if not "%RC%"=="0" if "%~1"=="" if not defined QR_NO_PAUSE pause
exit /b %RC%
