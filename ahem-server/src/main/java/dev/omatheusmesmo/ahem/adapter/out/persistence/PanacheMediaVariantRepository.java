package dev.omatheusmesmo.ahem.adapter.out.persistence;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;

@ApplicationScoped
class PanacheMediaVariantRepository implements PanacheRepositoryBase<MediaVariantEntity, MediaVariantEntityId> {
}
