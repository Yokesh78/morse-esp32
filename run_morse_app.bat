@echo off
cd /d "%~dp0"
java -cp "java\out;lib\jSerialComm-2.11.0.jar" MorseESP32App
pause
