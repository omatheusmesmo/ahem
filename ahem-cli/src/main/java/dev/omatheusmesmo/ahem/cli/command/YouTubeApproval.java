package dev.omatheusmesmo.ahem.cli.command;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.api.YouTubeNotice;
import dev.omatheusmesmo.ahem.cli.CliException;

/**
 * What approving a YouTube publication asks for (ADR 0002): the upload notice on screen and the Made for Kids
 * value that the caller states. At approval the stated value is only compared with the stored one, never written.
 */
final class YouTubeApproval {

    static final String OPTION = "made-for-kids";
    static final String DESCRIPTION = "Made for Kids value of the YouTube publications: true, false or unset; "
            + "required to approve them without a terminal";

    private static final String UNSET = "unset";
    private static final Set<String> VALUES = Set.of("true", "false", UNSET);

    private final String stated;

    private YouTubeApproval(String stated) {
        this.stated = stated;
    }

    static YouTubeApproval of(String raw) throws CliException {
        return new YouTubeApproval(raw == null ? null : parse(raw));
    }

    /** The value to store: {@code unset} is refused, because an update cannot clear a declaration. */
    static Boolean declaration(String raw) throws CliException {
        if (raw == null) {
            return null;
        }
        String value = parse(raw);
        if (UNSET.equals(value)) {
            throw CliException.usage("--made-for-kids takes true or false");
        }
        return Boolean.valueOf(value);
    }

    private static String parse(String raw) throws CliException {
        String value = raw.strip().toLowerCase(Locale.ROOT);
        if (!VALUES.contains(value)) {
            throw CliException.usage("--made-for-kids takes true, false or unset");
        }
        return value;
    }

    static String label(PublicationResponse publication) {
        return isYouTube(publication) ? label(publication.madeForKids()) : "";
    }

    static String label(Boolean madeForKids) {
        return "  made-for-kids=" + value(madeForKids);
    }

    void review(List<PublicationResponse> previews, boolean terminal) throws CliException {
        Map<UUID, Boolean> youTube = new LinkedHashMap<>();
        previews.stream().filter(YouTubeApproval::isYouTube)
                .forEach(publication -> youTube.put(publication.id(), publication.madeForKids()));
        review(youTube, terminal);
    }

    /** The same review for YouTube publications known only by their id and Made for Kids value. */
    void review(Map<UUID, Boolean> youTube, boolean terminal) throws CliException {
        if (youTube.isEmpty()) {
            return;
        }
        System.err.println(YouTubeNotice.UPLOAD);
        if (youTube.containsValue(null)) {
            System.err.println("Made for Kids (selfDeclaredMadeForKids) is not set where made-for-kids=unset: "
                    + "set it in YouTube Studio immediately after upload.");
        }
        if (stated == null) {
            if (!terminal) {
                throw CliException.usage("Refusing to approve a YouTube publication without a TTY; "
                        + "pass --made-for-kids true, false or unset, as listed for it");
            }
            return;
        }
        for (Map.Entry<UUID, Boolean> publication : youTube.entrySet()) {
            if (!stated.equals(value(publication.getValue()))) {
                throw CliException.usage("--made-for-kids " + stated + " does not match publication "
                        + publication.getKey() + ", which has " + value(publication.getValue())
                        + "; change it in the web UI, or approve publications with different values separately");
            }
        }
    }

    static boolean isYouTube(PublicationResponse publication) {
        return "youtube".equalsIgnoreCase(publication.network());
    }

    static String value(Boolean madeForKids) {
        return madeForKids == null ? UNSET : madeForKids.toString();
    }
}
