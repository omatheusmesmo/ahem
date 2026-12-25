package dev.omatheusmesmo.ahem.domain;

public enum Network {
    X,
    LINKEDIN,
    INSTAGRAM,
    YOUTUBE;

    /** Only YouTube reads a Made for Kids value, so no other network takes one. */
    public boolean refusesAudience(Boolean madeForKids) {
        return madeForKids != null && this != YOUTUBE;
    }
}
