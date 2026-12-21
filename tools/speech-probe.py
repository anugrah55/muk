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
parser.add_argument("--voice", default="Samantha", help="Installed macOS voice for this public test phrase.")
parser.add_argument("--language", choices=["en-US", "en-IN", "en-GB"], default=None)
parser.add_argument("--listen-only", action="store_true", help="Measure recognition without starting any task or warm-up.")
parser.add_argument("--no-hints", action="store_true", help="Omit on-device app and control hints.")
parser.add_argument("--segments", action="store_true", help="Require complete offline segments in the recognition-only test.")
parser.add_argument("--auto-end", action="store_true", help="Close the synthetic audio segment at Android’s detected endpoint.")
args = parser.parse_args()
if args.auto_end and (args.segments or args.decision):
    parser.error("Choose a single speech mode.")
package = "io.github.anugrah55.muk"
with tempfile.TemporaryDirectory() as tmp:
    audio = Path(tmp) / "phrase.aiff"
    run("say", "-v", args.voice, "-r", "160", "-o", str(audio), args.task)
    pcm = run("ffmpeg", "-loglevel", "error", "-i", str(audio), "-ac", "1", "-ar", "16000",
              "-af", "areverse,silenceremove=start_periods=1:start_threshold=-46dB,areverse,adelay=400:all=1",
              "-f", "s16le", "pipe:1", stdout=subprocess.PIPE).stdout
run("adb", "shell", "-T", "run-as", package, "sh", "-c", "'cat > files/test-phrase.pcm'", input=pcm)
run("adb", "shell", "am", "broadcast", "--user", "0", "-n", package + "/.EvalReceiver",
    "--es", "encoded", base64.urlsafe_b64encode(args.task.encode()).decode(), "--ez", "speechFixture", "true",
    "--ez", "decisionOnly", str(args.decision).lower(),
    "--ez", "listenOnly", str(args.listen_only).lower(), "--ez", "hints", str(not args.no_hints).lower(),
    "--ez", "segments", str(args.segments).lower(), "--ez", "autoEnd", str(args.auto_end).lower(),
    *(["--es", "language", args.language] if args.language else []))
