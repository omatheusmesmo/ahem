package dev.omatheusmesmo.ahem.cli;

import dev.omatheusmesmo.ahem.api.AccountConnectResponse;
import dev.omatheusmesmo.ahem.api.AccountHealthResponse;
import dev.omatheusmesmo.ahem.api.AccountResponse;
import dev.omatheusmesmo.ahem.api.AgendaDayResponse;
import dev.omatheusmesmo.ahem.api.AgendaPublicationResponse;
import dev.omatheusmesmo.ahem.api.AgendaResponse;
import dev.omatheusmesmo.ahem.api.ApiKeyCreateRequest;
import dev.omatheusmesmo.ahem.api.ApiKeyCreatedResponse;
import dev.omatheusmesmo.ahem.api.ApiKeyResponse;
import dev.omatheusmesmo.ahem.api.ApplyDefaultSlotsRequest;
import dev.omatheusmesmo.ahem.api.ApplyDefaultSlotsResponse;
import dev.omatheusmesmo.ahem.api.AuditEventResponse;
import dev.omatheusmesmo.ahem.api.BulkApproveRequest;
import dev.omatheusmesmo.ahem.api.BulkApproveResponse;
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
import dev.omatheusmesmo.ahem.api.InfoResponse;
import dev.omatheusmesmo.ahem.api.InvitationCreateRequest;
import dev.omatheusmesmo.ahem.api.InvitationCreatedResponse;
import dev.omatheusmesmo.ahem.api.InvitationResponse;
import dev.omatheusmesmo.ahem.api.KitAccountRequest;
import dev.omatheusmesmo.ahem.api.KitCompositionFindingResponse;
import dev.omatheusmesmo.ahem.api.KitCompositionRequest;
import dev.omatheusmesmo.ahem.api.KitCompositionTargetRequest;
import dev.omatheusmesmo.ahem.api.KitDescriptorRequest;
import dev.omatheusmesmo.ahem.api.KitImportPublicationResult;
import dev.omatheusmesmo.ahem.api.KitImportRequest;
import dev.omatheusmesmo.ahem.api.KitImportResponse;
import dev.omatheusmesmo.ahem.api.KitImportSkippedResult;
import dev.omatheusmesmo.ahem.api.KitItemRequest;
import dev.omatheusmesmo.ahem.api.KitMediaRequest;
import dev.omatheusmesmo.ahem.api.KitPostRequest;
import dev.omatheusmesmo.ahem.api.KitPublicationRequest;
import dev.omatheusmesmo.ahem.api.KitScanProblemResponse;
import dev.omatheusmesmo.ahem.api.KitSeriesRequest;
import dev.omatheusmesmo.ahem.api.LockdownRequest;
import dev.omatheusmesmo.ahem.api.LockdownResponse;
import dev.omatheusmesmo.ahem.api.ManualMetricsRequest;
import dev.omatheusmesmo.ahem.api.ManualTaskResponse;
import dev.omatheusmesmo.ahem.api.MeResponse;
import dev.omatheusmesmo.ahem.api.MediaAssetResponse;
import dev.omatheusmesmo.ahem.api.MediaRulesResponse;
import dev.omatheusmesmo.ahem.api.MetricSnapshotResponse;
import dev.omatheusmesmo.ahem.api.MetricsComparisonGroupResponse;
import dev.omatheusmesmo.ahem.api.MetricsComparisonResponse;
import dev.omatheusmesmo.ahem.api.NetworkAppRequest;
import dev.omatheusmesmo.ahem.api.NetworkAppResponse;
import dev.omatheusmesmo.ahem.api.NetworkRulesResponse;
import dev.omatheusmesmo.ahem.api.PastedTokenRequest;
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
import dev.omatheusmesmo.ahem.api.ReviewedPublication;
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
import dev.omatheusmesmo.ahem.api.UserResponse;
import dev.omatheusmesmo.ahem.api.UserSettingsRequest;
import dev.omatheusmesmo.ahem.api.UserSettingsResponse;
import dev.omatheusmesmo.ahem.api.WebSessionResponse;
import dev.omatheusmesmo.ahem.kit.KitManifest;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection(targets = {
        AccountConnectResponse.class,
        AccountHealthResponse.class,
        AccountResponse.class,
        AgendaDayResponse.class,
        AgendaPublicationResponse.class,
        AgendaResponse.class,
        ApiKeyCreateRequest.class,
        ApiKeyCreatedResponse.class,
        ApiKeyResponse.class,
        ApplyDefaultSlotsRequest.class,
        ApplyDefaultSlotsResponse.class,
        AuditEventResponse.class,
        LockdownResponse.class,
        LockdownRequest.class,
        BulkApproveRequest.class,
        BulkApproveResponse.class,
        CalendarDayResponse.class,
        CalendarFindingResponse.class,
        CalendarResponse.class,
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
        CompositionProblem.class,
        InfoResponse.class,
        KitAccountRequest.class,
        PastedTokenRequest.class,
        KitCompositionFindingResponse.class,
        KitCompositionRequest.class,
        KitCompositionTargetRequest.class,
        KitManifest.class,
        KitManifest.KitManifestSeries.class,
        KitManifest.KitManifestPost.class,
        KitManifest.KitManifestPublication.class,
        KitManifest.KitManifestComposition.class,
        KitManifest.KitManifestTarget.class,
        KitDescriptorRequest.class,
        KitImportPublicationResult.class,
        KitImportRequest.class,
        KitImportResponse.class,
        KitImportSkippedResult.class,
        KitItemRequest.class,
        KitMediaRequest.class,
        KitPostRequest.class,
        KitPublicationRequest.class,
        KitScanProblemResponse.class,
        KitSeriesRequest.class,
        ManualMetricsRequest.class,
        ManualTaskResponse.class,
        MediaAssetResponse.class,
        MetricSnapshotResponse.class,
        MetricsComparisonGroupResponse.class,
        MetricsComparisonResponse.class,
        PostResponse.class,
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
        ReviewedPublication.class,
        SeriesCreateRequest.class,
        SeriesMetricRowResponse.class,
        SeriesMetricsResponse.class,
        SeriesResponse.class,
        SeriesUpdateRequest.class,
        SeriesShiftRequest.class,
        SeriesShiftResponse.class,
        ShiftedPublicationResponse.class,
        SkippedPublicationResponse.class,
        CalendarRuleResponse.class,
        CalendarRulesResponse.class,
        CalendarSlotResponse.class,
        FormatRulesResponse.class,
        MediaRulesResponse.class,
        NetworkRulesResponse.class,
        PublishingRulesResponse.class,
        TextRulesResponse.class,
        WebSessionResponse.class,
        MeResponse.class,
        InvitationCreateRequest.class,
        InvitationCreatedResponse.class,
        InvitationResponse.class,
        NetworkAppRequest.class,
        NetworkAppResponse.class,
        UserResponse.class,
        UserSettingsRequest.class,
        UserSettingsResponse.class,
        StoredProfile.class,
        StoredProfiles.class,
        StoredProxy.class,
        StoredProxy.StoredHeader.class,
        StoredProxy.StoredTokenCommand.class
})
final class CliModelReflection {

    private CliModelReflection() {
    }
}
