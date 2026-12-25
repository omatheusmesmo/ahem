package dev.omatheusmesmo.ahem.mcp;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.fasterxml.jackson.annotation.JsonInclude;

import dev.omatheusmesmo.ahem.api.CompositionFindingResponse;
import dev.omatheusmesmo.ahem.api.CompositionOutcomeResponse;
import dev.omatheusmesmo.ahem.api.KitCompositionFindingResponse;
import dev.omatheusmesmo.ahem.api.SeriesResponse;
import dev.omatheusmesmo.ahem.api.SeriesShiftResponse;

public final class McpModels {

    private McpModels() {
    }

    public record MediaInput(
            @NotBlank String mediaAssetId,
            @Min(0) int position,
            @NotBlank String role,
            String altText) {
    }

    public record ItemInput(
            @Min(0) int position,
            @Size(max = 255) String title,
            @NotNull String text,
            List<@Valid MediaInput> media,
            String altText) {

        public ItemInput {
            media = media == null ? List.of() : List.copyOf(media);
        }
    }

    public record CompositionInput(
            String title,
            String body,
            Boolean aiGenerated,
            List<String> media,
            List<CompositionTargetInput> targets) {
    }

    public record CompositionTargetInput(
            @NotBlank String accountId,
            String format,
            String scheduledAt,
            Boolean single,
            Boolean madeForKids,
            CompositionOverrideInput override) {
    }

    public record CompositionOverrideInput(
            String title,
            String text,
            List<String> media,
            List<ItemInput> items) {
    }

    /** The findings that kept a composition from being applied, as the server answers them. */
    public record CompositionRefusal(
            String title,
            String detail,
            List<CompositionOutcomeResponse> refused,
            List<CompositionFindingResponse> findings) {
    }

    /** The findings that kept a kit from being imported. */
    public record KitRefusal(
            String title,
            String detail,
            List<CompositionOutcomeResponse> refused,
            List<KitCompositionFindingResponse> findings) {
    }

    public record AccountSummary(
            UUID id,
            String network,
            String handle,
            String status,
            String healthStatus,
            Instant accessTokenExpiresAt,
            Instant refreshTokenExpiresAt,
            Instant reauthRequiredBy,
            Integer publishingQuotaUsed,
            Integer publishingQuotaLimit,
            String permissionHint) {
    }

    public record SeriesSummary(
            UUID id,
            String slug,
            String title,
            String timezone,
            List<String> quietWeekdays) {

        static SeriesSummary of(SeriesResponse series) {
            return new SeriesSummary(series.id(), series.slug(), series.title(), series.timezone(),
                    series.quietWeekdays());
        }
    }

    public record CalendarFindingSummary(
            String rule,
            String severity,
            LocalDate date,
            List<UUID> publicationIds,
            String message) {
    }

    public record CalendarEntry(
            UUID id,
            String format,
            String status,
            String scheduledLocalTime,
            boolean aiGenerated,
            String textPreview) {
    }

    public record CalendarDaySummary(
            LocalDate date,
            List<CalendarEntry> publications) {
    }

    public record CalendarResult(
            String seriesSlug,
            String timezone,
            List<CalendarDaySummary> days,
            List<CalendarFindingSummary> findings) {
    }

    public record CalendarValidationResult(
            String seriesSlug,
            int errorCount,
            int warningCount,
            int infoCount,
            List<CalendarFindingSummary> findings) {
    }

    public record ApplyCalendarResult(
            String seriesSlug,
            LocalDate startDate,
            int scheduledCount) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PublicationSummary(
            UUID id,
            UUID postId,
            UUID accountId,
            String network,
            String format,
            String status,
            Instant scheduledAt,
            String scheduledLocalTime,
            String timezone,
            boolean aiGenerated,
            Boolean madeForKids,
            BigDecimal estimatedCostUsd,
            long version,
            String textPreview,
            boolean textTruncated,
            String externalId,
            String permalink,
            String failureReason,
            List<String> allowedNextActions,
            String approvalNote) {
    }

    public record PublicationPageResult(
            List<PublicationSummary> items,
            String nextCursor) {
    }

    public record PublicationMediaDetail(
            UUID mediaAssetId,
            int position,
            String role,
            String altText) {
    }

    public record PublicationItemDetail(
            UUID id,
            int position,
            String title,
            String text,
            List<PublicationMediaDetail> media,
            String altText) {
    }

    public record PublicationStepDetail(
            UUID id,
            int position,
            String action,
            String status,
            String externalRef,
            int attempts,
            int waitCount,
            Instant nextAttemptAt,
            String lastError,
            Instant updatedAt) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PublicationDetailResult(
            UUID id,
            UUID postId,
            UUID accountId,
            String network,
            String format,
            String status,
            Instant scheduledAt,
            String scheduledLocalTime,
            String timezone,
            Instant approvedAt,
            Instant publishedAt,
            String externalId,
            String permalink,
            String failureReason,
            boolean aiGenerated,
            Boolean madeForKids,
            BigDecimal estimatedCostUsd,
            long version,
            List<PublicationItemDetail> items,
            List<PublicationStepDetail> steps,
            List<String> allowedNextActions,
            String confirmationHash,
            String youtubeUploadNotice,
            String madeForKidsNote,
            String approvalNote) {
    }

    public record ShiftSeriesResult(
            SeriesShiftResponse shift,
            String youtubeUploadNotice,
            String approvalNote) {
    }

    public record PublicationReviewResult(
            List<PublicationDetailResult> items,
            String nextCursor) {
    }

    public record KitProblemSummary(
            String kind,
            String path,
            String message) {
    }

    public record KitPublicationPreview(
            String folder,
            String format,
            String scheduledTime,
            Boolean aiGenerated,
            Boolean madeForKids,
            int itemCount,
            String textPreview,
            int mediaCount) {
    }

    public record KitPostPreview(
            String folder,
            int ordinal,
            String slug,
            String title,
            LocalDate plannedDate,
            Boolean aiGenerated,
            List<KitPublicationPreview> publications) {
    }

    public record KitScanSummary(
            String path,
            String seriesSlug,
            String seriesTitle,
            String timezone,
            Boolean seriesAiGenerated,
            Map<String, String> accounts,
            List<KitPostPreview> posts,
            List<KitProblemSummary> problems) {
    }

    public record KitImportedPublication(
            UUID publicationId,
            String postFolder,
            String publicationFolder,
            String format,
            boolean aiGenerated,
            Boolean madeForKids) {
    }

    public record KitSkippedPublication(
            UUID publicationId,
            String postFolder,
            String publicationFolder,
            String reason) {
    }

    public record KitImportSummary(
            boolean dryRun,
            List<KitImportedPublication> created,
            List<KitImportedPublication> updated,
            List<KitSkippedPublication> skipped,
            List<KitProblemSummary> problems,
            List<CalendarFindingSummary> calendarFindings,
            String approvalNote,
            List<KitCompositionFindingResponse> compositionFindings) {
    }
}
