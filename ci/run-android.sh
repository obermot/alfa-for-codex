#!/usr/bin/env bash
set -u
api="${1:-30}"
adb logcat -c
args=()
if [[ "$api" == 26 ]]; then
  args+=("-Pandroid.testInstrumentationRunnerArguments.class=lab.recovery.engines.PreservationTest,lab.recovery.engines.ClosedGateTest,lab.recovery.engines.EvolutionRoomTest,lab.recovery.engines.DiagnosticSupervisorTest")
fi
gradle --no-daemon :app:connectedDebugAndroidTest "${args[@]}"
result=$?
adb logcat -d -s RECOVERY_LAB:I AndroidRuntime:E || true
exit "$result"
