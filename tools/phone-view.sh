#!/bin/sh
# In-memory device preview for a developer. Emits a base64 JPEG, never creates a file.
set -eu
adb exec-out screencap -p | ffmpeg -hide_banner -loglevel error -i pipe:0 -frames:v 1 -vf scale=468:-2 -f image2pipe -vcodec mjpeg -q:v 3 pipe:1 | base64
