package dev.omatheusmesmo.ahem.application.content;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.DuplicateResourceException;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Series;

@ApplicationScoped
public class SeriesService {

    private static final String DEFAULT_TIMEZONE = "America/Sao_Paulo";

    private final SeriesRepository seriesRepository;

    SeriesService(SeriesRepository seriesRepository) {
        this.seriesRepository = seriesRepository;
    }

    @Transactional
    public Series create(UUID ownerId, String slug, String title, String rawTimezone) {
        return create(ownerId, slug, title, rawTimezone, Set.of());
    }

    @Transactional
    public Series create(UUID ownerId, String slug, String title, String rawTimezone, Set<DayOfWeek> quietWeekdays) {
        if (seriesRepository.findBySlug(ownerId, slug).isPresent()) {
            throw new DuplicateResourceException("Series already exists: " + slug);
        }
        ZoneId zone = parseZone(rawTimezone != null && !rawTimezone.isBlank() ? rawTimezone : DEFAULT_TIMEZONE);
        Series created = new Series(UUID.randomUUID(), ownerId, slug, title, zone, quietWeekdays);
        return seriesRepository.save(created);
    }

    @Transactional
    public Series update(UUID ownerId, String slug, Set<DayOfWeek> quietWeekdays) {
        return seriesRepository.save(getBySlug(ownerId, slug).withQuietWeekdays(quietWeekdays));
    }

    public List<Series> list(UUID ownerId, PageRequest page) {
        return seriesRepository.list(ownerId, page);
    }

    public Series getBySlug(UUID ownerId, String slug) {
        return seriesRepository.findBySlug(ownerId, slug)
                .orElseThrow(() -> new ResourceNotFoundException("There is no series " + slug));
    }

    private static ZoneId parseZone(String zoneId) {
        try {
            return ZoneId.of(zoneId);
        } catch (DateTimeException invalid) {
            throw new DomainException("Invalid IANA time zone: " + zoneId);
        }
    }
}
