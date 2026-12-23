package dev.omatheusmesmo.ahem.domain;

/**
 * A business rule rejected one value that somebody typed. The field name lets a form point at it.
 */
public class RejectedFieldException extends DomainException {

    private final String field;

    public RejectedFieldException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
