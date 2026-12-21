#!/usr/bin/env python3
"""M56 debug smoke test. Two public launches, a silent gap and a spoken stop."""
import argparse
from pathlib import Path
import subprocess
import tempfile

package = "io.github.anugrah55.muk"
parser = argparse.ArgumentParser()
parser.add_argument("--voice", default="Aman")
parser.add_argument("--alternate", action="store_true")
args = parser.parse_args()
phrases = ("Open battery settings", "", "Open Calculator", "Stop") if args.alternate else (
    "Open Clock", "", "Open sound settings", "Stop listening")


def run(*args, **kwargs):
    return subprocess.run(args, check=True, **kwargs)


with tempfile.TemporaryDirectory() as tmp:
    audio = Path(tmp) / "sequence.aiff"
    for i, phrase in enumerate(phrases):
        pcm = bytes(64000)
        if phrase:
            run("say", "-v", args.voice, "-r", "160", "-o", str(audio), phrase)
            pcm = run("ffmpeg", "-loglevel", "error", "-i", str(audio), "-ac", "1", "-ar", "16000",
                      "-af", "areverse,silenceremove=start_periods=1:start_threshold=-46dB,areverse,adelay=400:all=1",
                      "-f", "s16le", "pipe:1", stdout=subprocess.PIPE).stdout
        run("adb", "shell", "-T", "run-as", package, "sh", "-c", f"'cat > files/sequence-{i}.pcm'", input=pcm)

run("adb", "shell", "am", "broadcast", "--user", "0", "-n", package + "/.EvalReceiver",
    "--ez", "voiceSequence", "true", "--ez", "alternate", str(args.alternate).lower())
