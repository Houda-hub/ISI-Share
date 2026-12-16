@echo off
cd /d "%~dp0"
chcp 65001 >nul
if exist out rmdir /s /q out
mkdir out
echo Compilation en cours...
javac -encoding UTF-8 -d out -sourcepath src src\isi\share\client\LoginFrame.java src\isi\share\server\ChatServer.java src\isi\share\rmi\AdminConsole.java src\isi\share\rmi\AdminFrame.java src\test\*.java
if errorlevel 1 (
  echo.
  echo ECHEC de la compilation. Verifiez qu'un JDK est installe : javac -version
  exit /b 1
)
echo.
echo Compilation reussie ^(dossier out\^).
echo   1. run-server.bat   : demarre le serveur
echo   2. run-client.bat   : ouvre un client ^(lancez-le plusieurs fois^)
echo   3. run-admin-gui.bat: console d'administration
