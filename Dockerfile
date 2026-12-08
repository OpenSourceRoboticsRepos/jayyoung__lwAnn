# lwAnn (lightweight image annotation tool, jayyoung/lwAnn) -- OSRR replication image.
#
# Supporting tool of: J. Young et al., "Semantic web-mining and deep vision for lifelong object
# discovery", ICRA 2017. Only the Java Swing annotation GUI is in this repository; the paper's
# web-mining / deep-vision pipeline is not.
#
# The image compiles src/ with javac (-source/-target 1.7, as in the Eclipse .classpath), packs
# build/lwAnn.jar, and also keeps the prebuilt upstream bin/lwAnn.jar. The default command runs a
# headless GUI test under Xvfb (docker/run_demo.sh): a java.awt.Robot harness clicks, types and
# draws in the real application on synthetic jpg scenes, restarts it, and checks that the
# annotations persist in lwann_data.dat. Screenshots go to /out.
#
# Build:   docker build --progress=plain -t osrr/jayyoung__lwann:demo .
# Demo:    docker run --rm --cpus=3 --name osrr_lwann -v $PWD/out:/out osrr/jayyoung__lwann:demo
#          (LWANN_JAR=/opt/lwAnn/bin/lwAnn.jar tests the prebuilt upstream jar instead)
# GUI:     xhost +local: && docker run --rm -it --cpus=3 -e DISPLAY=$DISPLAY \
#            -v /tmp/.X11-unix:/tmp/.X11-unix -v <images>:/data osrr/jayyoung__lwann:demo \
#            java -jar /opt/lwAnn/build/lwAnn.jar        (then File > Load Directory > /data)
FROM eclipse-temurin:8-jdk-jammy

RUN apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
        xvfb xauth openbox libxtst6 libxrender1 libxi6 fontconfig fonts-dejavu-core \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /opt/lwAnn
COPY src/ src/
COPY bin/ bin/
COPY README.md ./
COPY docker/ docker/

# Build lwAnn from source (no build system upstream: plain javac + jar, Main-Class lwAnn.Main)
RUN mkdir -p build/classes \
    && javac -source 1.7 -target 1.7 -nowarn -d build/classes src/lwAnn/*.java \
    && printf 'Main-Class: lwAnn.Main\n' > build/manifest.txt \
    && jar cfm build/lwAnn.jar build/manifest.txt -C build/classes . \
    && mkdir -p build/harness \
    && javac -nowarn -cp build/classes -d build/harness docker/harness/lwAnn/LwAnnDemo.java \
    && chmod +x docker/run_demo.sh

ENV LWANN_JAR=/opt/lwAnn/build/lwAnn.jar
CMD ["/opt/lwAnn/docker/run_demo.sh"]
