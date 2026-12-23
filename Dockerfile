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
FROM quay.io/quarkus/ubi10-quarkus-mandrel-builder-image:jdk-25 AS build
ENV CI=true
WORKDIR /project
COPY --chown=1001:1001 mvnw pom.xml ./
COPY --chown=1001:1001 .mvn .mvn
COPY --chown=1001:1001 ahem-api ahem-api
COPY --chown=1001:1001 ahem-kit ahem-kit
COPY --chown=1001:1001 ahem-password ahem-password
COPY --chown=1001:1001 ahem-client ahem-client
COPY --chown=1001:1001 ahem-tracing ahem-tracing
COPY --chown=1001:1001 ahem-vault-spi ahem-vault-spi
COPY --chown=1001:1001 ahem-server ahem-server
COPY --chown=1001:1001 ahem-cli ahem-cli
COPY --chown=1001:1001 ahem-mcp ahem-mcp
COPY --chown=1001:1001 ahem-vault-transit ahem-vault-transit
RUN --mount=type=cache,target=/home/quarkus/.m2,uid=1001,gid=1001 \
    ./mvnw -B -ntp package -Dnative -DskipTests -pl ahem-server -am \
    -Dquarkus.native.container-build=false

FROM quay.io/quarkus/ubi10-quarkus-mandrel-builder-image:jdk-25 AS rootfs
# This stage only assembles files to copy. The image that ships ends with USER 1001.
# hadolint ignore=DL3002
USER root
RUN microdnf install -y freetype fontconfig \
    && microdnf clean all
COPY --from=build /project/ahem-server/target/*-runner /app/application
COPY --from=build /project/ahem-server/target/*.so /app/
COPY ahem-server/src/main/docker/healthcheck.c ahem-server/src/main/docker/assemble-rootfs.sh /src/
RUN gcc -O2 -s -Wall -Wextra -Werror -DHOST_ENV='"QUARKUS_MANAGEMENT_HOST"' \
        -DPORT_ENV='"QUARKUS_MANAGEMENT_PORT"' -DDEFAULT_PORT='"9000"' -o /app/healthcheck /src/healthcheck.c \
    && bash /src/assemble-rootfs.sh /rootfs /app --awt

FROM scratch
COPY --from=rootfs /rootfs/ /
COPY --from=rootfs --chown=1001:0 --chmod=0775 /rootfs/tmp /data
WORKDIR /work/
# Program files belong to root and are read-only: the process, which runs as 1001, cannot rewrite what it executes.
COPY --from=build --chown=root:root --chmod=0555 /project/ahem-server/target/*-runner /work/application
COPY --from=build --chown=root:root --chmod=0444 /project/ahem-server/target/*.so /work/
COPY --from=build --chown=root:root --chmod=0444 /project/ahem-server/target/THIRD-PARTY.txt /work/THIRD-PARTY.txt
COPY --chown=root:root --chmod=0444 LICENSE /work/LICENSE
COPY --from=rootfs --chown=root:root --chmod=0555 /app/healthcheck /work/healthcheck

EXPOSE 8080
VOLUME /data
USER 1001

HEALTHCHECK --interval=30s --timeout=3s --start-period=10s --start-interval=1s --retries=3 CMD ["/work/healthcheck"]

ENTRYPOINT ["./application", "-Dquarkus.http.host=0.0.0.0"]
CMD ["-Xmx256m"]
