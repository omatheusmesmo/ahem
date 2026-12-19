package dev.omatheusmesmo.ahem.application.media;

/**
 * The public gateway answers every rejection the same way: not found, with nothing about the token,
 * the asset or the publication.
 */
public class PublicMediaNotFoundException extends RuntimeException {

    public PublicMediaNotFoundException() {
        super("Not found");
    }
}
