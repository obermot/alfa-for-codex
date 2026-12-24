#!/usr/bin/env bash
set -u
adb logcat -c
gradle --no-daemon :app:connectedDebugAndroidTest
result=$?
adb logcat -d -s RECOVERY_LAB:I AndroidRuntime:E || true
exit "$result"
