# Ahem

Ahem is a self-hosted social publishing service for your own accounts. One core, four front doors: a REST API, an MCP server, a web UI and a CLI. It targets Quarkus 4 and Java 25, and is built to run as a GraalVM (Mandrel) native executable in a small container on `linux/arm64` (a home lab Orange Pi 5 with 8 GB of RAM is the reference) and `linux/amd64`.

## Modules

| Module | What it is |
| --- | --- |
| `ahem-api` | Request and response records shared by the server and the CLI. No Quarkus runtime dependency. |
| `ahem-kit` | Pure Java library for the content kit scanner. No Quarkus. |
| `ahem-server` | The Quarkus application: REST, scheduler, MCP, web UI and network adapters. |
| `ahem-cli` | A Quarkus command-mode application. |

## Requirements

- JDK 25 (Temurin recommended)
- Nothing else: the Maven wrapper (`./mvnw`) downloads Maven

## Build and test

```shell
./mvnw -B verify
```

Locally the build rewrites sources into the project format (`formatter-maven-plugin` and `impsort-maven-plugin`, the same setup Quarkus core uses). When the `CI` environment variable is set, as on GitHub Actions, the same plugins fail the build if a source is not formatted.

## Run the server

```shell
./mvnw quarkus:dev -pl ahem-server -am
```

The `-am` flag builds `ahem-api` from the reactor, so nothing needs to be installed first. Then:

```shell
curl http://localhost:8080/api/v1/info
curl http://localhost:8080/q/health
```

## Run the CLI

```shell
./mvnw package -pl ahem-cli -am
java -jar ahem-cli/target/quarkus-app/quarkus-run.jar
```

It prints the version and exits with code 0.

## Contributing

Read [AGENTS.md](AGENTS.md) first: it holds the workflow, architecture, native image and testing rules for humans and coding agents alike.

## Licence

Ahem is licensed under the GNU Affero General Public License v3.0. See [LICENSE](LICENSE).
