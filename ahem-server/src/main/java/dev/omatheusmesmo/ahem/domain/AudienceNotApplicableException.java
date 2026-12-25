package dev.omatheusmesmo.ahem.domain;

/**
 * A Made for Kids value was given for a publication that is not for YouTube, the only network that reads it.
 */
public class AudienceNotApplicableException extends RejectedFieldException {

    public static final String FIELD = "madeForKids";
    public static final String RULE = "madeForKids is only for YouTube publications";

    public AudienceNotApplicableException() {
        super(FIELD, RULE);
    }

    private AudienceNotApplicableException(String message) {
        super(FIELD, message);
    }

    /** The same refusal, saying which of several publications it is about. */
    public AudienceNotApplicableException at(String where) {
        return new AudienceNotApplicableException(RULE + ": " + where);
    }
}
