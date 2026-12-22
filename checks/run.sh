#!/bin/sh
# Run from any directory with Python 3 and JDK 17. No Android SDK or Gradle required.
set -eu
cd "$(dirname "$0")/.."
out=$(mktemp -d "${TMPDIR:-/tmp}/steplearn-round.XXXXXXXX")
trap 'rm -rf "$out"' EXIT
python3 checks/check-vocabulary.py "$out/cards.tsv"
python3 checks/check-speech.py
javac --release 17 -encoding UTF-8 -d "$out" \
    app/src/main/java/cn/step/learn/Visits.java checks/VisitsTest.java \
    app/src/main/java/cn/step/learn/Round.java checks/RoundTest.java checks/VocabularyTest.java \
    app/src/main/java/cn/step/learn/GuardState.java checks/GuardTest.java checks/RecoveryTest.java app/src/main/java/cn/step/learn/UsageTransition.java checks/UsageProbeTest.java
java -ea -cp "$out" cn.step.learn.RoundTest
java -ea -cp "$out" cn.step.learn.VisitsTest
java -ea -cp "$out" cn.step.learn.VocabularyTest "$out/cards.tsv"
java -ea -cp "$out" cn.step.learn.GuardTest
java -ea -cp "$out" cn.step.learn.RecoveryTest

java -ea -cp "$out" cn.step.learn.UsageProbeTest
./checks/update.sh
