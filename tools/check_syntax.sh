#!/usr/bin/env bash
# Syntax parsing only. Not Android compilation/type checking.
set -euo pipefail
cd "$(dirname "$0")/.."
KOTLIN_HOME="$(cd "$(dirname "$(command -v kotlinc)")/.." && pwd)"
mkdir -p .verification
kotlinc tools/SyntaxCheck.kt -cp "$KOTLIN_HOME/lib/kotlin-compiler.jar" -d .verification/syntax-check.jar
java -Dfile.encoding=UTF-8 -cp ".verification/syntax-check.jar:$KOTLIN_HOME/lib/*" SyntaxCheckKt "$PWD"
