#!/usr/bin/env python3
"""Offline release checks. Do not print matching keys or binary contents."""
import re
import subprocess
import sys
import zipfile
from pathlib import Path

apk, aapt = map(Path, sys.argv[1:3])


def dump(*args):
    return subprocess.check_output([aapt, "dump", *args], text=True)


def require(condition, error):
    if not condition:
        raise SystemExit("Release check failed — " + error)


meta = dump("badging", apk)
manifest = dump("xmltree", apk, "AndroidManifest.xml")
package = "io.github.anugrah55.muk"
for value in [
    f"package: name='{package}'", "sdkVersion:'31'", "targetSdkVersion:'37'",
    "application-label:'.muk'",
]:
    require(value in meta, value)
require("application-debuggable" not in meta, "debuggable application")
expected = {
    "android.permission.INTERNET", "android.permission.RECORD_AUDIO",
    "android.permission.FOREGROUND_SERVICE", "android.permission.FOREGROUND_SERVICE_MICROPHONE",
    "android.permission.READ_CONTACTS", "android.permission.POST_NOTIFICATIONS",
    "com.android.alarm.permission.SET_ALARM",
    package + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
}
require(set(re.findall(r"uses-permission: name='([^']+)'", meta)) == expected, "permission list changed")
for name in ("allowBackup", "usesCleartextTraffic"):
    require(re.search(r"android:" + name + r"\([^)]+\)=\(type 0x12\)0x0\b", manifest), name)
for name in ("MukService", "WakeService", "StopReceiver", "AssistActivity", "MukTile"):
    require(f'"{package}.{name}"' in manifest, name)
for value in ("BIND_ACCESSIBILITY_SERVICE", "BIND_QUICK_SETTINGS_TILE", "android.intent.action.ASSIST"):
    require(value in manifest, value)
for name in ("ProbeReceiver", "EvalReceiver"):
    require(name not in manifest, "shell receiver")
forbidden = re.compile(rb"gsk_[a-zA-Z0-9]{20,}|AQ\.[\w-]{30,}|AIza[\w-]{30,}|sk-or-v1-[a-f0-9]{30,}")
with zipfile.ZipFile(apk) as binary:
    for member in binary.namelist():
        require(not member.lower().endswith((".jks", ".p12", ".pass", ".keystore")), "signing material")
        data = binary.read(member)
        require(not forbidden.search(data), "possible embedded provider credential")
        if member.endswith(".dex"):
            for marker in [b"MukTree", b"MukEval", b"MukProbe", b"__stop_probe__", b"__picker_probe__",
                           b"free-key-input", b"test-phrase.pcm", b"speechFixture", b"DebugPanel", b"SequenceProbe", b"sequence-0.pcm", b"voiceSequence"]:
                require(marker not in data, "debug implementation in DEX")
print("Verified identity, SDK, permissions, component isolation and release contents.")
