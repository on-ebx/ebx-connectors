#!/usr/bin/env bash
# Checks that the Eclipse project of the sample compiles against exactly the SPI that ebx-connectors/build-spi.sh packs.
#
# Why: the SPI jar is a build output (ignored by git), so a project that named lib/ebx-connectors-spi.jar opened in Eclipse
# with that entry "missing" after a plain clone. The project now links the module's sources (connectors-spi-src, with an
# "including" filter) and its pinned Jackson jars (connectors-runtime-libs). This check fails when the filter and the file list
# of build-spi.sh drift apart, or when a linked jar no longer exists.
set -euo pipefail
HERE="$(cd "$(dirname "$0")/.." && pwd)"
MODULE="$HERE/../ebx-connectors"
fail=0

# files build-spi.sh compiles, as paths under src/main/java
expected="$(grep -o '"\$SRC"/com/on/ebx/connect/spi/\*\.java\|"\$SRC/com/on/ebx/connect/core/[A-Za-z0-9]*\.java"' "$MODULE/build-spi.sh" \
	| sed -e 's/^"\$SRC"\///' -e 's/^"\$SRC\///' -e 's/"$//' | LC_ALL=C sort -u)"
# the "including" filter of the linked source folder
included="$(grep 'path="connectors-spi-src"' "$HERE/.classpath" | sed -e 's/.*including="//' -e 's/".*//' | tr '|' '\n' | LC_ALL=C sort -u)"

if [[ -z "$expected" ]]; then
	echo "FAIL: no SPI file list found in $MODULE/build-spi.sh" >&2; fail=1
fi
if [[ "$expected" != "$included" ]]; then
	echo "FAIL: the Eclipse filter of connectors-spi-src differs from the files of build-spi.sh" >&2
	diff <(printf '%s\n' "$expected") <(printf '%s\n' "$included") >&2 || true
	fail=1
fi
for link in "PARENT-1-PROJECT_LOC/ebx-connectors/src/main/java" "PARENT-1-PROJECT_LOC/ebx-connectors/runtime-libs"; do
	if ! grep -q "<locationURI>$link</locationURI>" "$HERE/.project"; then
		echo "FAIL: .project does not link $link" >&2; fail=1
	fi
done
while IFS= read -r jar; do
	if [[ ! -f "$MODULE/runtime-libs/$jar" ]]; then
		echo "FAIL: .classpath names connectors-runtime-libs/$jar, absent from ebx-connectors/runtime-libs" >&2; fail=1
	fi
done < <(grep -o 'connectors-runtime-libs/[^"]*\.jar' "$HERE/.classpath" | sed 's/connectors-runtime-libs\///')
if grep -q 'lib/ebx-connectors-spi.jar' "$HERE/.classpath"; then
	echo "FAIL: .classpath still names lib/ebx-connectors-spi.jar, which a clone does not have" >&2; fail=1
fi
if [[ $fail -ne 0 ]]; then exit 1; fi
echo "PASS: Eclipse project of the extension sample = the SPI of build-spi.sh ($(printf '%s\n' "$expected" | wc -l | tr -d ' ') entries)"
