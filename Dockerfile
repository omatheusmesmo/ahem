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
COPY --chown=1001:1001 ahem-server ahem-server
COPY --chown=1001:1001 ahem-cli ahem-cli
RUN --mount=type=cache,target=/home/quarkus/.m2,uid=1001,gid=1001 \
    ./mvnw -B -ntp package -Dnative -DskipTests -pl ahem-server -am \
    -Dquarkus.native.container-build=false

FROM quay.io/quarkus/ubi10-quarkus-micro-image:2.0
WORKDIR /work/
RUN chown 1001 /work \
    && chmod "g+rwX" /work \
    && chown 1001:root /work \
    && mkdir /data \
    && chown 1001:root /data \
    && chmod "g+rwX" /data
COPY --from=build --chown=1001:root --chmod=0755 /project/ahem-server/target/*-runner /work/application
COPY --chown=1001:root --chmod=0755 ahem-server/src/main/docker/healthcheck.sh /work/healthcheck.sh

EXPOSE 8080
VOLUME /data
USER 1001

HEALTHCHECK --interval=30s --timeout=3s --start-period=10s --start-interval=1s --retries=3 CMD ["/work/healthcheck.sh"]

ENTRYPOINT ["./application", "-Dquarkus.http.host=0.0.0.0"]
CMD ["-Xmx256m"]
