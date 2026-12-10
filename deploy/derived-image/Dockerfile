# syntax=docker/dockerfile:1
# Derived OFE image with this plug-in (PROJ-9): the released OFF Engine image plus the plug-in JAR in
# its plug-in directory and the pinned artifacts (schema bundle, codelist snapshots, example profile)
# in its artifact directory. Nothing else changes: same users, same entry point, `ofe serve` by
# default and `ofe runner` from the same image (deploy/compose.e2e.yml).
#
# The tag is the OFE version of pom.xml (off-engine.version); a test checks that both agree.
#
# Build from the repository root after ./mvnw package:
#   docker build -f deploy/derived-image/Dockerfile \
#     --build-arg PLUGIN_JAR=target/off-checks-inspire-tn-<version>.jar -t off-checks-inspire-tn-ofe .
# With a released plug-in, point PLUGIN_JAR at the downloaded JAR (inside the build context).
FROM ghcr.io/open-fitness-framework/off-engine:0.3.0

# The plug-in JAR to install, relative to the build context.
ARG PLUGIN_JAR

# Owned by root, so the OFE's users (ofe 10001, ofe-runner 10002) can read but not change the plug-in
# or the artifacts they trust. No --chmod: BuildKit applies it to the directories COPY creates as
# well, and a plug-in directory without the execute bit looks empty to the OFE.
COPY --chown=root:root ${PLUGIN_JAR} /opt/ofe/plugins/off-checks-inspire-tn.jar
COPY --chown=root:root artifacts/ /opt/ofe/artifacts/

# The base image sets no plug-in or artifact directory; these two settings name the ones above.
ENV OFE_PLUGIN_DIR=/opt/ofe/plugins \
    OFE_ARTIFACT_DIRS=/opt/ofe/artifacts
