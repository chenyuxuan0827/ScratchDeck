#!/usr/bin/env bash
# Compiles the pure-Java audio core and runs the desktop unit tests.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
export JAVA_HOME="${JAVA_HOME:?Set JAVA_HOME to JDK 17}"
PATH="$JAVA_HOME/bin:$PATH"
cd "$ROOT"
rm -rf build/core-classes build/test-classes
mkdir -p build/core-classes build/test-classes
# only the pure-Java core (AudioDecoder / MixOutput need android.jar)
javac --release 8 -d build/core-classes \
  app/src/main/java/com/nous/scratchdeck/audio/PcmTrack.java \
  app/src/main/java/com/nous/scratchdeck/audio/ScratchEngine.java \
  app/src/main/java/com/nous/scratchdeck/audio/MixGains.java \
  app/src/main/java/com/nous/scratchdeck/audio/DemoTrack.java
javac --release 8 -cp build/core-classes -d build/test-classes tools/CoreTest.java tools/ScratchDemo.java
java -cp build/core-classes:build/test-classes CoreTest "$@"