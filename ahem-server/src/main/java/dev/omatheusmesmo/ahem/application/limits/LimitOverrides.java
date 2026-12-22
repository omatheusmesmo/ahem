package dev.omatheusmesmo.ahem.application.limits;

/** What the administrator set for one user. A null value means the instance default. */
public record LimitOverrides(Long mediaBytes, Integer accounts, Integer publicationsPerDay) {

    public static final LimitOverrides NONE = new LimitOverrides(null, null, null);
}
