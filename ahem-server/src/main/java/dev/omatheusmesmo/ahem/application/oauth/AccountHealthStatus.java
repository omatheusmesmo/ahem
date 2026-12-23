package dev.omatheusmesmo.ahem.application.oauth;

public enum AccountHealthStatus {
    HEALTHY,
    EXPIRING_SOON,
    EXPIRED,
    NEEDS_REAUTH,
    REFRESH_FAILING
}
