package dev.omatheusmesmo.ahem.adapter.out.persistence;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;

@ApplicationScoped
class PanacheOAuthPendingRepository implements PanacheRepositoryBase<OAuthPendingEntity, String> {
}
