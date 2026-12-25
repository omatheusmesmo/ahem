package dev.omatheusmesmo.ahem.mcp;

import dev.omatheusmesmo.ahem.api.AccountHealthResponse;
import dev.omatheusmesmo.ahem.api.AgendaDayResponse;
import dev.omatheusmesmo.ahem.api.AgendaPublicationResponse;
import dev.omatheusmesmo.ahem.api.AgendaResponse;
import dev.omatheusmesmo.ahem.api.ApplyDefaultSlotsRequest;
import dev.omatheusmesmo.ahem.api.ApplyDefaultSlotsResponse;
import dev.omatheusmesmo.ahem.api.AuditEventResponse;
import dev.omatheusmesmo.ahem.api.CalendarDayResponse;
import dev.omatheusmesmo.ahem.api.CalendarFindingResponse;
import dev.omatheusmesmo.ahem.api.CalendarResponse;
import dev.omatheusmesmo.ahem.api.CalendarRuleResponse;
import dev.omatheusmesmo.ahem.api.CalendarRulesResponse;
import dev.omatheusmesmo.ahem.api.CalendarSlotResponse;
import dev.omatheusmesmo.ahem.api.CompositionApplyRequest;
import dev.omatheusmesmo.ahem.api.CompositionApplyResponse;
import dev.omatheusmesmo.ahem.api.CompositionFindingResponse;
import dev.omatheusmesmo.ahem.api.CompositionOutcomeResponse;
import dev.omatheusmesmo.ahem.api.CompositionOverride;
import dev.omatheusmesmo.ahem.api.CompositionPlannedItemResponse;
import dev.omatheusmesmo.ahem.api.CompositionPlannedResponse;
import dev.omatheusmesmo.ahem.api.CompositionPreviewResponse;
import dev.omatheusmesmo.ahem.api.CompositionRequest;
import dev.omatheusmesmo.ahem.api.CompositionResponse;
import dev.omatheusmesmo.ahem.api.CompositionTargetRequest;
import dev.omatheusmesmo.ahem.api.FormatRulesResponse;
import dev.omatheusmesmo.ahem.api.KitCompositionFindingResponse;
import dev.omatheusmesmo.ahem.api.KitImportPathRequest;
import dev.omatheusmesmo.ahem.api.KitImportPublicationResult;
import dev.omatheusmesmo.ahem.api.KitImportResponse;
import dev.omatheusmesmo.ahem.api.KitImportSkippedResult;
import dev.omatheusmesmo.ahem.api.KitScanProblemResponse;
import dev.omatheusmesmo.ahem.api.LockdownResponse;
import dev.omatheusmesmo.ahem.api.ManualTaskResponse;
import dev.omatheusmesmo.ahem.api.MeResponse;
import dev.omatheusmesmo.ahem.api.MediaAssetResponse;
import dev.omatheusmesmo.ahem.api.MediaRulesResponse;
import dev.omatheusmesmo.ahem.api.MediaUploadTicketRequest;
import dev.omatheusmesmo.ahem.api.MediaUploadTicketResponse;
import dev.omatheusmesmo.ahem.api.MetricSnapshotResponse;
import dev.omatheusmesmo.ahem.api.NetworkRulesResponse;
import dev.omatheusmesmo.ahem.api.PostResponse;
import dev.omatheusmesmo.ahem.api.ProblemResponse;
import dev.omatheusmesmo.ahem.api.ProblemViolation;
import dev.omatheusmesmo.ahem.api.PublicationCreateRequest;
import dev.omatheusmesmo.ahem.api.PublicationItemRequest;
import dev.omatheusmesmo.ahem.api.PublicationItemResponse;
import dev.omatheusmesmo.ahem.api.PublicationMediaRequest;
import dev.omatheusmesmo.ahem.api.PublicationMediaResponse;
import dev.omatheusmesmo.ahem.api.PublicationPageResponse;
import dev.omatheusmesmo.ahem.api.PublicationResponse;
import dev.omatheusmesmo.ahem.api.PublicationScheduleRequest;
import dev.omatheusmesmo.ahem.api.PublicationStepResponse;
import dev.omatheusmesmo.ahem.api.PublicationUpdateRequest;
import dev.omatheusmesmo.ahem.api.PublishingRulesResponse;
import dev.omatheusmesmo.ahem.api.SeriesCreateRequest;
import dev.omatheusmesmo.ahem.api.SeriesMetricRowResponse;
import dev.omatheusmesmo.ahem.api.SeriesMetricsResponse;
import dev.omatheusmesmo.ahem.api.SeriesResponse;
import dev.omatheusmesmo.ahem.api.SeriesShiftRequest;
import dev.omatheusmesmo.ahem.api.SeriesShiftResponse;
import dev.omatheusmesmo.ahem.api.SeriesUpdateRequest;
import dev.omatheusmesmo.ahem.api.ShiftedPublicationResponse;
import dev.omatheusmesmo.ahem.api.SkippedPublicationResponse;
import dev.omatheusmesmo.ahem.api.TextRulesResponse;
import dev.omatheusmesmo.ahem.mcp.McpModels.AccountSummary;
import dev.omatheusmesmo.ahem.mcp.McpModels.ApplyCalendarResult;
import dev.omatheusmesmo.ahem.mcp.McpModels.CalendarDaySummary;
import dev.omatheusmesmo.ahem.mcp.McpModels.CalendarEntry;
import dev.omatheusmesmo.ahem.mcp.McpModels.CalendarFindingSummary;
import dev.omatheusmesmo.ahem.mcp.McpModels.CalendarResult;
import dev.omatheusmesmo.ahem.mcp.McpModels.CalendarValidationResult;
import dev.omatheusmesmo.ahem.mcp.McpModels.CompositionInput;
import dev.omatheusmesmo.ahem.mcp.McpModels.CompositionOverrideInput;
import dev.omatheusmesmo.ahem.mcp.McpModels.CompositionRefusal;
import dev.omatheusmesmo.ahem.mcp.McpModels.CompositionTargetInput;
import dev.omatheusmesmo.ahem.mcp.McpModels.ItemInput;
import dev.omatheusmesmo.ahem.mcp.McpModels.KitImportSummary;
import dev.omatheusmesmo.ahem.mcp.McpModels.KitImportedPublication;
import dev.omatheusmesmo.ahem.mcp.McpModels.KitPostPreview;
import dev.omatheusmesmo.ahem.mcp.McpModels.KitProblemSummary;
import dev.omatheusmesmo.ahem.mcp.McpModels.KitPublicationPreview;
import dev.omatheusmesmo.ahem.mcp.McpModels.KitRefusal;
import dev.omatheusmesmo.ahem.mcp.McpModels.KitScanSummary;
import dev.omatheusmesmo.ahem.mcp.McpModels.KitSkippedPublication;
import dev.omatheusmesmo.ahem.mcp.McpModels.MediaInput;
import dev.omatheusmesmo.ahem.mcp.McpModels.PublicationDetailResult;
import dev.omatheusmesmo.ahem.mcp.McpModels.PublicationItemDetail;
import dev.omatheusmesmo.ahem.mcp.McpModels.PublicationMediaDetail;
import dev.omatheusmesmo.ahem.mcp.McpModels.PublicationPageResult;
import dev.omatheusmesmo.ahem.mcp.McpModels.PublicationReviewResult;
import dev.omatheusmesmo.ahem.mcp.McpModels.PublicationStepDetail;
import dev.omatheusmesmo.ahem.mcp.McpModels.PublicationSummary;
import dev.omatheusmesmo.ahem.mcp.McpModels.SeriesSummary;
import dev.omatheusmesmo.ahem.mcp.McpModels.ShiftSeriesResult;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection(targets = {
        MediaInput.class,
        ItemInput.class,
        CompositionInput.class,
        CompositionOverrideInput.class,
        CompositionRefusal.class,
        CompositionTargetInput.class,
        CompositionApplyRequest.class,
        CompositionApplyResponse.class,
        CompositionFindingResponse.class,
        CompositionOutcomeResponse.class,
        CompositionOverride.class,
        CompositionPlannedItemResponse.class,
        CompositionPlannedResponse.class,
        CompositionPreviewResponse.class,
        CompositionRequest.class,
        CompositionResponse.class,
        CompositionTargetRequest.class,
        PostResponse.class,
        AccountSummary.class,
        SeriesSummary.class,
        CalendarFindingSummary.class,
        CalendarEntry.class,
        CalendarDaySummary.class,
        CalendarResult.class,
        CalendarValidationResult.class,
        ApplyCalendarResult.class,
        PublicationSummary.class,
        PublicationPageResult.class,
        PublicationReviewResult.class,
        PublicationMediaDetail.class,
        PublicationItemDetail.class,
        PublicationStepDetail.class,
        PublicationDetailResult.class,
        KitProblemSummary.class,
        KitPublicationPreview.class,
        KitPostPreview.class,
        KitScanSummary.class,
        KitImportedPublication.class,
        KitSkippedPublication.class,
        KitImportSummary.class,
        KitRefusal.class,
        KitCompositionFindingResponse.class,
        AccountHealthResponse.class,
        AgendaDayResponse.class,
        AgendaPublicationResponse.class,
        AgendaResponse.class,
        ApplyDefaultSlotsRequest.class,
        ApplyDefaultSlotsResponse.class,
        AuditEventResponse.class,
        LockdownResponse.class,
        CalendarDayResponse.class,
        CalendarFindingResponse.class,
        CalendarResponse.class,
        KitImportPathRequest.class,
        KitImportPublicationResult.class,
        KitImportResponse.class,
        KitImportSkippedResult.class,
        KitScanProblemResponse.class,
        ManualTaskResponse.class,
        MeResponse.class,
        ProblemResponse.class,
        ProblemViolation.class,
        PublicationCreateRequest.class,
        PublicationItemRequest.class,
        PublicationItemResponse.class,
        PublicationMediaRequest.class,
        PublicationMediaResponse.class,
        PublicationPageResponse.class,
        PublicationResponse.class,
        PublicationScheduleRequest.class,
        PublicationStepResponse.class,
        PublicationUpdateRequest.class,
        MetricSnapshotResponse.class,
        SeriesCreateRequest.class,
        SeriesMetricRowResponse.class,
        SeriesMetricsResponse.class,
        SeriesResponse.class,
        SeriesUpdateRequest.class,
        SeriesShiftRequest.class,
        SeriesShiftResponse.class,
        ShiftedPublicationResponse.class,
        SkippedPublicationResponse.class,
        ShiftSeriesResult.class,
        CalendarRuleResponse.class,
        CalendarRulesResponse.class,
        CalendarSlotResponse.class,
        FormatRulesResponse.class,
        MediaRulesResponse.class,
        MediaAssetResponse.class,
        MediaUploadTicketRequest.class,
        MediaUploadTicketResponse.class,
        NetworkRulesResponse.class,
        PublishingRulesResponse.class,
        TextRulesResponse.class
})
final class McpModelReflection {

    private McpModelReflection() {
    }
}
