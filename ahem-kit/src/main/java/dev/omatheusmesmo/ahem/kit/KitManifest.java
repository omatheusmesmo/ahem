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
            List<KitManifestPublication> publications) {
    }

    public record KitManifestPublication(String folder, LocalTime at, Boolean aiGenerated) {
    }
}
