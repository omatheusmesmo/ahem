package dev.omatheusmesmo.ahem.adapter.in.nativeimage;

import dev.omatheusmesmo.ahem.api.CalendarFindingResponse;
import dev.omatheusmesmo.ahem.api.KitImportPublicationResult;
import dev.omatheusmesmo.ahem.api.KitImportResponse;
import dev.omatheusmesmo.ahem.api.KitImportSkippedResult;
import dev.omatheusmesmo.ahem.api.KitScanProblemResponse;
import dev.omatheusmesmo.ahem.application.web.AccountsUiService;
import dev.omatheusmesmo.ahem.application.web.CalendarUiService;
import dev.omatheusmesmo.ahem.application.web.PublicationUiService;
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
        CalendarUiService.EventRow.class,
        CalendarUiService.FindingRow.class,
        AccountsUiService.Page.class,
        AccountsUiService.NetworkPanel.class,
        AccountsUiService.AccountCard.class,
        Series.class,
        KitImportResponse.class,
        KitImportPublicationResult.class,
        KitImportSkippedResult.class,
        KitScanProblemResponse.class,
        CalendarFindingResponse.class
})
final class WebUiViewReflection {
    private WebUiViewReflection() {
    }
}
