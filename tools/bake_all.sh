#!/bin/sh
# Bakes the light of every level (or of those given, e.g. "0,9,44") with Blender Cycles.
# Needs Blender as a Python module with the denoiser and Pillow:
#   python3.11 -m venv /opt/bpyenv && /opt/bpyenv/bin/pip install bpy pyoidn pillow
# BLENDER_PY: that Python (default /opt/bpyenv/bin/python); SAMPLES: path-tracing samples per texel.
set -e
cd "$(dirname "$0")/.."
PY=${BLENDER_PY:-/opt/bpyenv/bin/python}
DUMP=${LMDUMP:-$PWD/build/lmdump}
rm -rf "$DUMP"; mkdir -p "$DUMP"
LMBAKE=${1:-all} LMDUMP=$DUMP ./gradlew :core:cleanTest :core:test --tests kt3.LmBakeTest --console=plain -q
for f in "$DUMP"/L*.bin; do
  n=$(basename "$f" .bin)
  "$PY" tools/lightbake.py "$f" "core/src/main/resources/lm/$n.jpg" "${SAMPLES:-48}" 2>&1 | grep -E "^baked|rror"
done
