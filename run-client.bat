@echo off
cd /d "%~dp0"
if not exist out\ChatClient.class javac -encoding UTF-8 -d out src\*.java
start javaw -cp out ChatClient
