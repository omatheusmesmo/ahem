package dev.omatheusmesmo.ahem.application.web;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

import dev.omatheusmesmo.ahem.api.CompositionOverride;
import dev.omatheusmesmo.ahem.api.CompositionRequest;
import dev.omatheusmesmo.ahem.api.CompositionTargetRequest;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.PreconditionFailedException;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.content.FormatLimits;
import dev.omatheusmesmo.ahem.application.content.TextUnit;
import dev.omatheusmesmo.ahem.application.content.composition.CompositionApplyResult;
import dev.omatheusmesmo.ahem.application.content.composition.CompositionOutcome;
import dev.omatheusmesmo.ahem.application.content.composition.CompositionPlan;
import dev.omatheusmesmo.ahem.application.content.composition.CompositionService;
import dev.omatheusmesmo.ahem.application.media.MediaService;
import dev.omatheusmesmo.ahem.application.port.CompositionRepository;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.application.port.SocialAccountRepository;
import dev.omatheusmesmo.ahem.domain.Composition;
import dev.omatheusmesmo.ahem.domain.CompositionFinding;
import dev.omatheusmesmo.ahem.domain.CompositionTarget;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.FindingSeverity;
import dev.omatheusmesmo.ahem.domain.MediaAsset;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.Series;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

/**
 * The composer page of the web UI. It reads and writes through {@link CompositionService} and counts with
 * {@link FormatLimits}, so it has no rule of its own about any network.
 */
@ApplicationScoped
public class ComposeUiService {

    private static final int ACCOUNT_PAGE_SIZE = PageRequest.MAX_SIZE;
    private static final int LIBRARY_PAGE_SIZE = 20;
    private static final int POST_PAGE_SIZE = 50;
    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");
    private static final int LOCAL_MAX_LENGTH = "yyyy-MM-ddTHH:mm:ss".length();

    private final CompositionService compositions;
    private final CompositionRepository stored;
    private final PostRepository posts;
    private final SeriesRepository series;
    private final SocialAccountRepository accounts;
    private final MediaService media;
    private final Validator validator;

    ComposeUiService(CompositionService compositions, CompositionRepository stored, PostRepository posts,
            SeriesRepository series, SocialAccountRepository accounts, MediaService media, Validator validator) {
        this.compositions = compositions;
        this.stored = stored;
        this.posts = posts;
        this.series = series;
        this.accounts = accounts;
        this.media = media;
        this.validator = validator;
    }

    /** The form of the stored composition, or an empty one. */
    public ComposeDraft draft(UUID ownerId, UUID postId) {
        ZoneId zone = zoneOf(ownerId, requirePost(ownerId, postId));
        return stored.find(ownerId, postId)
                .map(composition -> toDraft(composition, zone))
                .orElseGet(() -> new ComposeDraft(null, "", "", false, List.of(), Map.of(), 0));
    }

    /**
     * Stores the form.
     *
     * @return the draft at its new revision
     * @throws PreconditionFailedException when the composition changed since the form was rendered
     */
    public ComposeDraft save(UUID ownerId, UUID postId, ComposeDraft draft) {
        Composition composition = compose(ownerId, postId, draft);
        if (draft.revision() == null && stored.find(ownerId, postId).isPresent()) {
            throw new PreconditionFailedException("The composition of post " + postId + " already exists");
        }
        return draft.atRevision(compositions.save(ownerId, composition, draft.revision()).revision());
    }

    /** Creates or updates the drafts of the stored composition. */
    public ComposePage.Result apply(UUID ownerId, UUID postId, boolean onlyValid) {
        CompositionApplyResult result = compositions.apply(ownerId, postId, onlyValid);
        return new ComposePage.Result(false, outcomes(ownerId, result.created()), outcomes(ownerId, result.updated()),
                outcomes(ownerId, result.skipped()), outcomes(ownerId, result.refused()));
    }

    public ComposePage.Result blocked(UUID ownerId, List<CompositionOutcome> refused) {
        return new ComposePage.Result(true, List.of(), List.of(), List.of(), outcomes(ownerId, refused));
    }

    /**
     * The page for a form, with the preview of what it holds. Writes nothing.
     *
     * @param problems why the last action did not happen
     * @param focus the button that keeps the keyboard focus, as sent by the form
     */
    public ComposePage page(UUID ownerId, UUID postId, ComposeDraft draft, List<ComposePage.Problem> problems,
            String focus) {
        Post post = requirePost(ownerId, postId);
        Series owningSeries = seriesOf(ownerId, post);
        List<ComposePage.Problem> shown = new ArrayList<>(problems);
        CompositionPlan plan = null;
        try {
            plan = compositions.preview(ownerId, postId, compose(ownerId, postId, draft));
        } catch (InvalidDraftException invalid) {
            invalid.problems().stream().filter(problem -> !shown.contains(problem)).forEach(shown::add);
        } catch (DomainException rejected) {
            ComposePage.Problem problem = new ComposePage.Problem("compose-errors", rejected.getMessage());
            if (!shown.contains(problem)) {
                shown.add(problem);
            }
        }
        Map<UUID, ComposePage.Media> files = new LinkedHashMap<>();
        ComposePage.MediaList base = mediaList(ownerId, "base", draft.media(), files, focus);
        List<ComposePage.Card> cards = new ArrayList<>();
        for (SocialAccount account : accountsFor(ownerId, draft)) {
            cards.add(card(ownerId, account, draft, plan, shown, files, focus));
        }
        return new ComposePage(postId.toString(), post.title(), owningSeries.slug(), owningSeries.timezone().getId(),
                draft.revision() == null ? "" : draft.revision().toString(), draft.title(), draft.body(),
                draft.aiGenerated(), base, library(ownerId, draft), cards, shown,
                plan == null ? List.of() : findings(plan, null), invalid(shown, "compose-title"),
                invalid(shown, "compose-body"));
    }

    /** A page of the posts of a series, for the links that open the composer. */
    public ComposePage.PostLinks postsOf(UUID ownerId, String seriesSlug, int page) {
        List<Post> found = series.findBySlug(ownerId, seriesSlug)
                .map(owningSeries -> posts.findBySeries(ownerId, owningSeries.id(),
                        new PageRequest(page, POST_PAGE_SIZE)))
                .orElseGet(List::of);
        List<ComposePage.PostLink> links = found.stream()
                .map(post -> new ComposePage.PostLink(post.id().toString(), post.title(),
                        post.plannedDate() == null ? "" : post.plannedDate().toString()))
                .toList();
        return new ComposePage.PostLinks(links, Math.max(0, page - 1), page + 1, page > 0,
                found.size() == POST_PAGE_SIZE);
    }

    private Composition compose(UUID ownerId, UUID postId, ComposeDraft draft) {
        ZoneId zone = zoneOf(ownerId, requirePost(ownerId, postId));
        Map<UUID, CompositionTarget> before = stored.find(ownerId, postId)
                .map(composition -> composition.targets().stream()
                        .collect(Collectors.toMap(CompositionTarget::accountId, target -> target)))
                .orElseGet(Map::of);
        List<CompositionTarget> targets = new ArrayList<>();
        List<CompositionTargetRequest> bounds = new ArrayList<>();
        List<UUID> selected = new ArrayList<>();
        for (ComposeDraft.Card card : draft.cards().values()) {
            if (card.selected()) {
                CompositionTarget target = target(card, before.get(card.accountId()), zone);
                targets.add(target);
                selected.add(card.accountId());
                bounds.add(new CompositionTargetRequest(target.accountId(), null, null, target.singlePost(),
                        target.madeForKids(),
                        new CompositionOverride(target.title(), target.text(), target.media(), null)));
            }
        }
        check(new CompositionRequest(draft.title(), draft.body(), draft.aiGenerated(), draft.media(), bounds),
                selected);
        return new Composition(postId, draft.title(), draft.body(), draft.aiGenerated(), draft.media(), targets,
                draft.revision());
    }

    private void check(CompositionRequest request, List<UUID> selected) {
        List<ComposePage.Problem> problems = validator.validate(request).stream()
                .map(violation -> problem(violation, selected))
                .distinct()
                .sorted((first, second) -> first.message().compareTo(second.message()))
                .toList();
        if (!problems.isEmpty()) {
            throw new InvalidDraftException(problems);
        }
    }

    private static ComposePage.Problem problem(ConstraintViolation<CompositionRequest> violation,
            List<UUID> selected) {
        String path = violation.getPropertyPath().toString();
        String field = path.substring(path.lastIndexOf('.') + 1);
        int open = field.indexOf('[');
        if (open >= 0) {
            field = field.substring(0, open);
        }
        String anchor = "compose-" + field;
        for (int index = 0; index < selected.size(); index++) {
            if (path.startsWith("targets[" + index + "].")) {
                anchor = overridden(path) + "-" + selected.get(index);
            }
        }
        return new ComposePage.Problem(anchor, label(field) + ": " + violation.getMessage() + ".");
    }

    private static String overridden(String path) {
        for (String field : List.of("title", "text", "media")) {
            if (path.contains(".override." + field)) {
                return field;
            }
        }
        return "card";
    }

    private static String label(String field) {
        return field.substring(0, 1).toUpperCase(Locale.ROOT) + field.substring(1);
    }

    private static boolean invalid(List<ComposePage.Problem> problems, String anchor) {
        return problems.stream().anyMatch(problem -> problem.anchor().equals(anchor));
    }

    private static CompositionTarget target(ComposeDraft.Card card, CompositionTarget before, ZoneId zone) {
        boolean keepItems = card.custom() && card.keepItems() && before != null && before.items() != null;
        boolean overriding = card.custom() && !keepItems;
        String title = overriding ? override(card.title(), before == null ? null : before.title()) : null;
        String text = overriding ? override(card.text(), before == null ? null : before.text()) : null;
        List<UUID> own = overriding && card.ownMedia() ? card.media() : null;
        List<PublicationItem> items = keepItems ? before.items() : null;
        return new CompositionTarget(card.accountId(), format(card), scheduledAt(card, before, zone), card.single(),
                card.madeForKids(), title, text, own, items);
    }

    /** An empty field keeps the base, unless the stored override was blank on purpose. */
    private static String override(String submitted, String before) {
        if (!submitted.isBlank()) {
            return submitted;
        }
        return before != null && before.isBlank() ? before : null;
    }

    private static PublicationFormat format(ComposeDraft.Card card) {
        if (card.format().isBlank()) {
            return null;
        }
        for (PublicationFormat format : PublicationFormat.values()) {
            if (format.name().equals(card.format())) {
                return format;
            }
        }
        throw new InvalidDraftException(
                List.of(new ComposePage.Problem("format-" + card.accountId(), "Choose a format from the list.")));
    }

    private static Instant scheduledAt(ComposeDraft.Card card, CompositionTarget before, ZoneId zone) {
        String submitted = card.scheduledAt();
        if (submitted.isBlank()) {
            return null;
        }
        if (before != null && before.scheduledAt() != null && submitted.equals(local(before.scheduledAt(), zone))) {
            return before.scheduledAt();
        }
        ComposePage.Problem unreadable = new ComposePage.Problem("scheduledAt-" + card.accountId(),
                "Give the scheduled time as a date and a time, for example 2027-03-01T09:30.");
        if (submitted.length() > LOCAL_MAX_LENGTH) {
            throw new InvalidDraftException(List.of(unreadable));
        }
        try {
            return LocalDateTime.parse(submitted).atZone(zone).toInstant();
        } catch (DateTimeException invalid) {
            throw new InvalidDraftException(List.of(unreadable));
        }
    }

    private static String local(Instant instant, ZoneId zone) {
        return instant.atZone(zone).format(LOCAL);
    }

    private static ComposeDraft toDraft(Composition composition, ZoneId zone) {
        Map<UUID, ComposeDraft.Card> cards = new LinkedHashMap<>();
        for (CompositionTarget target : composition.targets()) {
            boolean custom = target.title() != null || target.text() != null || target.media() != null
                    || target.items() != null;
            cards.put(target.accountId(), new ComposeDraft.Card(target.accountId(), true, custom,
                    target.format() == null ? "" : target.format().name(),
                    target.scheduledAt() == null ? "" : local(target.scheduledAt(), zone), target.singlePost(),
                    target.madeForKids(), Objects.toString(target.title(), ""), Objects.toString(target.text(), ""),
                    target.media() != null, target.media() == null ? List.of() : target.media(),
                    target.items() != null));
        }
        return new ComposeDraft(composition.revision(), Objects.toString(composition.title(), ""), composition.body(),
                composition.aiGenerated(), composition.media(), cards, 0);
    }

    private List<SocialAccount> accountsFor(UUID ownerId, ComposeDraft draft) {
        List<SocialAccount> shown = new ArrayList<>(accounts.list(ownerId, PageRequest.first(ACCOUNT_PAGE_SIZE)));
        draft.cards().values().stream()
                .filter(ComposeDraft.Card::selected)
                .map(ComposeDraft.Card::accountId)
                .filter(id -> shown.stream().noneMatch(account -> account.id().equals(id)))
                .limit(Composition.MAX_TARGETS)
                .toList()
                .forEach(id -> accounts.findById(ownerId, id).ifPresent(shown::add));
        return shown;
    }

    private ComposePage.Card card(UUID ownerId, SocialAccount account, ComposeDraft draft, CompositionPlan plan,
            List<ComposePage.Problem> problems, Map<UUID, ComposePage.Media> files, String focus) {
        ComposeDraft.Card card = draft.cards().getOrDefault(account.id(), ComposeDraft.Card.unselected(account.id()));
        String id = account.id().toString();
        return new ComposePage.Card(id, account.handle(), account.network().name(), account.status().name(),
                card.selected(), card.custom(), card.ownMedia(), card.keepItems(), account.network() == Network.X,
                account.network() == Network.YOUTUBE, card.single(),
                card.madeForKids() == null ? "" : card.madeForKids().toString(), formats(account, card),
                card.scheduledAt(), card.title(), card.text(),
                mediaList(ownerId, id, card.media(), files, focus),
                plan == null || !card.selected() ? List.of() : findings(plan, account.id()),
                plan == null || !card.selected() ? null : preview(ownerId, account, plan, files),
                invalid(problems, "format-" + id), invalid(problems, "scheduledAt-" + id),
                invalid(problems, "title-" + id), invalid(problems, "text-" + id));
    }

    private static List<ComposePage.Choice> formats(SocialAccount account, ComposeDraft.Card card) {
        List<ComposePage.Choice> choices = new ArrayList<>();
        choices.add(new ComposePage.Choice("", "Chosen from the media", card.format().isBlank()));
        for (PublicationFormat format : PublicationFormat.values()) {
            if (format.network() == account.network()) {
                choices.add(new ComposePage.Choice(format.name(), format.name(),
                        format.name().equals(card.format())));
            }
        }
        return choices;
    }

    private ComposePage.Plan preview(UUID ownerId, SocialAccount account, CompositionPlan plan,
            Map<UUID, ComposePage.Media> files) {
        return plan.publications().stream()
                .filter(planned -> planned.accountId().equals(account.id()) && planned.format() != null)
                .findFirst()
                .map(planned -> {
                    FormatLimits limits = FormatLimits.of(planned.format(), account.longPosts());
                    int count = planned.items().size();
                    List<ComposePage.Item> items = planned.items().stream()
                            .map(item -> item(ownerId, limits, item, count,
                                    item.position() == 0 ? planned.slides() : List.of(), files))
                            .toList();
                    return new ComposePage.Plan(planned.format().name(), items);
                })
                .orElse(null);
    }

    private ComposePage.Item item(UUID ownerId, FormatLimits limits, PublicationItem item, int count,
            List<UUID> slides, Map<UUID, ComposePage.Media> files) {
        int length = limits.textUnit().measure(item.text());
        String unit = limits.textUnit() == TextUnit.X_WEIGHTED ? "weighted characters" : "characters";
        String titleCounter = null;
        if (item.title() != null && limits.maxTitle() != null) {
            titleCounter = "Title: " + TextUnit.CODE_POINTS.measure(item.title()) + " of " + limits.maxTitle()
                    + " characters";
        }
        List<ComposePage.Media> attached = Stream.concat(
                item.media().stream()
                        .map(attachment -> withAltText(file(ownerId, attachment.mediaAssetId(), files),
                                attachment.altText())),
                slides.stream().map(slide -> file(ownerId, slide, files)))
                .toList();
        return new ComposePage.Item(count == 1 ? "Post" : "Post " + (item.position() + 1) + " of " + count,
                item.title(), titleCounter, item.text(), length + " of " + limits.maxText() + " " + unit,
                length > limits.maxText(), attached, item.altText());
    }

    private static List<ComposePage.Finding> findings(CompositionPlan plan, UUID accountId) {
        return plan.findings().stream()
                .filter(finding -> Objects.equals(finding.accountId(), accountId))
                .map(ComposeUiService::finding)
                .toList();
    }

    private static ComposePage.Finding finding(CompositionFinding finding) {
        String label = finding.severity() == FindingSeverity.INFO ? "Note"
                : label(
                        finding.severity().name().toLowerCase(Locale.ROOT));
        return new ComposePage.Finding(finding.severity().name(), label, finding.message());
    }

    private ComposePage.MediaList mediaList(UUID ownerId, String scope, List<UUID> ids,
            Map<UUID, ComposePage.Media> files, String focus) {
        List<ComposePage.Media> listed = ids.stream()
                .map(id -> {
                    ComposePage.Media file = file(ownerId, id, files);
                    return new ComposePage.Media(file.id(), file.name(), file.contentType(), file.image(),
                            file.video(), file.url(), null, ("up:" + scope + ":" + id).equals(focus),
                            ("down:" + scope + ":" + id).equals(focus), file.removed());
                })
                .toList();
        return new ComposePage.MediaList(scope, listed);
    }

    private ComposePage.Media file(UUID ownerId, UUID id, Map<UUID, ComposePage.Media> files) {
        return files.computeIfAbsent(id, wanted -> media.findById(ownerId, wanted)
                .map(ComposeUiService::file)
                .orElseThrow(() -> new ResourceNotFoundException("There is no media asset " + wanted)));
    }

    private static ComposePage.Media file(MediaAsset asset) {
        return new ComposePage.Media(asset.id().toString(), asset.originalFilename(), asset.contentType(),
                asset.contentType().startsWith("image/"), asset.contentType().startsWith("video/"),
                "/ui/media/" + asset.id() + "/content", null, false, false, asset.purged());
    }

    private static ComposePage.Media withAltText(ComposePage.Media file, String altText) {
        return new ComposePage.Media(file.id(), file.name(), file.contentType(), file.image(), file.video(),
                file.url(), altText, false, false, file.removed());
    }

    private ComposePage.Library library(UUID ownerId, ComposeDraft draft) {
        int page = draft.libraryPage();
        List<MediaAsset> found = media.listAvailable(ownerId, new PageRequest(page, LIBRARY_PAGE_SIZE));
        return new ComposePage.Library(page, page + 1, page > 0, found.size() == LIBRARY_PAGE_SIZE,
                found.stream().map(ComposeUiService::file).toList());
    }

    private List<ComposePage.Outcome> outcomes(UUID ownerId, List<CompositionOutcome> outcomes) {
        return outcomes.stream()
                .map(outcome -> new ComposePage.Outcome(
                        accounts.findById(ownerId, outcome.accountId())
                                .map(account -> account.network() + " " + account.handle())
                                .orElseGet(() -> outcome.accountId().toString()),
                        outcome.publicationId() == null ? null : outcome.publicationId().toString(),
                        outcome.reason()))
                .toList();
    }

    private Post requirePost(UUID ownerId, UUID postId) {
        return posts.findById(ownerId, postId)
                .orElseThrow(() -> new ResourceNotFoundException("There is no post " + postId));
    }

    private Series seriesOf(UUID ownerId, Post post) {
        return series.findById(ownerId, post.seriesId())
                .orElseThrow(() -> new ResourceNotFoundException("There is no post " + post.id()));
    }

    private ZoneId zoneOf(UUID ownerId, Post post) {
        return seriesOf(ownerId, post).timezone();
    }
}
