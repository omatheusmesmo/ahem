package dev.omatheusmesmo.ahem.application.kits;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.TransactionManager;
import jakarta.transaction.Transactional;

import org.jboss.logging.Logger;

import dev.omatheusmesmo.ahem.api.KitDescriptorRequest;
import dev.omatheusmesmo.ahem.api.KitImportPublicationResult;
import dev.omatheusmesmo.ahem.api.KitImportResponse;
import dev.omatheusmesmo.ahem.api.KitImportSkippedResult;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.content.CalendarPolicyMapper;
import dev.omatheusmesmo.ahem.application.content.CalendarService;
import dev.omatheusmesmo.ahem.application.content.PublicationValidator;
import dev.omatheusmesmo.ahem.application.content.SeriesService;
import dev.omatheusmesmo.ahem.application.limits.LimitsService;
import dev.omatheusmesmo.ahem.application.media.DiskReserve;
import dev.omatheusmesmo.ahem.application.media.MediaConfig;
import dev.omatheusmesmo.ahem.application.media.MediaService;
import dev.omatheusmesmo.ahem.application.network.x.XCostEstimator;
import dev.omatheusmesmo.ahem.application.port.KitImportLinkRepository;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.AudienceNotApplicableException;
import dev.omatheusmesmo.ahem.domain.CalendarEvaluationPolicy;
import dev.omatheusmesmo.ahem.domain.CalendarFinding;
import dev.omatheusmesmo.ahem.domain.Composition;
import dev.omatheusmesmo.ahem.domain.CompositionTarget;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.KitImportLink;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.MediaRole;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationItemMedia;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Series;
import dev.omatheusmesmo.ahem.domain.SocialAccount;
import dev.omatheusmesmo.ahem.kit.KitCompositionDescriptor;
import dev.omatheusmesmo.ahem.kit.KitCompositionTarget;
import dev.omatheusmesmo.ahem.kit.KitDescriptor;
import dev.omatheusmesmo.ahem.kit.KitItemDescriptor;
import dev.omatheusmesmo.ahem.kit.KitManifest;
import dev.omatheusmesmo.ahem.kit.KitMediaRef;
import dev.omatheusmesmo.ahem.kit.KitPostDescriptor;
import dev.omatheusmesmo.ahem.kit.KitProblem;
import dev.omatheusmesmo.ahem.kit.KitPublicationDescriptor;
import dev.omatheusmesmo.ahem.kit.KitScanResult;
import dev.omatheusmesmo.ahem.kit.KitScanner;
import dev.omatheusmesmo.ahem.kit.KitSeriesDescriptor;

@ApplicationScoped
public class KitImportService {

    private static final Logger LOG = Logger.getLogger(KitImportService.class);

    private final SeriesRepository seriesRepository;
    private final SeriesService seriesService;
    private final PostRepository posts;
    private final PublicationRepository publications;
    private final KitImportLinkRepository kitLinks;
    private final SocialAccountRepository accounts;
    private final MediaService media;
    private final DiskReserve reserve;
    private final MediaConfig mediaConfig;
    private final PublicationValidator publicationValidator;
    private final CalendarService calendarService;
    private final CalendarPolicyMapper calendarPolicy;
    private final KitsConfig kitsConfig;
    private final KitManifestReader manifestReader;
    private final KitCompositionImporter compositionImporter;
    private final Clock clock;
    private final TransactionManager transactionManager;
    private final LimitsService limits;
    private final XCostEstimator xCostEstimator;

    KitImportService(
            SeriesRepository seriesRepository,
            SeriesService seriesService,
            PostRepository posts,
            PublicationRepository publications,
            KitImportLinkRepository kitLinks,
            SocialAccountRepository accounts,
            MediaService media,
            DiskReserve reserve,
            MediaConfig mediaConfig,
            PublicationValidator publicationValidator,
            CalendarService calendarService,
            CalendarPolicyMapper calendarPolicy,
            KitsConfig kitsConfig,
            KitManifestReader manifestReader,
            KitCompositionImporter compositionImporter,
            Clock clock,
            TransactionManager transactionManager,
            LimitsService limits,
            XCostEstimator xCostEstimator) {
        this.limits = limits;
        this.xCostEstimator = xCostEstimator;
        this.seriesRepository = seriesRepository;
        this.seriesService = seriesService;
        this.posts = posts;
        this.publications = publications;
        this.kitLinks = kitLinks;
        this.accounts = accounts;
        this.media = media;
        this.reserve = reserve;
        this.mediaConfig = mediaConfig;
        this.publicationValidator = publicationValidator;
        this.calendarService = calendarService;
        this.calendarPolicy = calendarPolicy;
        this.kitsConfig = kitsConfig;
        this.manifestReader = manifestReader;
        this.compositionImporter = compositionImporter;
        this.clock = clock;
        this.transactionManager = transactionManager;
    }

    @Transactional
    public KitImportResponse importDescriptor(
            UUID ownerId,
            KitDescriptorRequest request,
            LocalDate startDate,
            boolean dryRun,
            Boolean importAiGenerated,
            Path mediaRoot) {
        KitDescriptor descriptor = KitDescriptors.fromRequest(request);
        return importInternal(ownerId, descriptor, startDate, dryRun, importAiGenerated, mediaRoot, List.of());
    }

    @Transactional
    public KitImportResponse importPath(UUID ownerId, String relativePath, LocalDate startDate, boolean dryRun,
            Boolean importAiGenerated)
            throws IOException {
        Path root = Path.of(kitsConfig.root()).toAbsolutePath().normalize();
        Path seriesRoot = KitPaths.resolveUnderRoot(root, relativePath);
        if (!Files.isDirectory(seriesRoot)) {
            throw new ResourceNotFoundException("No kit folder under the kits root at " + root.relativize(seriesRoot));
        }
        List<KitProblem> problems = new ArrayList<>();
        KitManifest manifest = manifestReader.readIfPresent(seriesRoot, problems);
        KitScanResult scan = KitScanner.scan(seriesRoot, manifest);
        KitDescriptor descriptor = scan.descriptor();
        List<KitProblem> combined = new ArrayList<>(problems);
        combined.addAll(scan.problems());
        if (!dryRun && (!problems.isEmpty() || !KitScanner.compositionsRead(manifest, scan))) {
            throw new DomainException("Nothing was imported: " + combined.stream()
                    .map(problem -> problem.path() + ": " + problem.message())
                    .collect(Collectors.joining("; ")));
        }
        return importInternal(ownerId, descriptor, startDate, dryRun, importAiGenerated, seriesRoot, combined);
    }

    private KitImportResponse importInternal(
            UUID ownerId,
            KitDescriptor descriptor,
            LocalDate startDate,
            boolean dryRun,
            Boolean importAiGenerated,
            Path mediaRoot,
            List<KitProblem> scanProblems) {
        if (startDate == null && descriptor.posts().stream().anyMatch(p -> p.plannedDate() == null)) {
            throw new DomainException("startDate is required when posts have no planned date in the manifest");
        }
        KitSeriesDescriptor seriesDescriptor = descriptor.series();
        Series series = seriesRepository.findBySlug(ownerId, seriesDescriptor.slug())
                .orElseGet(() -> seriesService.create(
                        ownerId,
                        seriesDescriptor.slug(),
                        seriesDescriptor.title(),
                        seriesDescriptor.timezone()));
        ZoneId zone = series.timezone();
        Map<Network, String> accountHandles = accountHandles(descriptor);
        CalendarEvaluationPolicy policy = calendarPolicy.evaluationPolicy();

        List<KitImportPublicationResult> created = new ArrayList<>();
        List<KitImportPublicationResult> updated = new ArrayList<>();
        List<KitImportSkippedResult> skipped = new ArrayList<>();

        KitCompositionImporter.Report report = new KitCompositionImporter.Report(created, updated, skipped);

        Instant now = clock.instant();
        try (DiskReserve.Claim claim = claimNewMedia(ownerId, descriptor, mediaRoot)) {
            KitMedia kitMedia = new KitMedia(mediaRoot, claim);
            for (KitPostDescriptor postDescriptor : descriptor.posts()) {
                LocalDate plannedDate = postDescriptor.plannedDate();
                if (plannedDate == null) {
                    plannedDate = startDate.plusDays(postDescriptor.ordinal() - 1L);
                }
                Post post = resolvePost(ownerId, series, postDescriptor, plannedDate, now);
                if (postDescriptor.composition() != null) {
                    if (!postDescriptor.publications().isEmpty()) {
                        throw new DomainException("Post " + postDescriptor.kitFolder()
                                + " has publications or a composition, not both");
                    }
                    Composition composition = composition(ownerId, post.id(), postDescriptor, seriesDescriptor,
                            importAiGenerated, zone, policy, plannedDate, accountHandles, kitMedia);
                    compositionImporter.apply(ownerId, series.id(), postDescriptor.kitFolder(), composition,
                            accountNetworks(ownerId), report);
                }
                for (KitPublicationDescriptor publicationDescriptor : postDescriptor.publications()) {
                    PublicationFormat format = PublicationFormat.valueOf(publicationDescriptor.format().name());
                    SocialAccount account = resolveAccount(ownerId, format.network(), accountHandles);
                    Optional<KitImportLink> existingLink = kitLinks.find(
                            ownerId,
                            series.id(),
                            postDescriptor.kitFolder(),
                            publicationDescriptor.kitFolder());
                    if (existingLink.isPresent()) {
                        Publication existing = publications.findById(ownerId, existingLink.get().publicationId()).orElseThrow();
                        if (existing.status() != PublicationStatus.DRAFT && existing.status() != PublicationStatus.SCHEDULED) {
                            skipped.add(new KitImportSkippedResult(
                                    existing.id(),
                                    postDescriptor.kitFolder(),
                                    publicationDescriptor.kitFolder(),
                                    "Publication is " + existing.status() + " and was not changed"));
                            continue;
                        }
                        Publication refreshed = applyPublication(
                                existing,
                                account.id(),
                                format,
                                publicationDescriptor,
                                postDescriptor,
                                seriesDescriptor,
                                importAiGenerated,
                                zone,
                                policy,
                                plannedDate,
                                kitMedia,
                                now);
                        limits.requireRoomForPublication(existing, refreshed);
                        publications.save(refreshed);
                        updated.add(result(postDescriptor, publicationDescriptor, refreshed));
                        continue;
                    }
                    Publication draft = newPublication(
                            ownerId,
                            post.id(),
                            account.id(),
                            format,
                            publicationDescriptor,
                            postDescriptor,
                            seriesDescriptor,
                            importAiGenerated,
                            zone,
                            policy,
                            plannedDate,
                            kitMedia,
                            now);
                    limits.requireRoomForPublication(null, draft);
                    Publication saved = publications.save(draft);
                    kitLinks.save(ownerId, new KitImportLink(
                            UUID.randomUUID(),
                            series.id(),
                            postDescriptor.kitFolder(),
                            publicationDescriptor.kitFolder(),
                            post.id(),
                            saved.id()));
                    created.add(result(postDescriptor, publicationDescriptor, saved));
                }
            }
        }

        List<CalendarFinding> findings = calendarService.validate(ownerId, series.slug(), null, null);
        if (dryRun) {
            markRollback();
        } else if (!report.refused.isEmpty()) {
            throw new KitCompositionRefusedException(report.findings, report.refused);
        }
        return KitDescriptors.toResponse(created, updated, skipped, scanProblems, findings, report.findings);
    }

    private Composition composition(
            UUID ownerId,
            UUID postId,
            KitPostDescriptor postDescriptor,
            KitSeriesDescriptor seriesDescriptor,
            Boolean importAiGenerated,
            ZoneId zone,
            CalendarEvaluationPolicy policy,
            LocalDate plannedDate,
            Map<Network, String> accountHandles,
            KitMedia kitMedia) {
        KitCompositionDescriptor descriptor = postDescriptor.composition();
        List<CompositionTarget> targets = new ArrayList<>();
        for (KitCompositionTarget target : descriptor.targets()) {
            Network network = networkFromKey(target.network());
            if (network == null) {
                throw new DomainException("Unknown composition network: " + target.network());
            }
            SocialAccount account = target.account() == null ? resolveAccount(ownerId, network, accountHandles)
                    : resolveAccount(ownerId, network, Map.of(network, target.account()), true);
            targets.add(new CompositionTarget(
                    account.id(),
                    format(target.format()),
                    scheduleInstant(target.at(), network, plannedDate, zone, policy),
                    Boolean.TRUE.equals(target.single()),
                    target.madeForKids(),
                    target.title(),
                    target.text(),
                    target.media() == null ? null : mediaIds(ownerId, target.media(), kitMedia),
                    null));
        }
        boolean aiGenerated = resolveAiGenerated(seriesDescriptor, postDescriptor, null, importAiGenerated);
        return new Composition(postId, descriptor.title(), descriptor.text(), aiGenerated,
                mediaIds(ownerId, descriptor.media(), kitMedia), targets, null);
    }

    private List<UUID> mediaIds(UUID ownerId, List<KitMediaRef> refs, KitMedia kitMedia) {
        return refs.stream().map(ref -> resolveMedia(ownerId, ref, kitMedia)).toList();
    }

    private static PublicationFormat format(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return PublicationFormat.valueOf(raw.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new DomainException("Invalid format: " + raw);
        }
    }

    private Map<UUID, Network> accountNetworks(UUID ownerId) {
        Map<UUID, Network> networks = new HashMap<>();
        for (Network network : Network.values()) {
            accounts.listActiveByNetwork(ownerId, network).forEach(account -> networks.put(account.id(), network));
        }
        return networks;
    }

    private Post resolvePost(UUID ownerId, Series series, KitPostDescriptor descriptor, LocalDate plannedDate, Instant now) {
        Optional<UUID> linked = kitLinks.findPostIdByKitFolder(ownerId, series.id(), descriptor.kitFolder());
        if (linked.isPresent()) {
            return posts.findById(ownerId, linked.get()).orElseThrow();
        }
        if (posts.findBySeriesAndOrdinal(ownerId, series.id(), descriptor.ordinal()).isPresent()) {
            throw new DomainException(
                    "Post ordinal " + descriptor.ordinal() + " already exists in series " + series.slug());
        }
        Post post = new Post(
                UUID.randomUUID(),
                series.id(),
                descriptor.ordinal(),
                descriptor.slug(),
                descriptor.title(),
                plannedDate);
        series.requireOwnedBy(ownerId);
        return posts.save(ownerId, post);
    }

    private Publication newPublication(
            UUID ownerId,
            UUID postId,
            UUID accountId,
            PublicationFormat format,
            KitPublicationDescriptor publicationDescriptor,
            KitPostDescriptor postDescriptor,
            KitSeriesDescriptor seriesDescriptor,
            Boolean importAiGenerated,
            ZoneId zone,
            CalendarEvaluationPolicy policy,
            LocalDate plannedDate,
            KitMedia kitMedia,
            Instant now) {
        List<PublicationItem> items = toItems(ownerId, publicationDescriptor, kitMedia);
        boolean aiGenerated = resolveAiGenerated(seriesDescriptor, postDescriptor, publicationDescriptor, importAiGenerated);
        publicationValidator.validateContent(ownerId, accountId, format, items);
        Publication draft = Publication.draft(
                UUID.randomUUID(),
                ownerId,
                postId,
                accountId,
                format,
                aiGenerated,
                items,
                now);
        draft = declaringAudience(draft, publicationDescriptor, now);
        Instant scheduledAt = scheduleInstant(publicationDescriptor, format, plannedDate, zone, policy);
        if (scheduledAt != null) {
            draft = draft.scheduledFor(scheduledAt, now).transitionTo(PublicationStatus.SCHEDULED, now);
        }
        return xCostEstimator.priced(draft, now);
    }

    private Publication applyPublication(
            Publication existing,
            UUID accountId,
            PublicationFormat format,
            KitPublicationDescriptor publicationDescriptor,
            KitPostDescriptor postDescriptor,
            KitSeriesDescriptor seriesDescriptor,
            Boolean importAiGenerated,
            ZoneId zone,
            CalendarEvaluationPolicy policy,
            LocalDate plannedDate,
            KitMedia kitMedia,
            Instant now) {
        List<PublicationItem> items = toItems(existing.ownerId(), publicationDescriptor, kitMedia);
        boolean aiGenerated = resolveAiGenerated(seriesDescriptor, postDescriptor, publicationDescriptor, importAiGenerated);
        publicationValidator.validateContent(existing.ownerId(), accountId, format, items);
        Instant scheduledAt = scheduleInstant(publicationDescriptor, format, plannedDate, zone, policy);
        Publication updated = declaringAudience(
                existing.withItems(items, now).withAiGenerated(aiGenerated, now), publicationDescriptor, now);
        if (scheduledAt != null) {
            updated = updated.scheduledFor(scheduledAt, now);
            if (updated.status() == PublicationStatus.DRAFT) {
                updated = updated.transitionTo(PublicationStatus.SCHEDULED, now);
            }
        }
        return xCostEstimator.priced(updated, now);
    }

    /** A kit that says nothing keeps the value that the publication already has. */
    private static Publication declaringAudience(
            Publication publication,
            KitPublicationDescriptor descriptor,
            Instant now) {
        if (descriptor.madeForKids() == null) {
            return publication;
        }
        try {
            return publication.withMadeForKids(descriptor.madeForKids(), now);
        } catch (AudienceNotApplicableException refused) {
            throw refused.at(descriptor.kitFolder());
        }
    }

    private List<PublicationItem> toItems(UUID ownerId, KitPublicationDescriptor publicationDescriptor, KitMedia kitMedia) {
        List<PublicationItem> items = new ArrayList<>();
        for (KitItemDescriptor itemDescriptor : publicationDescriptor.items()) {
            List<PublicationItemMedia> mediaRefs = new ArrayList<>();
            int mediaPosition = 0;
            for (KitMediaRef ref : itemDescriptor.media()) {
                UUID mediaId = resolveMedia(ownerId, ref, kitMedia);
                MediaRole role = ref.fileName() != null
                        && ref.fileName().toLowerCase(Locale.ROOT).startsWith("thumbnail.")
                                ? MediaRole.THUMBNAIL
                                : MediaRole.PRIMARY;
                mediaRefs.add(new PublicationItemMedia(mediaId, mediaPosition++, role, ref.altText()));
            }
            items.add(new PublicationItem(
                    UUID.randomUUID(),
                    itemDescriptor.position(),
                    itemDescriptor.title(),
                    itemDescriptor.text(),
                    mediaRefs,
                    itemDescriptor.altText()));
        }
        return items;
    }

    private UUID resolveMedia(UUID ownerId, KitMediaRef ref, KitMedia kitMedia) {
        return media.findBySha256(ownerId, ref.sha256())
                .orElseGet(() -> ingestMedia(ownerId, ref, kitMedia))
                .id();
    }

    private MediaAsset ingestMedia(UUID ownerId, KitMediaRef ref, KitMedia kitMedia) {
        if (kitMedia.root() == null) {
            throw new DomainException("Media sha256 " + ref.sha256() + " is not uploaded yet");
        }
        Path file = kitFile(kitMedia.root(), ref)
                .orElseThrow(() -> new DomainException("Media file is missing in the kit: " + ref.relativePath()));
        try (InputStream content = Files.newInputStream(file)) {
            return media.upload(ownerId, content, ref.fileName(), kitMedia.claim()).asset();
        } catch (IOException failure) {
            LOG.warnf(failure, "Could not read kit media %s", ref.relativePath());
            throw new DomainException("Could not read kit media " + ref.relativePath());
        }
    }

    /**
     * Claims the space for every file the kit adds before the first one is written, so that a kit that does not fit
     * is refused without leaving files behind.
     */
    private DiskReserve.Claim claimNewMedia(UUID ownerId, KitDescriptor descriptor, Path mediaRoot) {
        if (mediaRoot == null) {
            return reserve.exempt();
        }
        Set<String> seen = new HashSet<>();
        long bytes = descriptor.posts().stream()
                .flatMap(KitImportService::referencedMedia)
                .filter(ref -> seen.add(ref.sha256()) && media.findBySha256(ownerId, ref.sha256()).isEmpty())
                .mapToLong(ref -> kitFile(mediaRoot, ref).map(KitImportService::sizeOf).orElse(0L))
                .sum();
        return bytes == 0 ? reserve.exempt() : reserve.claim(Path.of(mediaConfig.root()), bytes);
    }

    private static Stream<KitMediaRef> referencedMedia(KitPostDescriptor post) {
        Stream<KitMediaRef> published = post.publications().stream()
                .flatMap(publication -> publication.items().stream())
                .flatMap(item -> item.media().stream());
        KitCompositionDescriptor composition = post.composition();
        if (composition == null) {
            return published;
        }
        Stream<KitMediaRef> overridden = composition.targets().stream()
                .filter(target -> target.media() != null)
                .flatMap(target -> target.media().stream());
        return Stream.concat(published, Stream.concat(composition.media().stream(), overridden));
    }

    private static Optional<Path> kitFile(Path mediaRoot, KitMediaRef ref) {
        Path normalizedRoot = mediaRoot.toAbsolutePath().normalize();
        Path file = normalizedRoot.resolve(ref.relativePath().replace('\\', '/')).normalize();
        return file.startsWith(normalizedRoot) && Files.isRegularFile(file) ? Optional.of(file) : Optional.empty();
    }

    private static long sizeOf(Path file) {
        try {
            return Files.size(file);
        } catch (IOException failure) {
            throw new DomainException("Could not read kit media " + file.getFileName() + ": " + failure.getMessage());
        }
    }

    private static Instant scheduleInstant(
            KitPublicationDescriptor publicationDescriptor,
            PublicationFormat format,
            LocalDate plannedDate,
            ZoneId zone,
            CalendarEvaluationPolicy policy) {
        return scheduleInstant(publicationDescriptor.scheduledTime(), format.network(), plannedDate, zone, policy);
    }

    private static Instant scheduleInstant(
            LocalTime at,
            Network network,
            LocalDate plannedDate,
            ZoneId zone,
            CalendarEvaluationPolicy policy) {
        if (plannedDate == null) {
            return null;
        }
        LocalTime time = at;
        if (time == null) {
            time = policy.defaultSlots().get(network);
        }
        if (time == null) {
            return null;
        }
        return ZonedDateTime.of(plannedDate, time, zone).toInstant();
    }

    private static boolean resolveAiGenerated(
            KitSeriesDescriptor series,
            KitPostDescriptor post,
            KitPublicationDescriptor publication,
            Boolean importDefault) {
        if (publication != null && publication.aiGenerated() != null) {
            return publication.aiGenerated();
        }
        if (post.aiGenerated() != null) {
            return post.aiGenerated();
        }
        if (series.aiGenerated() != null) {
            return series.aiGenerated();
        }
        return Boolean.TRUE.equals(importDefault);
    }

    private SocialAccount resolveAccount(UUID ownerId, Network network, Map<Network, String> accountHandles) {
        return resolveAccount(ownerId, network, accountHandles, false);
    }

    private SocialAccount resolveAccount(UUID ownerId, Network network, Map<Network, String> accountHandles,
            boolean named) {
        List<SocialAccount> active = accounts.listActiveByNetwork(ownerId, network);
        if (active.isEmpty()) {
            throw new DomainException("No active " + network + " account is connected");
        }
        if (!named && active.size() == 1) {
            return active.getFirst();
        }
        String wanted = accountHandles.get(network);
        if (wanted == null || wanted.isBlank()) {
            throw new DomainException("Multiple " + network + " accounts are connected; the manifest must name one");
        }
        String normalized = normalizeHandle(wanted);
        return active.stream()
                .filter(account -> normalizeHandle(account.handle()).equals(normalized)
                        || normalizeHandle(account.externalId()).equals(normalized))
                .findFirst()
                .orElseThrow(() -> new DomainException("No active " + network + " account matches " + wanted));
    }

    private static Map<Network, String> accountHandles(KitDescriptor descriptor) {
        Map<Network, String> handles = new HashMap<>();
        for (var binding : descriptor.accounts()) {
            Network network = networkFromKey(binding.network());
            if (network != null) {
                handles.put(network, binding.handle());
            }
        }
        return handles;
    }

    private static Network networkFromKey(String key) {
        if (key == null) {
            return null;
        }
        return switch (key.toLowerCase(Locale.ROOT)) {
            case "linkedin" -> Network.LINKEDIN;
            case "x", "twitter" -> Network.X;
            case "instagram" -> Network.INSTAGRAM;
            case "youtube" -> Network.YOUTUBE;
            default -> null;
        };
    }

    private static String normalizeHandle(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.strip().toLowerCase(Locale.ROOT);
        return trimmed.startsWith("@") ? trimmed.substring(1) : trimmed;
    }

    private static KitImportPublicationResult result(
            KitPostDescriptor post,
            KitPublicationDescriptor publication,
            Publication saved) {
        return new KitImportPublicationResult(
                saved.id(),
                post.kitFolder(),
                publication.kitFolder(),
                publication.format().name(),
                saved.aiGenerated(),
                saved.madeForKids());
    }

    private void markRollback() {
        try {
            transactionManager.setRollbackOnly();
        } catch (Exception failure) {
            LOG.error("Dry run could not roll back", failure);
            throw new DomainException("Dry run could not roll back");
        }
    }

    private record KitMedia(Path root, DiskReserve.Claim claim) {
    }
}
