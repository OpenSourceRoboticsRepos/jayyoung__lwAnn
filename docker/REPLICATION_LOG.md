---
venue: ICRA
year: 2017
repo: jayyoung__lwAnn
url: https://github.com/jayyoung/lwAnn
commit: 54ea170
paper: Semantic web-mining and deep vision for lifelong object discovery
languages: Java
ros: none
upstream_docker: none
replication_files: CLAUDE.md, Dockerfile, docker/run_demo.sh, docker/harness/lwAnn/LwAnnDemo.java
base_image: eclipse-temurin:8-jdk-jammy
gpu_required: "no"
data: synthetic (5 generated 640x480 jpg scenes)
demo: "Xvfb+openbox, java.awt.Robot drives the unmodified Swing GUI: load dir, add/delete labels, draw, erase, undo, h/j/k keys, navigate scenes, restart and check lwann_data.dat persistence"
run_command: docker build --progress=plain -t osrr/jayyoung__lwann:demo . && docker run --rm --cpus=3 --user $(id -u):$(id -g) -v $PWD/out:/out osrr/jayyoung__lwann:demo
result: partial
result_detail: "annotation tool works as documented: 31/31 GUI checks + 14/14 after restart (labels, strokes, masks identical) for source-built and prebuilt jar; menu bar sometimes 0x0 (upstream race); paper's web-mining/deep-vision results not in repo"
fixes: no build system, compiled with javac -source 1.7 + jar; openbox WM needed under Xvfb (menu layout, keyboard focus); harness calls validate() when the menu bar is not laid out (upstream race)
image_size: 535 MB
build_minutes: 1
work_minutes: 30
date: "2026-12-08"
---

## Summary

lwAnn is a small Java Swing tool for painting per-pixel labels on jpg images. It is the code
released with the ICRA 2017 paper "Semantic web-mining and deep vision for lifelong object
discovery", but it only supports the paper: it is an annotation tool. The paper's web-mining and
deep-vision pipeline is not in the repository, so **none of the paper's quantitative results can
be checked with this code**. The claim that can be checked is that the tool works as its README
documents it.

I built the tool from source in Docker (plain `javac`, because there is no build system) and also
tested the prebuilt `bin/lwAnn.jar`. A java.awt.Robot harness drives the unmodified GUI under
Xvfb with a window manager (openbox), on 5 synthetic jpg scenes:
- It loads the directory and adds labels.
- It paints with the left button and erases with the right button.
- It tests `ctrl+z`, `h`, `j` and `k`, moves between scenes and deletes a label.
- It closes the window, restarts the program in a new JVM and reloads the directory.

All 31 checks in the annotate phase and all 14 checks after the restart passed, for both jars. After
the restart, every label, stroke count, brush-point count and mask pixel count was identical. One
upstream bug got in the way: the menu bar is sometimes not laid out (0x0), so the File menu
cannot be reached (a race, seen in 3 of 8 launches). The harness works around it and reports it.

I rate the result **partial**: the tool works as documented (with that workaround), but the
repository cannot reproduce anything from the paper itself.

## Repository

- 5 Java files (~900 lines) in `src/lwAnn/`, Eclipse project files (`.classpath`: JavaSE-1.7),
  and a prebuilt `bin/lwAnn.jar` (Java 7 class files, `Main-Class: lwAnn.Main`, 2016-08-27).
- The README is a quickstart with keyboard shortcuts. It is partly duplicated: two versions of the
  text are pasted one after the other, and they disagree (brush size from a "drop-down menu" or
  `k` vs a slider). It lists no Java version or build instructions.
- Last commit 2016-08-27 (`54ea170 stuff`). No license file.
- Persistence: each action writes `<image dir>/lwann_data.dat` (Java serialization; label canvases
  embedded as PNG). It also dumps `<uuid>_<label>_.png` masks for each non-empty label. **Data is
  per directory**: the intended layout is one image per scene folder.

## Steps

1. Read the sources. There is no build system. `Main` creates a `DrawingBoard` JFrame. The File menu
   uses a `JFileChooser` (directories only) for Load Directory. Labels are added through a
   `JOptionPane` input dialog. The UI classes `LabelTools` and `PaintSurface` are private inner
   classes.
2. Wrote the `Dockerfile` (`eclipse-temurin:8-jdk-jammy` + Xvfb + fonts). It compiles `src/` with
   `javac -source 1.7 -target 1.7` (as in the Eclipse `.classpath`) and builds `build/lwAnn.jar`
   with `Main-Class: lwAnn.Main`. Only unchecked-operation warnings. The build took 32 s (load
   ~1.2).
3. Wrote `docker/harness/lwAnn/LwAnnDemo.java`, which runs `lwAnn.Main` in the same JVM.
   - It uses real Robot clicks (File menu, Add/Delete Label buttons, list cells), typing (label
     names, Enter), drags (draw/erase) and keys (ctrl+z, ctrl+y, h, j, k, arrows).
   - The only programmatic UI step is choosing the folder in the JFileChooser
     (`setSelectedFile` + `approveSelection`).
   - It reads the model to check each step. Reflection is needed because the inner classes are
     private, and javac first refused direct access ("has private access").
   - `run_demo.sh` runs the phases `mkdata`, `annotate` and `reload`, the last one in a new JVM.
4. First run, Xvfb without a window manager: the harness failed at once. The File menu could not be
   clicked:
   `[info] menu bar showing=true size=java.awt.Dimension[width=0,height=0]` and
   `IllegalComponentStateException: component must be showing on the screen`.
   A screenshot (`00_startup.png`) shows the window with no menu bar.
   - Cause (upstream): `DrawingBoard` calls `setJMenuBar()` after `setVisible(true)` and never
     revalidates.
   - The frame is `setResizable(false)`, so a user cannot resize the window to force a layout.
5. Added openbox as a window manager (the normal desktop case). The menu bar then usually appeared
   and the whole run passed. A later run with the prebuilt jar showed the 0x0 menu bar again
   (reload phase), so it is a timing race. In total the menu bar was 0x0 in 3 of 8 launches
   with openbox.
   - The harness now waits 3 s and, if the bar is still 0x0, prints
     `[info] UPSTREAM-BUG menu bar not laid out (0x0) -> harness calls validate() on the frame`
     and calls `validate()`. This is what a window-manager configure event would do.
   - With `LWANN_WM=none`, the menu bar is fixed this way, but keyboard focus never reaches the frame.
     Arrows, h/j/k and ctrl+z have no effect: 16/25 checks, then FAIL. A window manager is
     therefore required.
6. The final runs of the source-built jar and the prebuilt `bin/lwAnn.jar` both PASS.
   - Run time: ~60-67 s per demo (load average 1.2-1.4).
   - Image size: 535 MB.
7. Extra compile checks:
   - `openjdk:7`, the base image used in 2018, no longer exists on Docker Hub
     (`manifest for openjdk:7 not found`).
   - The source still compiles unchanged with JDK 21 (`eclipse-temurin:21-jdk`, 16 classes).

## Result

Source-built jar (`docker run ... osrr/jayyoung__lwann:demo`), excerpt:

```
[check] PASS directory scan found all 5 jpg files recursively (found 5)
[check] PASS lwann_data.dat created next to the image on first visit
[check] PASS label 'mug' added to the scene model [mug]
[check] PASS clicking the list entry selects 'mug' for drawing
[check] PASS left-drag drew one stroke for 'mug' (points=91, pixels=6816)
[check] PASS lwann_data.dat rewritten on mouse release (auto-save)
[check] PASS extra 'keyboard' stroke added (pixels=22604)
[check] PASS ctrl+z removed the last stroke (strokes=1, pixels=15116)
[info] after ctrl+y the label has 1 stroke(s) (redo only pushes onto the UI stack, it does not restore the drawing)
[check] PASS right-drag eraser removed brush points from 'mug' (91 -> 58)
[check] PASS 'j' renders labels at 50% opacity
[check] PASS 'h' hides all labels
[check] PASS 'k' cycles the brush size (24.0 -> 48.0)
[check] PASS label palette does not carry over to a new scene (as documented)
[check] PASS 'book' drawn on scene_001 with brush size 48.0
[check] PASS 'Delete Label' removed 'tmp' [chair]
[check] PASS scene_000 labels restored when navigating back [mug, keyboard]
[phase] annotate PASS (31/31 checks passed)
[demo] files written by lwAnn:
  flat/908ce5d3-..._chair_.png  3283 bytes
  flat/lwann_data.dat  5527 bytes
  scene_000/1539c8c4-..._mug_.png  3406 bytes
  scene_000/f6d5711a-..._keyboard_.png  3367 bytes
  scene_000/lwann_data.dat  15899 bytes
  scene_001/8d0c8361-..._book_.png  3773 bytes
  scene_001/lwann_data.dat  6068 bytes
  scene_002/lwann_data.dat  204 bytes
[demo] === phase 2: restart and reload ===
[info] UPSTREAM-BUG menu bar not laid out (0x0) -> harness calls validate() on the frame
[state] scene_000 now   = mug:strokes=1,points=58,pixels=4556;keyboard:strokes=1,points=211,pixels=15110
[check] PASS scene_000 labels, strokes and label masks identical after restart
[state] scene_001 now   = book:strokes=1,points=69,pixels=11840
[check] PASS scene_001 labels, strokes and label masks identical after restart
[check] PASS untouched scene_002 has no labels
[check] PASS flat/view_a labels persisted [chair]
[info] flat/view_b.jpg (never annotated) shows: [chair]  <- same data as view_a: one lwann_data.dat per directory
[check] PASS per-label mask PNGs dumped in scene_000: [..._mug_.png, ..._keyboard_.png]
[phase] reload PASS (14/14 checks passed)
[demo] RESULT: PASS (annotate rc=0, reload rc=0; screenshots in /out)
```

Prebuilt `bin/lwAnn.jar` (`-e LWANN_JAR=/opt/lwAnn/bin/lwAnn.jar`): `annotate PASS (31/31)`,
`reload PASS (14/14)`, `RESULT: PASS`.

Screenshots (`/out/*.png`, kept in the scratch dir):
- The two labels are drawn over the scene.
- After undo and erase, the mug outline has a gap.
- `j` shows the labels at half opacity, and `h` hides them.
- After the restart, the scene looks the same as before closing.
- `flat/view_b.jpg` shows the `chair` stroke drawn on `view_a`.

## How to reproduce

```
git clone -b osrr-replication https://github.com/OpenSourceRoboticsRepos/jayyoung__lwAnn.git
cd jayyoung__lwAnn
docker build --progress=plain -t osrr/jayyoung__lwann:demo .
mkdir -p out
docker run --rm --cpus=3 --user $(id -u):$(id -g) -v $PWD/out:/out osrr/jayyoung__lwann:demo
# prebuilt upstream jar instead of the source build:
docker run --rm --cpus=3 --user $(id -u):$(id -g) -e LWANN_JAR=/opt/lwAnn/bin/lwAnn.jar -v $PWD/out:/out osrr/jayyoung__lwann:demo
# interactive use on your own images (one image per scene folder):
xhost +local: && docker run --rm -it -e DISPLAY=$DISPLAY -v /tmp/.X11-unix:/tmp/.X11-unix \
  -v <images>:/data osrr/jayyoung__lwann:demo java -jar /opt/lwAnn/build/lwAnn.jar
```

## Limitations / notes

- **The paper's results cannot be checked.** The web-mining, the deep-vision models and the
  object-discovery evaluation are not in this repository. The data used in the paper is not
  available here either. Only the annotation tool is.
- The test images are synthetic (coloured shapes on a "table"). The tool does not depend on image
  content: images are resized to 1024x768.
- The JFileChooser folder selection is done programmatically. Everything else goes through real
  mouse and keyboard events.
- Upstream issues found:
  1. The menu bar race described in Steps 4-5. This makes the program unusable when it happens,
     because Load Directory is unreachable and the window cannot be resized; a restart helps.
  2. `ctrl+y` redo does not restore the undone stroke.
  3. The README describes two brush-size controls (a slider and `k`). The code has both, but the
     README text is duplicated and partly stale.
  4. Data is stored per directory, so images in the same folder share labels. The README says data
     is stored "in the same directories as the image files" but does not warn about this.
  5. Scene numbers follow `File.listFiles()` order, which is unsorted and depends on the
     filesystem.
  6. "Goto Scene" with an empty or non-numeric answer throws a `NumberFormatException` (from the
     code, not exercised).
  7. `printf` without a newline mixes the "Serialized data is saved" message into the following
     output.
- A window manager is required. Under bare Xvfb the keyboard shortcuts never reach the frame.
- The CPU path only; no GPU is involved.

## Comparison with Try to Start It! (2018)

The RA-L 2019 study "Try to Start It! The Challenge of Reusing Code in Robotics Research" reviewed
this repository as ref. [6], under the name "lwAnn".
- **Table I:** only "Java" was listed. No OS, middleware or dependencies were documented.
- **Fig. 5:** the repository was in the "Partial documentation" group, at the prerequisites stage.
- **Table IV:** a working Docker image was made, with base image `openjdk:7`.

What still occurs:
- The documentation is unchanged. There is no commit since 2016-08-27, so the README still gives
  no Java version, build command or run command, and the duplicated text is still there. The
  repository is still "partially documented".
- There is still no build system and no Dockerfile. The user must know to run `javac`/`java -jar`.

What is fixed or still works:
- The code still builds and runs. It compiles unchanged on JDK 8 (with `-source 1.7`) and on
  JDK 21.
- The prebuilt `bin/lwAnn.jar` still runs on Java 8.
- All documented features work, including persistence across restarts.

What is new since 2018:
- The `openjdk:7` base image used in Table IV is gone from Docker Hub
  (`manifest for openjdk:7 not found`). The deprecated `openjdk` images are no longer a usable
  base; this replication uses `eclipse-temurin:8-jdk-jammy`.
- Automated headless testing found the menu-bar layout race and the need for a window manager.
  The 2018 study ran the GUI interactively and reported neither.
