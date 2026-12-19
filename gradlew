#!/bin/sh
# Gradle wrapper bootstrap script for Cinejamox.
# If gradle-wrapper.jar is absent, GitHub Actions runs: gradle wrapper --gradle-version 8.9

APP_HOME="$(cd "$(dirname "$0")" && pwd -P)"
CLASSPATH="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"

if [ ! -f "$CLASSPATH" ]; then
    echo "Missing gradle/wrapper/gradle-wrapper.jar." >&2
    echo "Run 'gradle wrapper --gradle-version 8.9' once to generate it." >&2
    exit 1
fi

if [ -n "$JAVA_HOME" ]; then
    JAVACMD="$JAVA_HOME/bin/java"
else
    JAVACMD="java"
fi

exec "$JAVACMD" -Xmx64m -Xms64m -classpath "$CLASSPATH" org.gradle.wrapper.GradleWrapperMain "$@"
