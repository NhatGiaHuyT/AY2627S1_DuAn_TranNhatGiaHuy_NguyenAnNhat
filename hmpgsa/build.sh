#!/bin/sh
# Compile without Maven/Gradle (JDK 17+). Uses javac if present, else the jdk.compiler module of the JRE.
# Tries --release 17; falls back to -source/-target 17 when the JDK lacks the ct.sym release data.
set -e
cd "$(dirname "$0")"
rm -rf out && mkdir -p out
SRC=$(find src/main/java src/test/java -name '*.java')
if command -v javac >/dev/null 2>&1; then JAVAC="javac"; else JAVAC="java -m jdk.compiler/com.sun.tools.javac.Main"; fi
$JAVAC --release 17 -Xlint:all -d out $SRC 2>/dev/null \
  || $JAVAC -source 17 -target 17 -Xlint:all,-options -d out $SRC
echo "built -> out/"
