# The measuring image of the PROJ-10 performance run, built by scripts/performance from
# target/performance/image (never by hand). It holds only a JRE, the packaged plug-in JAR, the
# engine harness (test classes and their test-scope libraries) and the vendored artifacts;
# nothing is downloaded while measuring.
#
# The base image and the JVM options are those of the OFE's own image (off-engine's Dockerfile),
# so the run measures what an OFE container does: -XX:MaxRAMPercentage=75 gives a 1.5 GiB heap
# in the 2 GiB container, and a JVM out-of-memory ends the process as it would in the OFE.
FROM eclipse-temurin:21-jre-noble@sha256:db4cf61361c5cea7f09b6bbfecfc909f5be488e00f8fb03a17c4426df1e05a25

COPY . /opt/performance/
WORKDIR /opt/performance

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "-cp", "/opt/performance/test-classes:/opt/performance/lib/*", "org.openfitnessframework.off.checks.inspire.tn.performance.PerformanceMain"]
