package dev.omatheusmesmo.ahem.adapter.in.nativeimage;

import dev.omatheusmesmo.ahem.adapter.in.rest.ConnectionFailurePage;
import dev.omatheusmesmo.ahem.adapter.in.web.UiSecurityResource;
import dev.omatheusmesmo.ahem.api.CalendarFindingResponse;
import dev.omatheusmesmo.ahem.api.KitImportPublicationResult;
import dev.omatheusmesmo.ahem.api.KitImportResponse;
import dev.omatheusmesmo.ahem.api.KitImportSkippedResult;
import dev.omatheusmesmo.ahem.api.KitScanProblemResponse;
import dev.omatheusmesmo.ahem.api.MetricsComparisonGroupResponse;
import dev.omatheusmesmo.ahem.api.MetricsComparisonResponse;
import dev.omatheusmesmo.ahem.api.SeriesMetricRowResponse;
import dev.omatheusmesmo.ahem.api.SeriesMetricsResponse;
import dev.omatheusmesmo.ahem.application.oauth.ConnectionCheck;
import dev.omatheusmesmo.ahem.application.web.AccountsUiService;
import dev.omatheusmesmo.ahem.application.web.AgendaUiService;
import dev.omatheusmesmo.ahem.application.web.CalendarUiService;
import dev.omatheusmesmo.ahem.application.web.MetricsUiService;
import dev.omatheusmesmo.ahem.application.web.PublicationUiService;
import dev.omatheusmesmo.ahem.application.web.TasksUiService;
import dev.omatheusmesmo.ahem.domain.Series;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection(targets = {
        PublicationUiService.ListPage.class,
        PublicationUiService.Row.class,
        PublicationUiService.DetailPage.class,
        PublicationUiService.ItemRow.class,
        PublicationUiService.MediaRow.class,
        PublicationUiService.StepRow.class,
        PublicationUiService.BulkRow.class,
        CalendarUiService.Page.class,
        CalendarUiService.Week.class,
        CalendarUiService.Day.class,
        CalendarUiService.EventRow.class,
        CalendarUiService.FindingRow.class,
        AccountsUiService.Page.class,
        AccountsUiService.NetworkPanel.class,
        AccountsUiService.DeveloperPortal.class,
        AccountsUiService.Setup.class,
        AccountsUiService.AccountCard.class,
        ConnectionCheck.class,
        ConnectionFailurePage.class,
        TasksUiService.Page.class,
        TasksUiService.DayGroup.class,
        TasksUiService.TaskItem.class,
        AgendaUiService.Page.class,
        AgendaUiService.DayRow.class,
        AgendaUiService.PublicationRow.class,
        AgendaUiService.TaskRow.class,
        MetricsUiService.Page.class,
        MetricsUiService.ComparisonCard.class,
        MetricsUiService.RowView.class,
        Series.class,
        UiSecurityResource.PasskeyRow.class,
        KitImportResponse.class,
        KitImportPublicationResult.class,
        KitImportSkippedResult.class,
        KitScanProblemResponse.class,
        CalendarFindingResponse.class,
        SeriesMetricsResponse.class,
        SeriesMetricRowResponse.class,
        MetricsComparisonResponse.class,
        MetricsComparisonGroupResponse.class
})
final class WebUiViewReflection {
    private WebUiViewReflection() {
    }
}
