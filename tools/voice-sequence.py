#!/usr/bin/env python3
"""M56 debug smoke test. Two public launches, a silent gap and a spoken stop."""
from pathlib import Path
import subprocess
import tempfile

package = "io.github.anugrah55.muk"


def run(*args, **kwargs):
    return subprocess.run(args, check=True, **kwargs)


with tempfile.TemporaryDirectory() as tmp:
    audio = Path(tmp) / "sequence.aiff"
    for i, phrase in enumerate(("Open Clock", "", "Open sound settings", "Stop listening")):
        pcm = bytes(64000)
        if phrase:
            run("say", "-v", "Aman", "-r", "160", "-o", str(audio), phrase)
            pcm = run("ffmpeg", "-loglevel", "error", "-i", str(audio), "-ac", "1", "-ar", "16000",
                      "-af", "areverse,silenceremove=start_periods=1:start_threshold=-46dB,areverse,adelay=400:all=1",
                      "-f", "s16le", "pipe:1", stdout=subprocess.PIPE).stdout
        run("adb", "shell", "-T", "run-as", package, "sh", "-c", f"'cat > files/sequence-{i}.pcm'", input=pcm)

run("adb", "shell", "am", "broadcast", "--user", "0", "-n", package + "/.EvalReceiver",
    "--ez", "voiceSequence", "true")
