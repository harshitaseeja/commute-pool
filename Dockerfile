# The API as a container image (framing §11: the same image on the laptop, the VM and Render).
# Multi-stage: build with the JDK and Maven wrapper, run on a JRE only. Native on arm64 (Oracle's
# free VM) and amd64.
#   docker build -t commute-pool-api .
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
# Dependencies first, so a code change doesn't download them again.
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY domain/pom.xml domain/
COPY application/pom.xml application/
COPY app/pom.xml app/
COPY simulator/pom.xml simulator/
RUN ./mvnw -q -pl app -am dependency:go-offline -DexcludeReactor=true
COPY domain domain
COPY application application
COPY app app
RUN ./mvnw -q -pl app -am package -DskipTests

FROM eclipse-temurin:25-jre
RUN useradd --system --uid 10001 commutepool
WORKDIR /app
COPY --from=build /src/app/target/app-*.jar app.jar
USER commutepool
EXPOSE 8081
# Heap as a share of the container's memory: 75% leaves room for threads, metaspace and buffers.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "app.jar"]
