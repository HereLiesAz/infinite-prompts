#!/bin/sh
# The central Android release workflow runs `chmod +x gradlew` at the repository root. The Gradle project lives
# in android/, so this stub exists only to satisfy that step; builds run android/gradlew (see docs/RELEASE.md).
exec "$(dirname "$0")/android/gradlew" "$@"
