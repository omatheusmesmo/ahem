package io.github.omatheusmesmo.ahem.domain;

public class IllegalStatusTransitionException extends DomainException {

    private final PublicationStatus from;
    private final PublicationStatus to;

    public IllegalStatusTransitionException(PublicationStatus from, PublicationStatus to) {
        super("A publication cannot go from " + from + " to " + to);
        this.from = from;
        this.to = to;
    }

    public PublicationStatus from() {
        return from;
    }

    public PublicationStatus to() {
        return to;
    }
}
