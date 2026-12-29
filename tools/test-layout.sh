#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
export PATH="${JAVA_HOME:?Set JAVA_HOME to JDK 17}/bin:$PATH"
python3 tools/RotationTest.py
mkdir -p build/layout-test
src=app/src/main/java/com/nous/scratchdeck/ConsolePlan.java
if [[ ! -f $src ]]; then echo 'FAIL: no adaptive two-deck layout for landscape or tablet'; exit 1; fi
javac --release 8 -d build/layout-test "$src" tools/LayoutTest.java
java -ea -cp build/layout-test com.nous.scratchdeck.LayoutTest