# GraphHopper 11.1 for the VM: foot routing for walks (ADR-0012), car routing for the simulator.
# The OSM extract is mounted at /data/raw/bengaluru.osm.pbf (routing/README.md says how to make
# it); the graph is built there on first start (a few minutes) and kept in /data/graphs.
FROM eclipse-temurin:25-jre
ARG GH_VERSION=11.1
# The SHA-256 of the jar our experiments used (data/raw/graphhopper-web-11.1.jar, from the
# GitHub release): the build fails if the download differs.
ARG GH_SHA256=8462f758d9ea49edaded557cec5c687a0a24f004ec371cd4daaeb0534824ea33
WORKDIR /gh
ADD https://github.com/graphhopper/graphhopper/releases/download/${GH_VERSION}/graphhopper-web-${GH_VERSION}.jar graphhopper.jar
RUN echo "$GH_SHA256  graphhopper.jar" | sha256sum -c -
COPY routing/graphhopper.yml config.yml
# Only the routing port listens beyond the container; the admin port stays on localhost.
RUN sed -i 's|data/raw/|/data/raw/|; s|data/graphs/|/data/graphs/|; 0,/bind_host: localhost/s//bind_host: 0.0.0.0/' config.yml \
    && useradd --system --uid 10002 graphhopper && mkdir -p /data/graphs && chown graphhopper /data/graphs
USER graphhopper
EXPOSE 8989
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
ENTRYPOINT ["java", "-jar", "graphhopper.jar", "server", "config.yml"]
