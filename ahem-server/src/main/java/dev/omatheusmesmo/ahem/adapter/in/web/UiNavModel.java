package dev.omatheusmesmo.ahem.adapter.in.web;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;

import dev.omatheusmesmo.ahem.application.task.ManualTasks;
import dev.omatheusmesmo.ahem.domain.Roles;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.quarkus.security.identity.SecurityIdentity;

@ApplicationScoped
@Named("uiNav")
@RegisterForReflection
public class UiNavModel {

    private final ManualTasks manualTasks;

    private final SecurityIdentity identity;

    UiNavModel(ManualTasks manualTasks, SecurityIdentity identity) {
        this.identity = identity;
        this.manualTasks = manualTasks;
    }

    public boolean isInstanceAdmin() {
        return identity.hasRole(Roles.INSTANCE_ADMIN);
    }

    public long openTaskCount() {
        return manualTasks.countOpen();
    }
}
