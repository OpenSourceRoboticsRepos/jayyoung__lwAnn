#!/usr/bin/env bash
# Headless lwAnn demo: Xvfb + java.awt.Robot harness (docker/harness/lwAnn/LwAnnDemo.java).
#  1. mkdata   - 5 synthetic 640x480 jpg scenes (scene_000..002/rgb.jpg, flat/view_a.jpg, flat/view_b.jpg)
#  2. annotate - start lwAnn, File > Load Directory, add labels, draw, erase, undo, h/j/k keys,
#                navigate scenes, close the window
#  3. reload   - start lwAnn again (new JVM), reload the directory, compare every label/stroke/mask
# Env: LWANN_JAR [/opt/lwAnn/build/lwAnn.jar]  DATA_DIR [/tmp/lwann_data]  OUT_DIR [/out]
# Prints "[demo] RESULT: PASS|FAIL".
set -u
JAR="${LWANN_JAR:-/opt/lwAnn/build/lwAnn.jar}"
DATA="${DATA_DIR:-/tmp/lwann_data}"
OUT="${OUT_DIR:-/out}"
H=/opt/lwAnn/build/harness
mkdir -p "$OUT" && rm -rf "$DATA" && mkdir -p "$DATA"
echo "[demo] java: $(java -version 2>&1 | head -1); jar under test: $JAR"

Xvfb :99 -screen 0 1280x1024x24 -nolisten tcp >/tmp/xvfb.log 2>&1 &
XPID=$!
export DISPLAY=:99
sleep 2
# A window manager, as on a desktop: without one, lwAnn's menu bar (set after setVisible) is
# never laid out and stays 0x0 (LWANN_WM=none reproduces that).
if [ "${LWANN_WM:-openbox}" != none ]; then openbox >/tmp/wm.log 2>&1 & WPID=$!; sleep 1; fi

CP="$JAR:$H"
java -cp "$CP" lwAnn.LwAnnDemo mkdata "$DATA" || { echo "[demo] RESULT: FAIL (mkdata)"; kill $XPID; exit 1; }

echo "[demo] === phase 1: annotate ==="
timeout 300 java -cp "$CP" lwAnn.LwAnnDemo annotate "$DATA" "$OUT" "$OUT/state.properties" > "$OUT/annotate.log" 2>&1
rc1=$?
grep -oE '\[(check|state|info|phase)\] .*' "$OUT/annotate.log"

echo "[demo] files written by lwAnn:"
find "$DATA" -type f ! -name '*.jpg' -printf '  %P  %s bytes\n' | sort

echo "[demo] === phase 2: restart and reload ==="
timeout 300 java -cp "$CP" lwAnn.LwAnnDemo reload "$DATA" "$OUT" "$OUT/state.properties" > "$OUT/reload.log" 2>&1
rc2=$?
grep -oE '\[(check|state|info|phase)\] .*' "$OUT/reload.log"

kill ${WPID:-} $XPID 2>/dev/null
cp -r "$DATA" "$OUT/data" 2>/dev/null
if [ $rc1 -eq 0 ] && [ $rc2 -eq 0 ]; then
  echo "[demo] RESULT: PASS (annotate rc=$rc1, reload rc=$rc2; screenshots in $OUT)"; exit 0
else
  echo "[demo] RESULT: FAIL (annotate rc=$rc1, reload rc=$rc2; see $OUT/*.log)"; exit 1
fi
