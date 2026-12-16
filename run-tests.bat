@echo off
cd /d "%~dp0"
chcp 65001 >nul
java -Djava.awt.headless=true -Dfile.encoding=UTF-8 -cp "out;lib/*" AllTests
