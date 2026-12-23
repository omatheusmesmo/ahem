package dev.omatheusmesmo.ahem.api;

/**
 * The notice that YouTube API Services Terms of Service Sec 9.1 requires wherever an upload is confirmed (ADR 0002).
 * The web UI, the CLI and the MCP server show this same text.
 */
public final class YouTubeNotice {

    public static final String UPLOAD = "By clicking 'upload,' you certify that the content you are uploading complies with the YouTube Terms of Service (including the YouTube Community Guidelines) at https://www.youtube.com/t/terms. Please be sure not to violate others' copyright or privacy rights.";

    private YouTubeNotice() {
    }
}
