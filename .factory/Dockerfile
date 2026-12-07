FROM software-factory-job:latest
USER root
# off-checks-inspire-tn is a Java check plug-in: the factory builds and tests with JDK 21 (minimum version). CI also tests on 25.
RUN apt-get update && apt-get install -y --no-install-recommends openjdk-21-jdk-headless && rm -rf /var/lib/apt/lists/*
USER pwuser
