package dev.omatheusmesmo.ahem.adapter.in.web;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;

import dev.omatheusmesmo.ahem.application.task.ManualTasks;
import io.quarkus.runtime.annotations.RegisterForReflection;

@ApplicationScoped
@Named("uiNav")
@RegisterForReflection
public class UiNavModel {

    private final ManualTasks manualTasks;

    UiNavModel(ManualTasks manualTasks) {
        this.manualTasks = manualTasks;
    }

    public long openTaskCount() {
        return manualTasks.countOpen();
    }
}
