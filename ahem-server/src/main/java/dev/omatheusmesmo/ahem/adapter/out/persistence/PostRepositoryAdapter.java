package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.domain.Post;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;

@ApplicationScoped
class PostRepositoryAdapter implements PostRepository {

    private static final String OWNED_SERIES = "seriesId in (select s.id from SeriesEntity s where s.ownerUserId = ?2)";

    private final PanachePostRepository posts;

    PostRepositoryAdapter(PanachePostRepository posts) {
        this.posts = posts;
    }

    @Override
    @Transactional
    public Post save(UUID ownerId, Post post) {
        if (posts.getEntityManager()
                .createQuery("select count(s) from SeriesEntity s where s.id = :id and s.ownerUserId = :owner",
                        Long.class)
                .setParameter("id", post.seriesId())
                .setParameter("owner", ownerId)
                .getSingleResult() == 0) {
            throw new IllegalStateException("Series " + post.seriesId() + " belongs to another user");
        }
        PostEntity entity = posts.findById(post.id());
        if (entity == null) {
            entity = new PostEntity();
            entity.id = post.id();
        }
        entity.seriesId = post.seriesId();
        entity.ordinal = post.ordinal();
        entity.slug = post.slug();
        entity.title = post.title();
        entity.plannedDate = post.plannedDate();
        posts.persist(entity);
        return toDomain(entity);
    }

    @Override
    @Transactional
    public Optional<Post> findById(UUID ownerId, UUID id) {
        return posts.find("id = ?1 and " + OWNED_SERIES, id, ownerId).firstResultOptional()
                .map(PostRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<Post> findBySeries(UUID ownerId, UUID seriesId, PageRequest page) {
        return posts.find("seriesId = ?1 and " + OWNED_SERIES, Sort.by("ordinal"), seriesId, ownerId)
                .page(Page.of(page.page(), page.size())).stream()
                .map(PostRepositoryAdapter::toDomain).toList();
    }

    @Override
    @Transactional
    public Optional<Post> findBySeriesAndOrdinal(UUID ownerId, UUID seriesId, int ordinal) {
        return posts.find("seriesId = ?1 and " + OWNED_SERIES + " and ordinal = ?3", seriesId, ownerId, ordinal)
                .firstResultOptional()
                .map(PostRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<Post> listAllBySeries(UUID ownerId, UUID seriesId) {
        return posts.find("seriesId = ?1 and " + OWNED_SERIES, Sort.by("ordinal"), seriesId, ownerId).stream()
                .map(PostRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    @Transactional
    public int highestOrdinal(UUID ownerId, UUID seriesId) {
        return posts.find("seriesId = ?1 and " + OWNED_SERIES, Sort.descending("ordinal"), seriesId, ownerId)
                .firstResultOptional()
                .map(entity -> entity.ordinal)
                .orElse(0);
    }

    @Override
    @Transactional
    public boolean existsByOwner(UUID ownerId) {
        return posts.find("seriesId in (select s.id from SeriesEntity s where s.ownerUserId = ?1)", ownerId)
                .firstResultOptional()
                .isPresent();
    }

    private static Post toDomain(PostEntity entity) {
        return new Post(entity.id, entity.seriesId, entity.ordinal, entity.slug, entity.title, entity.plannedDate);
    }
}
