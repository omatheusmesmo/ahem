package dev.omatheusmesmo.ahem.application.content.composition;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PreconditionFailedException;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.content.PublicationValidator;
import dev.omatheusmesmo.ahem.application.network.x.XCostEstimator;
import dev.omatheusmesmo.ahem.application.port.CompositionRepository;
import dev.omatheusmesmo.ahem.application.port.MediaAssetRepository;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.AccountStatus;
import dev.omatheusmesmo.ahem.domain.Composition;
import dev.omatheusmesmo.ahem.domain.CompositionFinding;
import dev.omatheusmesmo.ahem.domain.CompositionTarget;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * The one way every interface composes a post: save, preview and apply. Applying only ever writes drafts.
 * It never schedules or approves them, so a time given to a target is not published until a person
 * schedules and approves the draft.
 */
@ApplicationScoped
public class CompositionService {

    private final CompositionRepository compositions;
    private final PostRepository posts;
    private final PublicationRepository publications;
    private final SocialAccountRepository accounts;
    private final MediaAssetRepository mediaAssets;
    private final PublicationValidator validator;
    private final XCostEstimator xCostEstimator;
    private final SlideDocuments slideDocuments;
    private final Clock clock;

    CompositionService(CompositionRepository compositions, PostRepository posts, PublicationRepository publications,
            SocialAccountRepository accounts, MediaAssetRepository mediaAssets, PublicationValidator validator,
            XCostEstimator xCostEstimator, SlideDocuments slideDocuments, Clock clock) {
        this.compositions = compositions;
        this.posts = posts;
        this.publications = publications;
        this.accounts = accounts;
        this.mediaAssets = mediaAssets;
        this.validator = validator;
        this.xCostEstimator = xCostEstimator;
        this.slideDocuments = slideDocuments;
        this.clock = clock;
    }

    public Composition get(UUID ownerId, UUID postId) {
        requirePost(ownerId, postId);
        return compositions.find(ownerId, postId).orElseThrow(() -> noComposition(postId));
    }

    /**
     * Stores the composition, whatever its findings: they only matter when it is applied.
     *
     * @param expectedRevision the revision the caller read, or {@code null} to overwrite
     */
    @Transactional
    public Composition save(UUID ownerId, Composition composition, Long expectedRevision) {
        requirePost(ownerId, composition.postId());
        references(ownerId, composition);
        Long stored = compositions.findForUpdate(ownerId, composition.postId())
                .map(Composition::revision)
                .orElse(null);
        if (expectedRevision != null && !expectedRevision.equals(stored)) {
            throw new PreconditionFailedException("The composition of post " + composition.postId()
                    + " is at revision " + stored + ", expected " + expectedRevision);
        }
        Composition next = stored == null ? composition : composition.atRevision(stored);
        return compositions.save(ownerId, next, clock.instant());
    }

    /**
     * Writes nothing.
     *
     * @param unsaved the composition to look at, or {@code null} for the stored one
     */
    public CompositionPlan preview(UUID ownerId, UUID postId, Composition unsaved) {
        Post post = requirePost(ownerId, postId);
        Composition composition = unsaved != null ? unsaved
                : compositions.find(ownerId, postId).orElseThrow(() -> noComposition(postId));
        Map<UUID, Publication> composed = composed(ownerId, postId);
        CompositionPlan plan = plan(ownerId, post, composition, composed);
        List<CompositionFinding> findings = new ArrayList<>(plan.findings());
        for (CompositionTarget target : composition.targets()) {
            Publication existing = composed.get(target.accountId());
            if (existing != null && locked(existing) != null) {
                findings.add(CompositionFinding.info(target.accountId(), "publication", "Publication "
                        + existing.id() + " is " + locked(existing) + " and applying leaves it as it is."));
            }
        }
        return new CompositionPlan(plan.publications(), findings);
    }

    /**
     * Creates the missing drafts and updates those that are still drafts and were not edited directly.
     * Applying twice changes nothing the second time. Documents are built from image slides here, only for
     * the drafts that are written and only when nothing else stops the composition from being applied.
     *
     * @throws CompositionRefusedException when a target has an error and {@code onlyValid} is not set
     */
    @Transactional
    public CompositionApplyResult apply(UUID ownerId, UUID postId, boolean onlyValid) {
        Post post = requirePost(ownerId, postId);
        Composition composition = compositions.findForUpdate(ownerId, postId)
                .orElseThrow(() -> noComposition(postId));
        Map<UUID, Publication> composed = composed(ownerId, postId);
        CompositionPlan plan = plan(ownerId, post, composition, composed);

        List<CompositionPlan.Planned> toCreate = new ArrayList<>();
        List<CompositionPlan.Planned> toUpdate = new ArrayList<>();
        List<CompositionOutcome> skipped = new ArrayList<>();
        List<CompositionOutcome> refused = new ArrayList<>();
        List<CompositionFinding> findings = new ArrayList<>(plan.findings());
        boolean stopped = !onlyValid && plan.publications().stream().anyMatch(planned -> plan
                .blocked(planned.accountId())
                && (composed.get(planned.accountId()) == null || locked(composed.get(planned.accountId())) == null));
        for (CompositionPlan.Planned planned : plan.publications()) {
            Publication existing = composed.get(planned.accountId());
            String locked = existing == null ? null : locked(existing);
            if (locked != null) {
                skipped.add(new CompositionOutcome(planned.accountId(), existing.id(), locked));
            } else if (plan.blocked(planned.accountId())) {
                refused.add(new CompositionOutcome(planned.accountId(), existing == null ? null : existing.id(),
                        "error"));
            } else if (!stopped) {
                CompositionPlan.Planned complete = withDocument(ownerId, planned, findings);
                if (complete == null) {
                    refused.add(new CompositionOutcome(planned.accountId(), existing == null ? null : existing.id(),
                            "error"));
                } else if (existing == null) {
                    toCreate.add(complete);
                } else if (unchanged(existing, complete, composition.aiGenerated())) {
                    skipped.add(new CompositionOutcome(planned.accountId(), existing.id(), "unchanged"));
                } else {
                    toUpdate.add(complete);
                }
            }
        }
        composed.values().stream()
                .filter(publication -> publication.status() != PublicationStatus.CANCELLED)
                .filter(publication -> composition.targets().stream()
                        .noneMatch(target -> target.accountId().equals(publication.accountId())))
                .forEach(publication -> skipped.add(
                        new CompositionOutcome(publication.accountId(), publication.id(), "target removed")));
        if (!onlyValid && !refused.isEmpty()) {
            throw new CompositionRefusedException(findings, refused);
        }

        Instant now = clock.instant();
        List<CompositionOutcome> created = new ArrayList<>();
        for (CompositionPlan.Planned planned : toCreate) {
            Publication draft = draft(ownerId, composition, planned, now);
            created.add(new CompositionOutcome(planned.accountId(), publications.save(draft).id(), null));
        }
        List<CompositionOutcome> updated = new ArrayList<>();
        for (CompositionPlan.Planned planned : toUpdate) {
            Publication existing = composed.get(planned.accountId());
            List<PublicationItem> items = withIds(planned.items(), existing.items());
            Publication recomposed = existing.recomposed(planned.format(), items, planned.scheduledAt(),
                    composition.aiGenerated(), planned.madeForKids(), composition.revision(), now);
            updated.add(new CompositionOutcome(planned.accountId(),
                    publications.save(withCost(recomposed, now)).id(), null));
        }
        return new CompositionApplyResult(List.copyOf(created), List.copyOf(updated), List.copyOf(skipped),
                List.copyOf(refused), List.copyOf(findings));
    }

    /**
     * @return the planned publication with its document attached, unchanged when it needs none, or
     *         {@code null} when the document cannot be built, with the reason added to the findings
     */
    private CompositionPlan.Planned withDocument(UUID ownerId, CompositionPlan.Planned planned,
            List<CompositionFinding> findings) {
        if (planned.slides().isEmpty()) {
            return planned;
        }
        try {
            MediaAsset document = slideDocuments.build(ownerId, assets(ownerId, planned.slides()));
            PublicationItem item = planned.items().getFirst();
            List<PublicationItem> items = List.of(new PublicationItem(item.id(), item.position(), item.title(),
                    item.text(), List.of(new PublicationItemMedia(document.id(), 0, MediaRole.PRIMARY))));
            validator.validateContent(ownerId, planned.format(), items);
            return planned.withItems(items);
        } catch (DomainException rejected) {
            findings.add(CompositionFinding.error(planned.accountId(), "media", rejected.getMessage()));
            return null;
        }
    }

    private List<MediaAsset> assets(UUID ownerId, List<UUID> ids) {
        return ids.stream()
                .map(id -> mediaAssets.findById(ownerId, id)
                        .orElseThrow(() -> new ResourceNotFoundException("There is no media asset " + id)))
                .toList();
    }

    private Publication draft(UUID ownerId, Composition composition, CompositionPlan.Planned planned, Instant now) {
        Publication draft = Publication.draft(UUID.randomUUID(), ownerId, composition.postId(), planned.accountId(),
                planned.format(), composition.aiGenerated(), withIds(planned.items(), List.of()), now);
        if (planned.madeForKids() != null) {
            draft = draft.withMadeForKids(planned.madeForKids(), now);
        }
        if (planned.scheduledAt() != null) {
            draft = draft.scheduledFor(planned.scheduledAt(), now);
        }
        return withCost(draft.composedAt(composition.revision()), now);
    }

    private Publication withCost(Publication publication, Instant now) {
        if (publication.network() != Network.X) {
            return publication;
        }
        BigDecimal cost = xCostEstimator.estimateThread(publication.items());
        return publication.withEstimatedCost(cost, now);
    }

    private static List<PublicationItem> withIds(List<PublicationItem> planned, List<PublicationItem> existing) {
        Map<Integer, UUID> ids = existing.stream()
                .collect(Collectors.toMap(PublicationItem::position, PublicationItem::id));
        return planned.stream()
                .map(item -> withId(item, ids.getOrDefault(item.position(), UUID.randomUUID())))
                .toList();
    }

    private static PublicationItem withId(PublicationItem item, UUID id) {
        return new PublicationItem(id, item.position(), item.title(), item.text(), item.media(), item.altText());
    }

    private static boolean unchanged(Publication existing, CompositionPlan.Planned planned, boolean aiGenerated) {
        UUID ignored = new UUID(0, 0);
        return existing.format() == planned.format()
                && existing.aiGenerated() == aiGenerated
                && Objects.equals(existing.madeForKids(), planned.madeForKids())
                && Objects.equals(existing.scheduledAt(), planned.scheduledAt())
                && existing.items().stream().map(item -> withId(item, ignored)).toList()
                        .equals(planned.items().stream().map(item -> withId(item, ignored)).toList());
    }

    /** Why applying leaves this publication alone, or {@code null} when it may be updated. */
    private static String locked(Publication publication) {
        if (publication.status() != PublicationStatus.DRAFT) {
            return publication.status().name().toLowerCase(Locale.ROOT);
        }
        return publication.customized() ? "customized" : null;
    }

    private Map<UUID, Publication> composed(UUID ownerId, UUID postId) {
        return publications.findComposedByPost(ownerId, postId).stream()
                .collect(Collectors.toMap(Publication::accountId, publication -> publication));
    }

    private CompositionPlan plan(UUID ownerId, Post post, Composition composition, Map<UUID, Publication> composed) {
        References references = references(ownerId, composition);
        Map<UUID, Network> networks = references.accounts().values().stream()
                .collect(Collectors.toMap(SocialAccount::id, SocialAccount::network));
        CompositionPlan plan = CompositionEngine.plan(composition, post.title(), networks, references.assets());
        List<CompositionFinding> findings = new ArrayList<>(plan.findings());
        Instant now = clock.instant();
        for (CompositionPlan.Planned planned : plan.publications()) {
            SocialAccount account = references.accounts().get(planned.accountId());
            if (account.status() != AccountStatus.ACTIVE) {
                findings.add(CompositionFinding.warning(account.id(), "account", "The account " + account.handle()
                        + " is " + account.status() + ": reconnect it before the publication is due."));
            }
            sameNetworkElsewhere(account, composition, composed, findings);
            Publication existing = composed.get(planned.accountId());
            boolean writable = existing == null || locked(existing) == null;
            if (writable && planned.scheduledAt() != null && !planned.scheduledAt().isAfter(now)
                    && (existing == null || !planned.scheduledAt().equals(existing.scheduledAt()))) {
                findings.add(CompositionFinding.error(planned.accountId(), "scheduledAt",
                        "Scheduled time must be in the future, got " + planned.scheduledAt() + "."));
            }
            boolean valid = planned.format() != null
                    && !new CompositionPlan(List.of(), findings).blocked(planned.accountId());
            if (!planned.slides().isEmpty()) {
                findings.addAll(slideDocuments.check(account.id(),
                        planned.slides().stream().map(references.assets()::get).toList()));
            } else if (valid) {
                try {
                    validator.validateContent(ownerId, planned.format(), planned.items());
                } catch (DomainException rejected) {
                    findings.add(CompositionFinding.error(planned.accountId(), "publication", rejected.getMessage()));
                }
            }
        }
        return new CompositionPlan(plan.publications(), findings);
    }

    private static void sameNetworkElsewhere(SocialAccount account, Composition composition,
            Map<UUID, Publication> composed, List<CompositionFinding> findings) {
        composed.values().stream()
                .filter(publication -> publication.network() == account.network()
                        && publication.status() != PublicationStatus.CANCELLED
                        && !publication.accountId().equals(account.id()))
                .filter(publication -> composition.targets().stream()
                        .noneMatch(target -> target.accountId().equals(publication.accountId())))
                .findFirst()
                .ifPresent(publication -> findings.add(CompositionFinding.error(account.id(), "account",
                        "Publication " + publication.id() + " already carries this post on another "
                                + account.network() + " account. The same content through two accounts counts as"
                                + " duplicate posting: cancel it first.")));
    }

    private References references(UUID ownerId, Composition composition) {
        Map<UUID, SocialAccount> targetAccounts = new HashMap<>();
        for (CompositionTarget target : composition.targets()) {
            targetAccounts.put(target.accountId(), accounts.findById(ownerId, target.accountId())
                    .orElseThrow(() -> new ResourceNotFoundException(
                            "There is no social account " + target.accountId())));
        }
        Map<UUID, MediaAsset> assets = new HashMap<>();
        mediaIds(composition).distinct().forEach(id -> assets.put(id, mediaAssets.findById(ownerId, id)
                .orElseThrow(() -> new ResourceNotFoundException("There is no media asset " + id))));
        return new References(targetAccounts, assets);
    }

    private static Stream<UUID> mediaIds(Composition composition) {
        Stream<UUID> overridden = composition.targets().stream()
                .flatMap(target -> Stream.concat(
                        target.media() == null ? Stream.empty() : target.media().stream(),
                        target.items() == null ? Stream.empty()
                                : target.items().stream()
                                        .flatMap(item -> item.media().stream())
                                        .map(attachment -> attachment.mediaAssetId())));
        return Stream.concat(composition.media().stream(), overridden);
    }

    private Post requirePost(UUID ownerId, UUID postId) {
        return posts.findById(ownerId, postId)
                .orElseThrow(() -> new ResourceNotFoundException("There is no post " + postId));
    }

    private static ResourceNotFoundException noComposition(UUID postId) {
        return new ResourceNotFoundException("Post " + postId + " has no composition");
    }

    private record References(Map<UUID, SocialAccount> accounts, Map<UUID, MediaAsset> assets) {
    }
}
