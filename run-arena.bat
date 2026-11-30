@echo off
cd /d "%~dp0"
echo Compiling MultiplayerQuizArena...
if not exist bin mkdir bin
javac -d bin src\server\*.java src\client\*.java
if errorlevel 1 (
    echo Compilation failed! Make sure JDK is installed and on your PATH.
    pause
    exit /b 1
)
echo Launching Server Host Dashboard...
start "" javaw -cp bin server.GameServer
