package dev.omatheusmesmo.ahem.adapter.in.nativeimage;

import dev.omatheusmesmo.ahem.application.web.DashboardService;
import io.quarkus.runtime.annotations.RegisterForReflection;

@RegisterForReflection(targets = {
        DashboardService.DashboardView.class,
        DashboardService.StatusCount.class,
        DashboardService.ScheduledRow.class,
        DashboardService.PublishedRow.class,
        DashboardService.AccountRow.class,
        DashboardService.CalendarErrorRow.class
})
final class DashboardViewReflection {
    private DashboardViewReflection() {
    }
}
