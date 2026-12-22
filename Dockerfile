# syntax=docker/dockerfile:1
####
# Builds the native Ahem server image from source in one step:
#
#   docker build -t ahem:dev .
#
# For the Orange Pi 5 and other arm64 hosts, build on a larger machine, never on the board itself
# (a native build needs several GB of memory):
#
#   docker buildx build --platform linux/arm64 -t ahem:dev-arm64 --load .
#
# The Maven repository is kept in a BuildKit cache mount between builds.
###
FROM quay.io/quarkus/ubi10-quarkus-mandrel-builder-image:jdk-25 AS awt-runtime-libs
# This stage only supplies libraries to copy. The image that ships ends with USER 1001.
# hadolint ignore=DL3002
USER root
RUN microdnf install -y freetype fontconfig \
    && microdnf clean all

FROM quay.io/quarkus/ubi10-quarkus-mandrel-builder-image:jdk-25 AS build
ENV CI=true
WORKDIR /project
COPY --chown=1001:1001 mvnw pom.xml ./
COPY --chown=1001:1001 .mvn .mvn
COPY --chown=1001:1001 ahem-api ahem-api
COPY --chown=1001:1001 ahem-kit ahem-kit
COPY --chown=1001:1001 ahem-password ahem-password
COPY --chown=1001:1001 ahem-client ahem-client
COPY --chown=1001:1001 ahem-vault-spi ahem-vault-spi
COPY --chown=1001:1001 ahem-server ahem-server
COPY --chown=1001:1001 ahem-cli ahem-cli
COPY --chown=1001:1001 ahem-mcp ahem-mcp
COPY --chown=1001:1001 ahem-vault-transit ahem-vault-transit
RUN --mount=type=cache,target=/home/quarkus/.m2,uid=1001,gid=1001 \
    ./mvnw -B -ntp package -Dnative -DskipTests -pl ahem-server -am \
    -Dquarkus.native.container-build=false

FROM quay.io/quarkus/ubi10-quarkus-micro-image:2.0
WORKDIR /work/
COPY --from=awt-runtime-libs \
    /lib64/libz.so.1 \
    /lib64/libstdc++.so.6 \
    /lib64/libfreetype.so.6 \
    /lib64/libgcc_s.so.1 \
    /lib64/libbz2.so.1 \
    /lib64/libpng16.so.16 \
    /lib64/libm.so.6 \
    /lib64/libexpat.so.1 \
    /lib64/libuuid.so.1 \
    /lib64/libxml2.so.2 \
    /lib64/libharfbuzz.so.0 \
    /lib64/libbrotlidec.so.1 \
    /lib64/libbrotlicommon.so.1 \
    /lib64/liblzma.so.5 \
    /lib64/libglib-2.0.so.0 \
    /lib64/libgraphite2.so.3 \
    /lib64/
COPY --from=awt-runtime-libs /usr/lib64/libfontconfig.so.1 /usr/lib64/
COPY --from=awt-runtime-libs /usr/share/fonts /usr/share/fonts
COPY --from=awt-runtime-libs /usr/share/fontconfig /usr/share/fontconfig
COPY --from=awt-runtime-libs /usr/lib/fontconfig /usr/lib/fontconfig
COPY --from=awt-runtime-libs /etc/fonts /etc/fonts
RUN chown 1001 /work \
    && chmod "g+rwX" /work \
    && chown 1001:root /work \
    && mkdir /data \
    && chown 1001:root /data \
    && chmod "g+rwX" /data
# Program files belong to root and are read-only: the process, which runs as 1001, cannot rewrite what it executes.
COPY --from=build --chown=root:root --chmod=0555 /project/ahem-server/target/*-runner /work/application
COPY --from=build --chown=root:root --chmod=0444 /project/ahem-server/target/*.so /work/
COPY --from=build --chown=root:root --chmod=0444 /project/ahem-server/target/THIRD-PARTY.txt /work/THIRD-PARTY.txt
COPY --chown=root:root --chmod=0444 LICENSE /work/LICENSE
COPY --chown=root:root --chmod=0555 ahem-server/src/main/docker/healthcheck.sh /work/healthcheck.sh

EXPOSE 8080
VOLUME /data
USER 1001

HEALTHCHECK --interval=30s --timeout=3s --start-period=10s --start-interval=1s --retries=3 CMD ["/work/healthcheck.sh"]

ENTRYPOINT ["./application", "-Dquarkus.http.host=0.0.0.0"]
CMD ["-Xmx256m"]
