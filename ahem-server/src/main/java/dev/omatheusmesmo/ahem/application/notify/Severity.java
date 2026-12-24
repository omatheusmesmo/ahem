package dev.omatheusmesmo.ahem.application.notify;

/**
 * How urgent a notice is, with the identity colour a chat service shows beside it. The values are the light theme
 * tokens of {@code docs/web/app.css}: cherry, honey and menthol.
 */
public enum Severity {
    DANGER("#b4233f"),
    ATTENTION("#efa51c"),
    GOOD("#0b6f66");

    private final String colour;

    Severity(String colour) {
        this.colour = colour;
    }

    public String colour() {
        return colour;
    }
}
