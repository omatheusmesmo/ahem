# ADR 0003: Web UI with Quarkus Qute

- Status: Accepted
- Date: 2026-12-17
- Decided by: Matheus Oliveira

## Context

Issue #16 originally specified Jakarta Faces (MyFaces plus PrimeFaces) as the web UI stack. On Quarkus 4 the PrimeFaces extension was only available as a milestone, Faces adds heavy native-image reflection and EL costs, and the default component look fights the Ahem visual identity (honey/aubergine, Fraunces, JetBrains Mono) without substantial custom work.

The server already serves static assets under `META-INF/resources/ui/` with shared design tokens in `ahem.css`, aligned with `docs/web/app.css`.

## Decision

The web UI is **server-rendered with Quarkus Qute**:

- Extension: `quarkus-qute` from the platform BOM (add with `quarkus ext add qute` in `ahem-server`).
- Templates live under `ahem-server/src/main/resources/templates/` (for example `ui/layout.html`, `ui/dashboard.html`).
- Route handlers live in `adapter.in.web` and inject application services through CDI, the same layering #16 intended for backing beans, without JSF or Facelets.
- Static assets (CSS, SVG logos, bundled fonts via mvnpm when needed) stay under `META-INF/resources/ui/`.
- Form authentication from #5 continues to guard `/ui/*`. Mutating actions use POST forms with CSRF protection (not JSF view state).
- No Node.js frontend build, no separate UI container, no external CDN for fonts or scripts.

HTMX or other client libraries are out of scope for this ADR. They can be added later if a screen needs partial updates without a full page reload.

## Consequences

- Issues #16 and #17 are rewritten to describe Qute pages and handlers instead of `.xhtml` and PrimeFaces widgets.
- Native image footprint for the UI should stay materially smaller than a Faces stack. #16 still requires before/after native size and memory in its PR.
- Calendar drag-and-drop (#17) may use HTML5 APIs with server round-trips or simple form posts instead of PrimeFaces Schedule events.
- `AGENTS.md` and the ai-memory implementation checklist no longer mention Quarkus Faces.

## Alternatives considered

| Option | Why not |
|--------|---------|
| Quarkus Faces (MyFaces + PrimeFaces) | Milestone on Q4, native risk, generic look, highest dependency weight |
| Quinoa (Vue/React/Svelte) | Extra Node toolchain and SPA bundle size on an 8 GB arm64 homelab target |
| Vaadin | Heavy runtime, different programming model, licensing |
| SPA calling REST only | Duplicates orchestration already in application services; session split already separates API key and form login |
