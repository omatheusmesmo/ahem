package dev.omatheusmesmo.ahem.application.security.oauth;

public class OAuthProtocolException extends RuntimeException {

    private final int status;
    private final String error;
    private final String description;

    public OAuthProtocolException(int status, String error, String description) {
        super(error + ": " + description);
        this.status = status;
        this.error = error;
        this.description = description;
    }

    public int status() {
        return status;
    }

    public String error() {
        return error;
    }

    public String description() {
        return description;
    }
}
