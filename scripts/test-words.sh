#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
src=app/src/main/java/io/github/asrkeyboard
out=app/build/word-tests
mkdir -p "$out"
javac --release 17 -encoding UTF-8 -d "$out" "$src/InputLanguage.java" "$src/LetterLayout.java" "$src/WordList.java" \
    "$src/KeyboardSize.java" "$src/FrequentWords.java" \
    "$src/PersonalWords.java" "$src/DictionaryImport.java" "$src/PopupLayout.java" \
    tests/WordListTest.java tests/PopupLayoutTest.java
java -cp "$out" io.github.asrkeyboard.WordListTest
java -cp "$out" io.github.asrkeyboard.PopupLayoutTest
