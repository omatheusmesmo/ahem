package dev.omatheusmesmo.ahem.application.content;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.DuplicateResourceException;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Series;

@ApplicationScoped
public class PostService {

    private final SeriesRepository seriesRepository;
    private final PostRepository postRepository;

    PostService(SeriesRepository seriesRepository, PostRepository postRepository) {
        this.seriesRepository = seriesRepository;
        this.postRepository = postRepository;
    }

    @Transactional
    public Post create(String seriesSlug, int ordinal, String slug, String title, LocalDate plannedDate) {
        Series series = seriesRepository.findBySlug(seriesSlug)
                .orElseThrow(() -> new ResourceNotFoundException("There is no series " + seriesSlug));
        if (postRepository.findBySeriesAndOrdinal(series.id(), ordinal).isPresent()) {
            throw new DuplicateResourceException(
                    "Post ordinal " + ordinal + " already exists in series " + seriesSlug);
        }
        Post post = new Post(UUID.randomUUID(), series.id(), ordinal, slug, title, plannedDate);
        return postRepository.save(post);
    }

    public List<Post> listBySeries(String seriesSlug, PageRequest page) {
        Series series = seriesRepository.findBySlug(seriesSlug)
                .orElseThrow(() -> new ResourceNotFoundException("There is no series " + seriesSlug));
        return postRepository.findBySeries(series.id(), page);
    }
}
