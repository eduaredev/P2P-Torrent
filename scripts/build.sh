#!/usr/bin/env bash
set -e
cd "$(dirname "$0")/.."
rm -rf out
mkdir -p out
javac -encoding UTF-8 --release 17 -d out $(find src/main/java -name "*.java")
echo "Compilado en out/"
