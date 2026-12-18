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

    private final PanachePostRepository posts;

    PostRepositoryAdapter(PanachePostRepository posts) {
        this.posts = posts;
    }

    @Override
    @Transactional
    public Post save(Post post) {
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
    public Optional<Post> findById(UUID id) {
        return posts.findByIdOptional(id).map(PostRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<Post> findBySeries(UUID seriesId, PageRequest page) {
        return posts.find("seriesId", Sort.by("ordinal"), seriesId).page(Page.of(page.page(), page.size())).stream()
                .map(PostRepositoryAdapter::toDomain).toList();
    }

    @Override
    @Transactional
    public Optional<Post> findBySeriesAndOrdinal(UUID seriesId, int ordinal) {
        return posts.find("seriesId = ?1 and ordinal = ?2", seriesId, ordinal).firstResultOptional()
                .map(PostRepositoryAdapter::toDomain);
    }

    @Override
    @Transactional
    public List<Post> listAllBySeries(UUID seriesId) {
        return posts.find("seriesId", Sort.by("ordinal"), seriesId).stream()
                .map(PostRepositoryAdapter::toDomain)
                .toList();
    }

    private static Post toDomain(PostEntity entity) {
        return new Post(entity.id, entity.seriesId, entity.ordinal, entity.slug, entity.title, entity.plannedDate);
    }
}
