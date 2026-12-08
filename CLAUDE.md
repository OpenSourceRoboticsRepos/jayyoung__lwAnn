# CLAUDE.md

## What this is

lwAnn ("lightweight Annotation") is a small Java Swing tool for painting per-pixel object labels
on jpg images. It is the code release of J. Young et al., "Semantic web-mining and deep vision for
lifelong object discovery" (ICRA 2017), but it is only a supporting tool (scene annotation). The
paper's web-mining and deep-vision pipeline is **not** in this repository, so none of the paper's
quantitative results can be reproduced from it.

Main features (README): load a directory (recursive jpg scan), add/delete labels, paint with the
left mouse button, erase with the right button, brush-size slider or `k`, `ctrl+z` undo,
`h` hide / `j` 50% opacity, left/right arrows to move between scenes, and automatic persistence.

## Layout

- `src/lwAnn/Main.java` - entry point, creates a `DrawingBoard`.
- `src/lwAnn/DrawingBoard.java` - the JFrame (1220x816, not resizable): File menu (Load Directory,
  Goto Scene), private inner classes `LabelTools` (label list, Add/Delete, brush slider) and
  `PaintSurface` (1024x768 image + label canvases, mouse drawing/erasing, undo/redo stacks),
  key handling, directory scan, save/load.
- `src/lwAnn/SceneDataModel.java` - list of `LabelRegister`s, serialized with Java serialization to
  `<image dir>/lwann_data.dat`; on write it also dumps each non-empty label mask as
  `<uuid>_<label>_.png` in the same directory.
- `src/lwAnn/LabelRegister.java` - one label: name, random colour, strokes, 1024x768 ARGB canvas
  (serialized as PNG inside the .dat).
- `src/lwAnn/BrushSequence.java` - one stroke: list of brush ellipses.
- `bin/lwAnn.jar` - prebuilt runnable jar (Java 7 class files, `Main-Class: lwAnn.Main`).
- No build system: Eclipse project files only (`.classpath` targets JavaSE-1.7).

Important behaviour: data is stored **per directory**, not per image. The intended dataset layout
is one image per scene directory; two jpgs in the same folder share one `lwann_data.dat` (same
labels and drawings).

## Build / run (without Docker)

```
mkdir -p build/classes && javac -d build/classes src/lwAnn/*.java
java -cp build/classes lwAnn.Main          # or: java -jar bin/lwAnn.jar
```
Any JDK from 7 to 21 compiles it (warnings only).

## Docker (OSRR replication)

- `Dockerfile` - `eclipse-temurin:8-jdk-jammy` + Xvfb + openbox; compiles `src/` with
  `-source/-target 1.7`, packs `build/lwAnn.jar`, keeps `bin/lwAnn.jar`, compiles the harness.
- `docker/run_demo.sh` (default CMD) - starts Xvfb + openbox, generates 5 synthetic jpg scenes,
  runs the harness twice (annotate, then restart + reload) and prints `[demo] RESULT: PASS|FAIL`.
  Env: `LWANN_JAR` (jar under test), `LWANN_WM=none` (no window manager), `OUT_DIR`, `DATA_DIR`.
- `docker/harness/lwAnn/LwAnnDemo.java` - java.awt.Robot driver living in package `lwAnn`: real
  clicks/typing/drags/keys on the unmodified app; reads the model (reflection for the private
  inner classes) to check each step; saves screenshots to `/out`.

```
docker build --progress=plain -t osrr/jayyoung__lwann:demo .
docker run --rm --cpus=3 --user $(id -u):$(id -g) -v $PWD/out:/out osrr/jayyoung__lwann:demo
docker run --rm --cpus=3 --user $(id -u):$(id -g) -e LWANN_JAR=/opt/lwAnn/bin/lwAnn.jar -v $PWD/out:/out osrr/jayyoung__lwann:demo
```

Known upstream issues seen by the harness: `setJMenuBar()` is called after `setVisible(true)`
without revalidation, so the menu bar is sometimes 0x0 (race; the harness then calls `validate()`
and reports `UPSTREAM-BUG`); without a window manager keyboard shortcuts do not reach the frame;
`ctrl+y` redo does not restore a stroke; `File.listFiles()` order (unsorted) defines scene numbers.
