#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
SRC=app/src/main/java/ca/sillage/browser
if command -v javac >/dev/null; then
  compiler=(javac)
else
  compiler=(java --add-modules jdk.compiler com.sun.tools.javac.Main)
fi
"${compiler[@]}" -encoding UTF-8 -d "$TMP" "$SRC/NavigationPolicy.java" "$SRC/FocusPolicy.java" tests/PolicyTest.java
java -cp "$TMP" ca.sillage.browser.PolicyTest
