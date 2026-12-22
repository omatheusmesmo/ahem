/*
 * Readiness probe of the container HEALTHCHECK. The image has no shell and no curl, so this program
 * asks for /q/health/ready and exits with 0 on a 200 answer. ahem-server and ahem-mcp keep identical
 * copies of it and choose the defaults at compile time: HOST_ENV, PORT_ENV and DEFAULT_PORT.
 *
 *   healthcheck                  one probe
 *   healthcheck --print          one probe, writing the response body to standard output
 *   healthcheck --wait SECONDS   probes every 10 ms until ready, then writes
 *                                "<microseconds since the epoch> <attempts>" (scripts/footprint.sh)
 */
#define _DEFAULT_SOURCE

#include <netdb.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <time.h>
#include <unistd.h>

static const char REQUEST[] = "GET /q/health/ready HTTP/1.0\r\nHost: localhost\r\n\r\n";

static const char *setting(const char *name, const char *fallback)
{
    const char *value = getenv(name);
    return value != NULL && value[0] != '\0' ? value : fallback;
}

static int open_connection(const char *host, const char *port)
{
    struct addrinfo hints = { .ai_family = AF_UNSPEC, .ai_socktype = SOCK_STREAM };
    struct addrinfo *addresses = NULL;
    if (getaddrinfo(host, port, &hints, &addresses) != 0) {
        return -1;
    }
    const struct timeval timeout = { .tv_sec = 2 };
    int connected = -1;
    for (const struct addrinfo *address = addresses; address != NULL && connected < 0; address = address->ai_next) {
        int candidate = socket(address->ai_family, address->ai_socktype, address->ai_protocol);
        if (candidate < 0) {
            continue;
        }
        if (setsockopt(candidate, SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof timeout) == 0
                && setsockopt(candidate, SOL_SOCKET, SO_SNDTIMEO, &timeout, sizeof timeout) == 0
                && connect(candidate, address->ai_addr, address->ai_addrlen) == 0) {
            connected = candidate;
        } else {
            close(candidate);
        }
    }
    freeaddrinfo(addresses);
    return connected;
}

static void copy_body(FILE *response)
{
    char line[1024];
    while (fgets(line, sizeof line, response) != NULL && strcmp(line, "\r\n") != 0) {
    }
    size_t length;
    while ((length = fread(line, 1, sizeof line, response)) > 0) {
        fwrite(line, 1, length, stdout);
    }
    putchar('\n');
}

static int probe(const char *host, const char *port, int print_body, int quiet)
{
    int connection = open_connection(host, port);
    if (connection < 0) {
        if (!quiet) {
            fprintf(stderr, "healthcheck: cannot connect to %s:%s\n", host, port);
        }
        return 1;
    }
    FILE *response = NULL;
    if (send(connection, REQUEST, sizeof REQUEST - 1, MSG_NOSIGNAL) == (ssize_t) (sizeof REQUEST - 1)) {
        response = fdopen(connection, "r");
    }
    if (response == NULL) {
        close(connection);
        if (!quiet) {
            fprintf(stderr, "healthcheck: cannot send the request to %s:%s\n", host, port);
        }
        return 1;
    }
    char line[256];
    char status[4] = "";
    int ready = fgets(line, sizeof line, response) != NULL
            && sscanf(line, "%*s %3s", status) == 1
            && strcmp(status, "200") == 0;
    if (!ready && !quiet) {
        fprintf(stderr, "healthcheck: readiness at %s:%s answered '%s' instead of 200\n", host, port,
                status[0] != '\0' ? status : "no status");
    }
    if (ready && print_body) {
        copy_body(response);
    }
    fclose(response);
    return ready ? 0 : 1;
}

static int wait_until_ready(const char *host, const char *port, long seconds)
{
    const struct timespec pause = { .tv_nsec = 10L * 1000 * 1000 };
    const time_t deadline = time(NULL) + seconds;
    long attempts = 0;
    while (time(NULL) <= deadline) {
        attempts++;
        if (probe(host, port, 0, 1) == 0) {
            struct timeval now;
            gettimeofday(&now, NULL);
            printf("%lld %ld\n", (long long) now.tv_sec * 1000000 + now.tv_usec, attempts);
            return 0;
        }
        nanosleep(&pause, NULL);
    }
    fprintf(stderr, "healthcheck: %s:%s was not ready after %ld seconds\n", host, port, seconds);
    return 1;
}

int main(int argc, char **argv)
{
    const char *host = setting(HOST_ENV, "127.0.0.1");
    const char *port = setting(PORT_ENV, DEFAULT_PORT);
    if (argc == 1) {
        return probe(host, port, 0, 0);
    }
    if (argc == 2 && strcmp(argv[1], "--print") == 0) {
        return probe(host, port, 1, 0);
    }
    if (argc == 3 && strcmp(argv[1], "--wait") == 0) {
        return wait_until_ready(host, port, strtol(argv[2], NULL, 10));
    }
    fprintf(stderr, "usage: healthcheck [--print | --wait SECONDS]\n");
    return 2;
}
