<h1>
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/public/images/ahem-logo-dark.svg">
    <img src="docs/public/images/ahem-logo.svg" alt="Ahem" height="56">
  </picture>
</h1>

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

## Native executable and container image

Ahem ships as a native executable. No local GraalVM is needed: the build runs inside the Mandrel builder image for JDK 25, so only Docker (or Podman) is required.

```shell
./mvnw verify -Dnative
```

That builds the native server and the native CLI and runs every integration test against them. To build the server image from source in one step:

```shell
docker build -t ahem:dev .
```

The server needs a PostgreSQL database, so the image is run with Docker Compose (next section) or with the `QUARKUS_DATASOURCE_JDBC_URL`, `QUARKUS_DATASOURCE_USERNAME` and `QUARKUS_DATASOURCE_PASSWORD` environment variables pointing at one. The schema is created and migrated at startup.

For an arm64 host such as the Orange Pi 5, build the image on a larger machine, never on the board (a native build needs several GB of memory):

```shell
docker buildx build --platform linux/arm64 -t ahem:dev-arm64 --load .
```

## Run with Docker Compose

`deploy/compose.yaml` runs the native image and PostgreSQL 18, each limited to 512 MB.

```shell
cp deploy/.env.example deploy/.env
# edit deploy/.env and set POSTGRES_PASSWORD
docker compose -f deploy/compose.yaml up -d
curl http://localhost:8080/api/v1/info
```

Every variable is described in [`deploy/.env.example`](deploy/.env.example).

## Documentation

The documentation is a [Roq](https://iamroq.dev/) static site in [`docs/`](docs/). Its sections:

- [Getting started](docs/content/docs/getting-started/index.md)
- [Self-hosting](docs/content/docs/self-hosting/index.md)
- [Networks](docs/content/docs/networks/index.md)
- [Kit format](docs/content/docs/kit-format/index.md)
- [CLI](docs/content/docs/cli/index.md)
- [MCP](docs/content/docs/mcp/index.md)
- [Architecture](docs/content/docs/architecture/index.md)

Preview it locally with `./mvnw quarkus:dev` inside `docs/`, then open http://localhost:8080.

## Contributing

Read [AGENTS.md](AGENTS.md) first: it holds the workflow, architecture, native image and testing rules for humans and coding agents alike.

## Licence

Ahem is licensed under the GNU Affero General Public License v3.0. See [LICENSE](LICENSE).
