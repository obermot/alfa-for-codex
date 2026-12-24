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
if [[ "$result" != 0 ]]; then
  adb shell dumpsys jobscheduler > app/build/recovery-jobscheduler.txt || true
  adb logcat -d -s JobScheduler:I JobServiceContext:I JobSchedulerService:I > app/build/recovery-job-logcat.txt || true
fi
exit "$result"
