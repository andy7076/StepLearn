#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
out=$(mktemp -d "${TMPDIR:-/tmp}/steplearn-update.XXXXXXXX")
trap 'rm -rf "$out"' EXIT
javac --release 17 -encoding UTF-8 -d "$out" \
    app/src/main/java/cn/step/learn/UpdateRelease.java checks/UpdateTest.java
java -ea -cp "$out" cn.step.learn.UpdateTest
