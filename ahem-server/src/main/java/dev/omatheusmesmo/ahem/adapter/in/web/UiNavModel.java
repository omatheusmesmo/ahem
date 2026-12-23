package dev.omatheusmesmo.ahem.adapter.in.web;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;

import dev.omatheusmesmo.ahem.adapter.in.security.CurrentActor;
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

    private final CurrentActor currentActor;

    UiNavModel(ManualTasks manualTasks, SecurityIdentity identity, CurrentActor currentActor) {
        this.currentActor = currentActor;
        this.identity = identity;
        this.manualTasks = manualTasks;
    }

    public boolean isInstanceAdmin() {
        return identity.hasRole(Roles.INSTANCE_ADMIN);
    }

    public boolean isEditor() {
        return identity.hasRole(Roles.EDITOR);
    }

    public boolean isApprover() {
        return identity.hasRole(Roles.APPROVER);
    }

    public String username() {
        return identity.isAnonymous() ? null : identity.getPrincipal().getName();
    }

    public boolean canWrite() {
        return !identity.isAnonymous() && currentActor.roleNames().contains(Roles.EDITOR);
    }

    public long openTaskCount() {
        return identity.isAnonymous() ? 0 : manualTasks.countOpen(currentActor.userId());
    }

    /** Path import reads the server kit directory, so only an instance administrator is offered it. */
    public boolean canImportKitPaths() {
        return isEditor() && currentActor.ownerIsInstanceAdmin();
    }
}
