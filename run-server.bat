@echo off
cd /d "%~dp0"
chcp 65001 >nul
java -Dfile.encoding=UTF-8 -cp "out;lib/*" isi.share.server.ChatServer %*
