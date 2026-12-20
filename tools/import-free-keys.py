#!/usr/bin/env python3
"""Debug-only provisioning for the owner's test device. No secrets in argv or files."""
from getpass import getpass
import subprocess
import time

app = "io.github.anugrah55.muk"
pipe = "files/free-key-input"
print("Only use free accounts with billing disabled. Leave blank to skip a provider.")
keys = [getpass(name + " free key: ") for name in ("Groq", "Gemini")]
if not any(keys):
    raise SystemExit("Nothing to import")
if any(key and not 20 <= len(key) <= 300 for key in keys):
    raise SystemExit("Invalid key length")

def exists():
    return subprocess.run(["adb", "shell", "run-as", app, "test", "-p", pipe],
                          stdout=subprocess.DEVNULL).returncode == 0

if exists():
    raise SystemExit("Another import is still active.")
proc = subprocess.Popen(["adb", "shell", "am", "broadcast", "--user", "0",
                         "-n", app + "/.ProbeReceiver", "--ez", "importFreeKeys", "true"],
                        stdout=subprocess.DEVNULL)
for _ in range(40):
    if exists():
        break
    time.sleep(.1)
else:
    raise SystemExit("No debug receiver or pipe available.")
subprocess.run(["adb", "shell", "-T", "run-as", app, "sh", "-c",
                "'test -p files/free-key-input && cat > files/free-key-input'"],
               input=("\n".join(keys) + "\n").encode(), check=True, timeout=6)
proc.wait(timeout=7)
print("Import complete. Check saved provider names in the app.")
