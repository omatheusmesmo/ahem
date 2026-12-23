package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.port.MediaRelocationRepository;
import dev.omatheusmesmo.ahem.application.tenancy.AcrossOwners;

@ApplicationScoped
class MediaRelocationRepositoryAdapter implements MediaRelocationRepository {

    private static final String SELECT_ASSETS = "select a.id, '', a.ownerUserId, a.sha256, a.storagePath"
            + " from MediaAssetEntity a";
    private static final String SELECT_VARIANTS = "select v.id.assetId, v.id.variantName, a.ownerUserId, v.sha256,"
            + " v.storagePath from MediaVariantEntity v join MediaAssetEntity a on a.id = v.id.assetId";
    private static final String OUTSIDE = " not like concat(cast(a.ownerUserId as string), '/%')";

    private final EntityManager entityManager;

    MediaRelocationRepositoryAdapter(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    @AcrossOwners
    @Override
    @Transactional
    public List<StoredFile> findAssetsOutsideOwnerDirectoryAcrossOwners(UUID afterId, int limit) {
        return files(query(SELECT_ASSETS + " where a.purgedAt is null and a.id > :afterId and a.storagePath" + OUTSIDE
                + " order by a.id")
                .setParameter("afterId", afterId)
                .setMaxResults(limit));
    }

    @AcrossOwners
    @Override
    @Transactional
    public List<StoredFile> findVariantsOutsideOwnerDirectoryAcrossOwners(UUID afterAssetId, String afterVariant,
            int limit) {
        return files(query(SELECT_VARIANTS + " where (v.id.assetId > :afterAssetId or (v.id.assetId = :afterAssetId"
                + " and v.id.variantName > :afterVariant)) and v.storagePath" + OUTSIDE
                + " order by v.id.assetId, v.id.variantName")
                .setParameter("afterAssetId", afterAssetId)
                .setParameter("afterVariant", afterVariant)
                .setMaxResults(limit));
    }

    @AcrossOwners
    @Override
    @Transactional
    public List<StoredFile> findBySha256AcrossOwners(String sha256) {
        return Stream.concat(
                files(query(SELECT_ASSETS + " where a.purgedAt is null and a.sha256 = :sha256").setParameter("sha256", sha256))
                        .stream(),
                files(query(SELECT_VARIANTS + " where v.sha256 = :sha256").setParameter("sha256", sha256)).stream())
                .toList();
    }

    @AcrossOwners
    @Override
    @Transactional
    public boolean relocateAcrossOwners(StoredFile file, String storagePath) {
        if (file.variant() == null) {
            MediaAssetEntity asset = entityManager.find(MediaAssetEntity.class, file.assetId());
            if (asset == null) {
                return false;
            }
            asset.storagePath = storagePath;
            return true;
        }
        MediaVariantEntity variant = entityManager.find(MediaVariantEntity.class,
                new MediaVariantEntityId(file.assetId(), file.variant()));
        if (variant == null) {
            return false;
        }
        variant.storagePath = storagePath;
        return true;
    }

    private TypedQuery<Object[]> query(String jpql) {
        return entityManager.createQuery(jpql, Object[].class);
    }

    private static List<StoredFile> files(TypedQuery<Object[]> query) {
        return query.getResultList().stream()
                .map(row -> new StoredFile((UUID) row[0], variantName((String) row[1]), (UUID) row[2],
                        (String) row[3], (String) row[4]))
                .toList();
    }

    private static String variantName(String value) {
        return value.isEmpty() ? null : value;
    }
}
