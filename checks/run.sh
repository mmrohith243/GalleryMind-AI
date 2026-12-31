#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
java -m jdk.compiler/com.sun.tools.javac.Main -d "$out" app/src/main/java/com/gallerymind/ai/ai/contextguard/PrivateFields.java checks/FieldChecks.java
java -cp "$out" FieldChecks
