package dev.omatheusmesmo.ahem.application.content;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.api.CalendarRuleResponse;
import dev.omatheusmesmo.ahem.api.CalendarRulesResponse;
import dev.omatheusmesmo.ahem.api.CalendarSlotResponse;
import dev.omatheusmesmo.ahem.api.FormatRulesResponse;
import dev.omatheusmesmo.ahem.api.MediaRulesResponse;
import dev.omatheusmesmo.ahem.api.NetworkRulesResponse;
import dev.omatheusmesmo.ahem.api.PublishingRulesResponse;
import dev.omatheusmesmo.ahem.api.TextRulesResponse;
import dev.omatheusmesmo.ahem.application.media.InstagramImagePolicy;
import dev.omatheusmesmo.ahem.application.publishing.PublishingCapsConfig;
import dev.omatheusmesmo.ahem.domain.CalendarEvaluationPolicy;
import dev.omatheusmesmo.ahem.domain.CalendarRule;
import dev.omatheusmesmo.ahem.domain.CalendarValidator;
import dev.omatheusmesmo.ahem.domain.FindingSeverity;
import dev.omatheusmesmo.ahem.domain.MediaConstraintPolicy;
import dev.omatheusmesmo.ahem.domain.MediaConstraints;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;

/**
 * Describes what {@link CalendarValidator}, {@link PublicationValidator} and the publishing engine
 * enforce. Every number comes from their configuration or constants.
 */
@ApplicationScoped
public class PublishingRulesService {

    private static final String DISABLED = "OFF";

    private final CalendarPolicyMapper policyMapper;
    private final PublishingCapsConfig caps;

    PublishingRulesService(CalendarPolicyMapper policyMapper, PublishingCapsConfig caps) {
        this.policyMapper = policyMapper;
        this.caps = caps;
    }

    public PublishingRulesResponse rules() {
        return new PublishingRulesResponse(calendarRules(),
                Arrays.stream(Network.values()).map(this::networkRules).toList());
    }

    private CalendarRulesResponse calendarRules() {
        CalendarEvaluationPolicy policy = policyMapper.evaluationPolicy();
        List<CalendarSlotResponse> slots = Arrays.stream(Network.values())
                .map(network -> new CalendarSlotResponse(network.name(), policy.defaultSlots().get(network).toString()))
                .toList();
        List<CalendarRuleResponse> rules = Arrays.stream(CalendarRule.values())
                .map(rule -> new CalendarRuleResponse(rule.name(), severityName(policy.severityFor(rule))))
                .toList();
        return new CalendarRulesResponse(policy.minLeadTime().toString(),
                CalendarValidator.MAX_PUBLICATIONS_PER_NETWORK_PER_DAY, slots, rules);
    }

    private static String severityName(FindingSeverity severity) {
        return severity == null ? DISABLED : severity.name();
    }

    private NetworkRulesResponse networkRules(Network network) {
        List<FormatRulesResponse> formats = Arrays.stream(PublicationFormat.values())
                .filter(format -> format.network() == network)
                .map(PublishingRulesService::formatRules)
                .toList();
        return new NetworkRulesResponse(network.name(), caps.capFor(network), formats);
    }

    private static FormatRulesResponse formatRules(PublicationFormat format) {
        MediaConstraints constraints = MediaConstraintPolicy.forFormat(format);
        return new FormatRulesResponse(format.name(), format != PublicationFormat.X_THREAD,
                textRules(format), mediaRules(format, constraints));
    }

    private static TextRulesResponse textRules(PublicationFormat format) {
        FormatLimits limits = FormatLimits.of(format);
        Integer urlWeight = format == PublicationFormat.X_THREAD ? XTextLength.URL_WEIGHT : null;
        Integer altText = switch (format) {
            case LINKEDIN_POST -> PublicationValidator.LINKEDIN_MAX_ALT_TEXT;
            case INSTAGRAM_IMAGE -> PublicationValidator.INSTAGRAM_MAX_ALT_TEXT;
            default -> null;
        };
        Integer longPosts = format == PublicationFormat.X_THREAD ? XTextLength.LONG_POST_MAX_LENGTH : null;
        return new TextRulesResponse(limits.maxText(), longPosts, urlWeight, limits.titleRequired(), limits.maxTitle(),
                limits.maxHashtags(), limits.maxMentions(), altText, limits.forbiddenCharacters());
    }

    private static MediaRulesResponse mediaRules(PublicationFormat format, MediaConstraints constraints) {
        boolean feedImage = format == PublicationFormat.INSTAGRAM_IMAGE;
        boolean reel = format == PublicationFormat.INSTAGRAM_REEL;
        boolean youtube = format.network() == Network.YOUTUBE;
        Long maxImagePixels = format == PublicationFormat.LINKEDIN_POST
                ? PublicationValidator.LINKEDIN_IMAGE_PIXEL_LIMIT - 1
                : null;
        Long maxThumbnailBytes = null;
        if (reel) {
            maxThumbnailBytes = InstagramImagePolicy.MAX_FILE_SIZE_BYTES;
        } else if (youtube) {
            maxThumbnailBytes = PublicationValidator.YOUTUBE_MAX_THUMBNAIL_BYTES;
        }
        return new MediaRulesResponse(
                constraints.maxItems(),
                FormatLimits.of(format).maxMediaPerItem(),
                constraints.maxSizeBytes(),
                feedImage ? InstagramImagePolicy.MAX_FILE_SIZE_BYTES : null,
                sorted(constraints.acceptedContentTypes()),
                constraints.minAspectRatio(),
                constraints.maxAspectRatio(),
                feedImage ? InstagramImagePolicy.MIN_WIDTH : null,
                constraints.maxWidth(),
                constraints.minDurationMs(),
                constraints.maxDurationMs(),
                sorted(constraints.acceptedVideoCodecs()),
                sorted(constraints.acceptedAudioCodecs()),
                constraints.minFrameRate(),
                constraints.maxFrameRate(),
                constraints.maxAudioSampleRate(),
                sorted(constraints.acceptedAudioChannels()),
                maxThumbnailBytes,
                reel ? InstagramImagePolicy.MAX_REEL_COVER_PIXELS : null,
                maxImagePixels);
    }

    private static <T extends Comparable<T>> List<T> sorted(Set<T> values) {
        return values.stream().sorted().toList();
    }
}
