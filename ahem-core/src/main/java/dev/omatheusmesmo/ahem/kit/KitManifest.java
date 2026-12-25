package dev.omatheusmesmo.ahem.kit;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

public record KitManifest(
        KitManifestSeries series,
        Map<String, String> accounts,
        List<KitManifestPost> posts) {

    public record KitManifestSeries(String slug, String title, String timezone, Boolean aiGenerated) {
    }

    public record KitManifestPost(
            String folder,
            LocalDate date,
            Boolean aiGenerated,
            List<KitManifestPublication> publications,
            KitManifestComposition composition) {
    }

    /** A post written once: base content and one target per network. Paths are relative to the post folder. */
    public record KitManifestComposition(
            String title,
            String text,
            String textFile,
            List<String> media,
            List<KitManifestTarget> targets) {
    }

    /** An absent {@code media} keeps the base files and an empty list means none. */
    public record KitManifestTarget(
            String network,
            String account,
            String format,
            LocalTime at,
            Boolean single,
            Boolean madeForKids,
            String title,
            String text,
            String textFile,
            List<String> media) {
    }

    public record KitManifestPublication(String folder, LocalTime at, Boolean aiGenerated, Boolean madeForKids) {
    }
}
