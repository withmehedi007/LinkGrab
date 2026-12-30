#!/usr/bin/env bash
# Builds the app on Windows with Android Studio's own Java. Java's internal sockets need a normal folder, because
# some apps give their terminals a private temp folder where those sockets do not work.
cd "$(dirname "$0")"
export JAVA_HOME="C:/Program Files/Android/Android Studio/jbr"
export JAVA_TOOL_OPTIONS="\"-Djdk.net.unixdomain.tmpdir=$(cygpath -m "$USERPROFILE")/.gradle\""
./gradlew "${@:-assembleDebug}" --console=plain
