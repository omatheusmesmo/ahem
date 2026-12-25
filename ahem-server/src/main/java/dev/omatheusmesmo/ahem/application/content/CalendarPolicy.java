package dev.omatheusmesmo.ahem.application.content;

import java.time.Duration;
import java.util.Map;

import io.smallrye.config.ConfigMapping;
import io.smallrye.config.WithDefault;

@ConfigMapping(prefix = "ahem.calendar")
public interface CalendarPolicy {

    @WithDefault("5m")
    Duration minLeadTime();

    /**
     * Default local times per network key: {@code linkedin}, {@code x}, {@code instagram}, {@code youtube}.
     */
    Map<String, String> slots();

    Rules rules();

    interface Rules {

        @WithDefault("ERROR")
        String maxPerNetworkPerDay();

        @WithDefault("ERROR")
        String minLeadTime();

        @WithDefault("WARNING")
        String formatMix();

        @WithDefault("WARNING")
        String formatRepeat();

        @WithDefault("ERROR")
        String youtubeLongAndShortSameDay();

        @WithDefault("INFO")
        String seriesGap();

        @WithDefault("ERROR")
        String quietWeekday();
    }
}
