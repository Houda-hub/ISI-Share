#!/bin/sh
# Compile le projet (javac si présent, sinon le module jdk.compiler du JRE).
cd "$(dirname "$0")"
rm -rf out && mkdir out
ENTRY="src/isi/share/client/LoginFrame.java src/isi/share/server/ChatServer.java src/isi/share/rmi/AdminConsole.java src/isi/share/rmi/AdminFrame.java src/test/*.java"
if command -v javac >/dev/null 2>&1; then javac -encoding UTF-8 -d out -sourcepath src $ENTRY
else java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -d out -sourcepath src $ENTRY; fi
