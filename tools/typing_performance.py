#!/usr/bin/env python3
"""Run opt-in, fixed-fixture component timings on an explicitly selected emulator.

Does not build, install, type into an editor, enable an IME, read logcat, or access
the network. Only the diagnostic JSON is saved; raw instrumentation output is not.
"""
import argparse
import json
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
MARKER = "TYPING_PERF_JSON "
TEST_CLASS = "me.djyx.modularime.TypingPerformanceDiagnosticTest"
RUNNER = "me.djyx.modularime.test/androidx.test.runner.AndroidJUnitRunner"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", default="emulator-5554", help="Explicit emulator serial; physical devices are rejected")
    parser.add_argument("--label", required=True, help="Short baseline/result label, without input content")
    parser.add_argument("--stage", choices=("all", "lexical", "rime", "render"), default="all")
    parser.add_argument("--rounds", type=int, choices=range(1, 6), default=2)
    parser.add_argument("--learned-words", type=int, default=512, help="Synthetic learned counts from bundled words, 0..5000")
    parser.add_argument("--english-pair", action="store_true", help="Also alternate the exact old/new English algorithms in one process and validate every result")
    parser.add_argument("--fresh-process", action="store_true", help="Force-stop only the target/test packages before instrumentation")
    parser.add_argument("--output", type=Path, help="Default: .dev/typing-perf/LABEL.json")
    parser.add_argument("--timeout", type=int, default=900, help="Instrumentation timeout in seconds")
    args = parser.parse_args()
    if not re.fullmatch(r"emulator-\d+", args.serial):
        parser.error("This diagnostic runner is restricted to an explicit emulator serial")
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.-]{0,63}", args.label):
        parser.error("Use a short ASCII label containing letters, digits, underscore, dot or hyphen")
    if not 0 <= args.learned_words <= 5000:
        parser.error("--learned-words must be in 0..5000")
    if args.english_pair and args.stage not in ("all", "lexical"):
        parser.error("--english-pair requires --stage all or lexical")
    if not 30 <= args.timeout <= 1800:
        parser.error("--timeout must be in 30..1800 seconds")
    adb = ROOT / ".dev/android-sdk/platform-tools/adb.exe"
    if not adb.is_file():
        raise RuntimeError("Project-local ADB is missing; prepare the development toolchain first")
    base = [str(adb), "-s", args.serial]

    def run(*command, timeout=30):
        result = subprocess.run(base + list(command), text=True, encoding="utf-8", errors="replace",
                                capture_output=True, timeout=timeout)
        if result.returncode:
            # Do not echo arbitrary device output into a supposedly metrics-only report.
            raise RuntimeError("An explicit diagnostic ADB command failed")
        return result.stdout

    if run("shell", "getprop", "ro.kernel.qemu").strip() != "1":
        raise RuntimeError("The selected target is not an emulator")
    if run("shell", "getprop", "sys.boot_completed").strip() != "1":
        raise RuntimeError("The selected emulator has not completed booting")
    if args.fresh_process:
        run("shell", "am", "force-stop", "me.djyx.modularime")
        run("shell", "am", "force-stop", "me.djyx.modularime.test")
    output = run("shell", "am", "instrument", "-w", "-r", "-e", "class", TEST_CLASS,
                 "-e", "benchmarkTyping", "true", "-e", "typingPerfStage", args.stage,
                 "-e", "typingPerfRounds", str(args.rounds), "-e", "typingPerfLearnedWords", str(args.learned_words),
                 "-e", "typingPerfEnglishPair", str(args.english_pair).lower(),
                 RUNNER, timeout=args.timeout)
    payloads = [line.split(MARKER, 1)[1].strip() for line in output.splitlines() if MARKER in line]
    if len(payloads) != 1 or "FAILURES!!!" in output or "INSTRUMENTATION_FAILED" in output or not re.search(r"OK \(\d+ tests?\)", output):
        raise RuntimeError("Diagnostic did not pass or return exactly one report; raw device output was not saved")
    report = json.loads(payloads[0])
    if report.get("schema") != 1 or report.get("stage") != args.stage or not report.get("metrics"):
        raise RuntimeError("Unexpected diagnostic report format")
    if args.english_pair and (not report.get("english_pair") or "english_pair_indexed" not in report["metrics"]):
        raise RuntimeError("Installed diagnostic does not support the requested paired English measurement")
    revision = subprocess.run(["git", "rev-parse", "HEAD"], cwd=ROOT, text=True, capture_output=True)
    commit = revision.stdout.strip() if revision.returncode == 0 else None
    result = {
        "label": args.label,
        "source_commit": commit,
        "fresh_process_requested": args.fresh_process,
        "english_pair_requested": args.english_pair,
        "native_optimization_verified": False,
        "measurement": report,
    }
    destination = args.output or ROOT / ".dev/typing-perf" / (args.label + ".json")
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(result, ensure_ascii=False, indent=2))
    print(f"Saved aggregate metrics: {destination}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except (RuntimeError, OSError, ValueError, subprocess.TimeoutExpired) as error:
        print(f"Typing diagnostic failed: {error}", file=sys.stderr)
        sys.exit(1)
