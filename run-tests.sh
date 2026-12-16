#!/bin/sh
cd "$(dirname "$0")"; java -Djava.awt.headless=true -Dfile.encoding=UTF-8 -cp "out:lib/*" AllTests
