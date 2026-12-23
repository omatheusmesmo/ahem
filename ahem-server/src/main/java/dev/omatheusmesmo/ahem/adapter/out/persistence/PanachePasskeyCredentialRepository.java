package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;

@ApplicationScoped
class PanachePasskeyCredentialRepository implements PanacheRepositoryBase<PasskeyCredentialEntity, UUID> {
}
