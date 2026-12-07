#!/bin/sh
# Root shim: the central Android release workflows (HereLiesAz/workflows) assume a Gradle
# wrapper at the repository root, but this repository's wrapper lives in android/. The release
# profiles run the real build from android/ themselves; this exists so the generic
# `chmod +x gradlew` step finds a file, and delegates if anything calls it.
d=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
cd "$d/android" && exec ./gradlew "$@"
