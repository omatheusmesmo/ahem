package dev.omatheusmesmo.ahem.api;

/**
 * Body of {@code POST /api/v1/posts/{id}/composition/apply}. {@code onlyValid} applies the targets
 * without errors instead of writing nothing.
 */
public record CompositionApplyRequest(Boolean onlyValid) {
}
