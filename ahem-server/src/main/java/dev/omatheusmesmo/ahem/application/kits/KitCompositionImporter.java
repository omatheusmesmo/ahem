package dev.omatheusmesmo.ahem.application.kits;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;

import dev.omatheusmesmo.ahem.api.CompositionOutcomeResponse;
import dev.omatheusmesmo.ahem.api.KitCompositionFindingResponse;
import dev.omatheusmesmo.ahem.api.KitImportPublicationResult;
import dev.omatheusmesmo.ahem.api.KitImportSkippedResult;
import dev.omatheusmesmo.ahem.application.content.composition.CompositionApplyResult;
import dev.omatheusmesmo.ahem.application.content.composition.CompositionOutcome;
import dev.omatheusmesmo.ahem.application.content.composition.CompositionService;
import dev.omatheusmesmo.ahem.application.port.CompositionRepository;
import dev.omatheusmesmo.ahem.application.port.KitImportLinkRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.domain.Composition;
import dev.omatheusmesmo.ahem.domain.KitImportLink;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Publication;

/**
 * Saves and applies the composition of a kit post through {@link CompositionService}, so that an import
 * finds what every other interface finds. Targets with errors are reported, not thrown: the caller
 * refuses the whole import once every post was looked at.
 */
@ApplicationScoped
class KitCompositionImporter {

    private static final String LINK_PREFIX = "composition/";

    private final CompositionService compositions;
    private final CompositionRepository repository;
    private final PublicationRepository publications;
    private final KitImportLinkRepository kitLinks;

    KitCompositionImporter(CompositionService compositions, CompositionRepository repository,
            PublicationRepository publications, KitImportLinkRepository kitLinks) {
        this.compositions = compositions;
        this.repository = repository;
        this.publications = publications;
        this.kitLinks = kitLinks;
    }

    /**
     * @param networks the network of each account, also of those the composition no longer targets
     */
    void apply(UUID ownerId, UUID seriesId, String postKitFolder, Composition composition,
            Map<UUID, Network> networks, Report report) {
        boolean stored = repository.find(ownerId, composition.postId())
                .filter(current -> current.equals(composition.atRevision(current.revision())))
                .isPresent();
        if (!stored) {
            compositions.save(ownerId, composition, null);
        }
        CompositionApplyResult result = compositions.apply(ownerId, composition.postId(), true);
        Post post = new Post(ownerId, seriesId, composition.postId(), postKitFolder, networks);
        result.created().forEach(outcome -> report.created.add(link(post, outcome)));
        result.updated().forEach(outcome -> report.updated.add(link(post, outcome)));
        result.skipped().forEach(outcome -> report.skipped.add(skipped(post, outcome)));
        result.refused().forEach(outcome -> {
            report.skipped.add(skipped(post, outcome));
            report.refused.add(new CompositionOutcomeResponse(outcome.accountId(), outcome.publicationId(),
                    outcome.reason()));
        });
        result.findings().forEach(finding -> report.findings.add(new KitCompositionFindingResponse(postKitFolder,
                finding.severity().name(), finding.accountId(), finding.field(), finding.limit(), finding.found(),
                finding.excess(), finding.message())));
    }

    private KitImportPublicationResult link(Post post, CompositionOutcome outcome) {
        Publication publication = publications.findById(post.ownerId(), outcome.publicationId()).orElseThrow();
        saveLink(post, outcome);
        return new KitImportPublicationResult(publication.id(), post.kitFolder(), post.publicationFolder(outcome),
                publication.format().name(), publication.aiGenerated(),
                publication.madeForKids());
    }

    private KitImportSkippedResult skipped(Post post, CompositionOutcome outcome) {
        if (outcome.publicationId() != null) {
            saveLink(post, outcome);
        }
        return new KitImportSkippedResult(outcome.publicationId(), post.kitFolder(), post.publicationFolder(outcome),
                outcome.reason());
    }

    private void saveLink(Post post, CompositionOutcome outcome) {
        String folder = post.publicationFolder(outcome);
        if (kitLinks.find(post.ownerId(), post.seriesId(), post.kitFolder(), folder).isEmpty()) {
            kitLinks.save(post.ownerId(), new KitImportLink(UUID.randomUUID(), post.seriesId(), post.kitFolder(),
                    folder, post.id(), outcome.publicationId()));
        }
    }

    private record Post(UUID ownerId, UUID seriesId, UUID id, String kitFolder, Map<UUID, Network> networks) {

        String publicationFolder(CompositionOutcome outcome) {
            Network network = networks.get(outcome.accountId());
            String name = network == null ? outcome.accountId().toString() : network.name();
            return LINK_PREFIX + name.toLowerCase(Locale.ROOT);
        }
    }

    /** What the compositions of one import did. */
    static final class Report {

        final List<KitImportPublicationResult> created;
        final List<KitImportPublicationResult> updated;
        final List<KitImportSkippedResult> skipped;
        final List<KitCompositionFindingResponse> findings = new ArrayList<>();
        final List<CompositionOutcomeResponse> refused = new ArrayList<>();

        Report(List<KitImportPublicationResult> created, List<KitImportPublicationResult> updated,
                List<KitImportSkippedResult> skipped) {
            this.created = created;
            this.updated = updated;
            this.skipped = skipped;
        }
    }
}
