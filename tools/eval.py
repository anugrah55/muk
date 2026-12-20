#!/usr/bin/env python3
"""Run one real debug task. The on-device gate always cancels. Safe local changes still happen."""
import argparse
import base64
import re
import secrets
import subprocess
import time

PACKAGE = "io.github.anugrah55.muk"


def adb(*args):
    return subprocess.run(["adb", *args], check=True, capture_output=True, text=True, timeout=15).stdout


def broadcast(*options):
    return adb("shell", "am", "broadcast", "--user", "0", "-n", PACKAGE + "/.EvalReceiver", *options)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("task", help="Public test phrase. Do not put credentials or personal data in shell history.")
    parser.add_argument("--vision", choices=("auto", "text", "image"), default="auto")
    parser.add_argument("--timeout", type=int, default=65)
    parser.add_argument("--fresh", action="store_true", help="Ignore existing evaluation memory and learn this run.")
    parser.add_argument("--no-memory", action="store_true", help="Do not load or save evaluation memory.")
    parser.add_argument("--cloud", action="store_true", help="Test model routing for ordinary shortcuts, except messaging, dialing and clocks.")
    parser.add_argument("--preview-alarm", action="store_true", help="Verify a future date in Samsung Clock without saving.")
    args = parser.parse_args()
    phrase = base64.urlsafe_b64encode(args.task.encode()).decode()
    ticket = secrets.token_hex(6)
    extras = ["--es", "encoded", phrase, "--es", "ticket", ticket, "--es", "vision", args.vision]
    for name, enabled in (("fresh", args.fresh), ("cloud", args.cloud), ("noMemory", args.no_memory),
                          ("previewAlarm", args.preview_alarm)):
        if enabled:
            extras += ["--ez", name, "true"]
    if "result=0" not in broadcast(*extras):
        raise SystemExit("Check debug installation, service and phone unlock.")
    end = time.monotonic() + args.timeout
    try:
        while time.monotonic() < end:
            lines = adb("logcat", "-t", "6500", "-v", "raw", "-s", "MukEval:I", "MukTiming:I").splitlines()
            own = [line for line in lines if line.endswith(" ticket=" + ticket)]
            final = next((line for line in own if line.startswith("RESULT ")), None)
            if final:
                print("\n".join(own))
                return 0 if re.search(r"status=(done|gate)\b", final) else 1
            time.sleep(0.25)
    except KeyboardInterrupt:
        pass
    broadcast("--ez", "stop", "true", "--es", "ticket", ticket)
    raise SystemExit("No matching result. Check the phone, service and debug log.")


if __name__ == "__main__":
    raise SystemExit(main())
