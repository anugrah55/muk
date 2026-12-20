#!/usr/bin/env python3
"""macOS synthetic English input for the debug-only on-device recognizer probe."""
import argparse
import base64
from pathlib import Path
import subprocess
import tempfile

def run(*args, **kwargs):
    return subprocess.run(args, check=True, **kwargs)

parser = argparse.ArgumentParser()
parser.add_argument("task")
parser.add_argument("--decision", action="store_true", help="Test only the local decision parser. Cannot confirm actions.")
args = parser.parse_args()
package = "io.github.anugrah55.muk"
with tempfile.TemporaryDirectory() as tmp:
    audio = Path(tmp) / "phrase.aiff"
    run("say", "-v", "Samantha", "-r", "160", "-o", str(audio), args.task)
    pcm = run("ffmpeg", "-loglevel", "error", "-i", str(audio), "-ac", "1", "-ar", "16000",
              "-af", "areverse,silenceremove=start_periods=1:start_threshold=-46dB,areverse,adelay=400:all=1",
              "-f", "s16le", "pipe:1", stdout=subprocess.PIPE).stdout
run("adb", "shell", "-T", "run-as", package, "sh", "-c", "'cat > files/test-phrase.pcm'", input=pcm)
run("adb", "shell", "am", "broadcast", "--user", "0", "-n", package + "/.EvalReceiver",
    "--es", "encoded", base64.urlsafe_b64encode(args.task.encode()).decode(), "--ez", "speechFixture", "true",
    "--ez", "decisionOnly", str(args.decision).lower())
