---
title: Public access
description: Expose only the public media gateway and the OAuth callback.
---

Instagram downloads images and Reel videos from an https URL while Ahem is publishing. Those URLs are signed, last 15 minutes by default (`AHEM_PUBLIC_MEDIA_TTL`), and stop working when the publication leaves `PUBLISHING`. Reel video and optional cover links use a 25-hour lifetime so Meta can finish processing after Ahem submits the container. Responses send `Cache-Control: private, no-store` and `X-Robots-Tag: noindex`.

Prepare a JPEG from a PNG slide with the authenticated `POST /api/v1/media/{id}/variants/jpeg` endpoint. Ahem stores the result as a content-addressed variant and the signed `jpeg` link serves it without changing the original asset. Reel cover images are converted and cached automatically as a separate JPEG variant, preserving portrait covers such as 9:16. Set `AHEM_MEDIA_INSTAGRAM_JPEG_BACKGROUND` (default `#FFFFFF`) and `AHEM_MEDIA_INSTAGRAM_JPEG_QUALITY` (default `0.92`) to tune both conversions.

The server itself stays on loopback (`AHEM_HTTP_BIND=127.0.0.1`). A reverse proxy or an outbound tunnel publishes exactly two prefixes:

- `/public/media/` for the signed files
- `/oauth/callback/` for the OAuth redirect

`/api`, `/mcp` and `/ui` stay private. Do not put the whole origin on the internet.

`AHEM_PUBLIC_BASE_URL` is the https origin of that tunnel, with no trailing path unless Ahem is mounted there. Instagram is enabled with `AHEM_NETWORKS_INSTAGRAM_ENABLED=true`. If that flag is on and the base URL is not https, the process logs a warning and the readiness check `Public media gateway` repeats it. Readiness stays up so you can still sign in and fix the URL.

Generate the signing key once and keep it with the other secrets:

```shell
openssl rand -base64 32
```

Set it as `AHEM_PUBLIC_MEDIA_SIGNING_KEY`. Replacing the key drops every link that has not expired yet. It does not re-encrypt stored files.

## Cloudflare Tunnel

`cloudflared` has an arm64 build, which matches the Orange Pi. Run the connector on the same machine as Ahem and match paths in order. A trailing rule that returns 404 keeps every other path off the tunnel:

```yaml
ingress:
  - hostname: ahem.example.com
    path: ^/public/media/
    service: http://127.0.0.1:8080
  - hostname: ahem.example.com
    path: ^/oauth/callback/
    service: http://127.0.0.1:8080
  - service: http_status:404
```

Then set `AHEM_PUBLIC_BASE_URL=https://ahem.example.com`.

## Reverse proxy

The same two prefixes, and nothing else, if a proxy on the host terminates TLS:

```nginx
location /public/media/ {
    proxy_pass http://127.0.0.1:8080;
}
location /oauth/callback/ {
    proxy_pass http://127.0.0.1:8080;
}
location / {
    return 404;
}
```
