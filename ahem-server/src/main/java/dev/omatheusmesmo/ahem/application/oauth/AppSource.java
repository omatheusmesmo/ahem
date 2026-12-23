package dev.omatheusmesmo.ahem.application.oauth;

/** Which developer app a connection goes through. */
public enum AppSource {
    /** The app the user registered themselves. */
    OWN,
    /** The app of the instance, configured by the operator. */
    INSTANCE
}
