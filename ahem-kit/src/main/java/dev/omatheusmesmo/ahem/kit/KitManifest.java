package dev.omatheusmesmo.ahem.kit;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record KitManifest(
        KitManifestSeries series,
        Map<String, String> accounts,
        List<KitManifestPost> posts) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record KitManifestSeries(String slug, String title, String timezone, Boolean aiGenerated) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record KitManifestPost(
            String folder,
            LocalDate date,
            Boolean aiGenerated,
            List<KitManifestPublication> publications) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record KitManifestPublication(String folder, LocalTime at, Boolean aiGenerated) {
    }
}
