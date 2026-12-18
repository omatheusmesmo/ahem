package dev.omatheusmesmo.ahem.domain;

public enum FindingSeverity {
    ERROR,
    WARNING,
    INFO;

    public static FindingSeverity fromPolicy(String configured) {
        if (configured == null || configured.isBlank()) {
            return ERROR;
        }
        return switch (configured.trim().toUpperCase()) {
            case "OFF" -> null;
            case "WARNING" -> WARNING;
            case "INFO" -> INFO;
            case "ERROR" -> ERROR;
            default -> throw new DomainException("Unknown calendar rule severity: " + configured);
        };
    }
}
