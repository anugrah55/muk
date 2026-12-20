#!/usr/bin/env python3
"""Exercise one debug action on the current visible screen. Never supplies approval."""
import argparse
import base64
import json
import subprocess

parser = argparse.ArgumentParser()
parser.add_argument("action", help='A JSON object, e.g. {"tool":"home"}, or stop')
args = parser.parse_args()
arg = args.action
if arg != "stop":
    assert isinstance(json.loads(arg), dict)
    arg = base64.urlsafe_b64encode(arg.encode()).decode()
subprocess.run(["adb", "shell", "am", "broadcast", "--user", "0", "-n",
                "io.github.anugrah55.muk/.ActionReceiver", "--es", "action", arg], check=True)
