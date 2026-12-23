package dev.omatheusmesmo.ahem.kit;

public record KitMediaRef(String relativePath, String sha256, String fileName, String altText) {

    public KitMediaRef(String relativePath, String sha256, String fileName) {
        this(relativePath, sha256, fileName, null);
    }

    KitMediaRef withAltText(String text) {
        return new KitMediaRef(relativePath, sha256, fileName, text);
    }

}
