package dev.omatheusmesmo.ahem.domain;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * One piece of content for one account on one network. It is immutable: every change returns a new
 * instance, and the status only moves along the transitions {@link PublicationStatus} allows.
 *
 * @param version optimistic locking counter owned by the persistence adapter, {@code null} until the
 *        publication is stored for the first time
 */
public record Publication(
        UUID id,
        UUID ownerId,
        UUID postId,
        UUID accountId,
        Network network,
        PublicationFormat format,
        PublicationStatus status,
        Instant scheduledAt,
        Instant approvedAt,
        Instant publishedAt,
        String externalId,
        String permalink,
        String failureReason,
        boolean aiGenerated,
        Boolean madeForKids,
        BigDecimal estimatedCostUsd,
        List<PublicationItem> items,
        Long version,
        Instant createdAt,
        Instant updatedAt,
        Long compositionRevision,
        boolean customized) {

    public Publication {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(ownerId, "ownerId");
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(network, "network");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
        if (format.network() != network) {
            throw new DomainException("Format " + format + " does not belong to network " + network);
        }
        items = List.copyOf(items);
        Set<Integer> positions = new HashSet<>();
        for (PublicationItem item : items) {
            if (!positions.add(item.position())) {
                throw new DomainException("Two items share position " + item.position());
            }
        }
    }

    public Publication(
            UUID id,
            UUID ownerId,
            UUID postId,
            UUID accountId,
            Network network,
            PublicationFormat format,
            PublicationStatus status,
            Instant scheduledAt,
            Instant approvedAt,
            Instant publishedAt,
            String externalId,
            String permalink,
            String failureReason,
            boolean aiGenerated,
            BigDecimal estimatedCostUsd,
            List<PublicationItem> items,
            Long version,
            Instant createdAt,
            Instant updatedAt) {
        this(id, ownerId, postId, accountId, network, format, status, scheduledAt, approvedAt, publishedAt, externalId,
                permalink, failureReason, aiGenerated, null, estimatedCostUsd, items, version, createdAt, updatedAt, null,
                false);
    }

    public Publication(
            UUID id,
            UUID ownerId,
            UUID postId,
            UUID accountId,
            Network network,
            PublicationFormat format,
            PublicationStatus status,
            Instant scheduledAt,
            Instant approvedAt,
            Instant publishedAt,
            String externalId,
            String permalink,
            String failureReason,
            boolean aiGenerated,
            Boolean madeForKids,
            BigDecimal estimatedCostUsd,
            List<PublicationItem> items,
            Long version,
            Instant createdAt,
            Instant updatedAt) {
        this(id, ownerId, postId, accountId, network, format, status, scheduledAt, approvedAt, publishedAt, externalId,
                permalink, failureReason, aiGenerated, madeForKids, estimatedCostUsd, items, version, createdAt,
                updatedAt, null, false);
    }

    public static Publication draft(UUID id, UUID ownerId, UUID postId, UUID accountId, PublicationFormat format,
            boolean aiGenerated, List<PublicationItem> items, Instant now) {
        return new Publication(id, ownerId, postId, accountId, format.network(), format, PublicationStatus.DRAFT, null, null,
                null, null, null, null, aiGenerated, null, null, items, null, now, now, null, false);
    }

    /**
     * Moves the publication to another status.
     *
     * @throws IllegalStatusTransitionException when the move is not allowed
     * @throws DomainException when the target is {@code SCHEDULED} and no slot was set
     */
    public Publication transitionTo(PublicationStatus target, Instant now) {
        if (!status.canTransitionTo(target)) {
            throw new IllegalStatusTransitionException(status, target);
        }
        if (target == PublicationStatus.SCHEDULED && scheduledAt == null) {
            throw new DomainException("A publication needs a scheduled time before it can be scheduled");
        }
        Instant approved = switch (target) {
            case APPROVED -> now;
            case SCHEDULED -> null;
            default -> approvedAt;
        };
        Instant published = target == PublicationStatus.PUBLISHED ? now : publishedAt;
        String failure = target == PublicationStatus.APPROVED ? null : failureReason;
        return new Publication(id, ownerId, postId, accountId, network, format, target, scheduledAt, approved, published,
                externalId, permalink, failure, aiGenerated, madeForKids, estimatedCostUsd, items, version, createdAt,
                now, compositionRevision, customized);
    }

    public Publication withEstimatedCost(BigDecimal cost, Instant now) {
        return new Publication(id, ownerId, postId, accountId, network, format, status, scheduledAt, approvedAt, publishedAt,
                externalId, permalink, failureReason, aiGenerated, madeForKids, cost, items, version, createdAt, now,
                compositionRevision, customized);
    }

    public Publication withItems(List<PublicationItem> updatedItems, Instant now) {
        requireEditable("Items");
        return new Publication(id, ownerId, postId, accountId, network, format, status, scheduledAt, approvedAt, publishedAt,
                externalId, permalink, failureReason, aiGenerated, madeForKids, estimatedCostUsd, updatedItems, version,
                createdAt, now, compositionRevision, customized);
    }

    public Publication publishNow(Instant now) {
        return switch (status) {
            case DRAFT -> scheduledFor(now, now).transitionTo(PublicationStatus.SCHEDULED, now)
                    .transitionTo(PublicationStatus.APPROVED, now);
            case SCHEDULED -> scheduledFor(now, now).transitionTo(PublicationStatus.APPROVED, now);
            case APPROVED -> new Publication(id, ownerId, postId, accountId, network, format, PublicationStatus.APPROVED, now,
                    now, publishedAt, externalId, permalink, failureReason,
                    aiGenerated, madeForKids, estimatedCostUsd, items, version, createdAt, now, compositionRevision,
                    customized);
            default -> throw new IllegalStatusTransitionException(status, PublicationStatus.APPROVED);
        };
    }

    /**
     * Whether the approval in force sends the publication without leaving a cancel window of its own: publish now,
     * retry, an approval after the slot, and one given less than the grace period before it. Publishing now counts
     * as approving again. With no grace period only an approval at or after the slot counts.
     */
    public boolean approvedImmediately(Duration gracePeriod) {
        return approvedAt != null && scheduledAt != null
                && (!approvedAt.isBefore(scheduledAt) || approvedAt.plus(gracePeriod).isAfter(scheduledAt));
    }

    /**
     * The end of the cancel window of an approved publication, before which it must not be sent. Empty when no
     * window applies.
     */
    public Optional<Instant> heldUntil(Duration gracePeriod) {
        if (status != PublicationStatus.APPROVED || gracePeriod.isZero() || !approvedImmediately(gracePeriod)) {
            return Optional.empty();
        }
        return Optional.of(approvedAt.plus(gracePeriod));
    }

    /**
     * Whether taking the approval back now would not stop the publication: where no approval is required, a scheduled
     * publication goes out at its slot, so unapproving one that is due, or still inside its cancel window, would end
     * the window instead.
     */
    public boolean unapprovalWouldSend(boolean approvalRequired, Duration gracePeriod, Instant now) {
        boolean sentWithoutApproval = !approvalRequired && network != Network.LINKEDIN && network != Network.INSTAGRAM;
        if (!sentWithoutApproval || gracePeriod.isZero() || status != PublicationStatus.APPROVED
                || scheduledAt == null) {
            return false;
        }
        return !scheduledAt.isAfter(now) || heldUntil(gracePeriod).filter(now::isBefore).isPresent();
    }

    /**
     * Takes back the approval of a publication that a lock down held, and records why.
     */
    public Publication heldByLockdown(String reason, Instant now) {
        Publication moved = transitionTo(PublicationStatus.SCHEDULED, now);
        return new Publication(id, ownerId, postId, accountId, network, format, moved.status, scheduledAt, null, publishedAt,
                externalId, permalink, reason, aiGenerated, madeForKids, estimatedCostUsd, items, version, createdAt,
                now, compositionRevision, customized);
    }

    public Publication retry(Instant now) {
        if (status != PublicationStatus.FAILED && status != PublicationStatus.NEEDS_ATTENTION) {
            throw new IllegalStatusTransitionException(status, PublicationStatus.APPROVED);
        }
        Publication approved = transitionTo(PublicationStatus.APPROVED, now);
        return new Publication(approved.id(), approved.ownerId(), approved.postId(), approved.accountId(), approved.network(),
                approved.format(), approved.status(), now, approved.approvedAt(), approved.publishedAt(),
                approved.externalId(), approved.permalink(), approved.failureReason(), approved.aiGenerated(),
                approved.madeForKids(), approved.estimatedCostUsd(), approved.items(), approved.version(),
                approved.createdAt(), now,
                approved.compositionRevision(), approved.customized());
    }

    public Publication scheduledFor(Instant slot, Instant now) {
        requireEditable("The scheduled time");
        return new Publication(id, ownerId, postId, accountId, network, format, status, slot, approvedAt, publishedAt,
                externalId, permalink, null, aiGenerated, madeForKids, estimatedCostUsd, items, version,
                createdAt, now, compositionRevision, customized);
    }

    public Publication withAiGenerated(boolean value, Instant now) {
        requireEditable("The AI disclosure flag");
        return new Publication(id, ownerId, postId, accountId, network, format, status, scheduledAt, approvedAt, publishedAt,
                externalId, permalink, failureReason, value, madeForKids, estimatedCostUsd, items, version, createdAt,
                now, compositionRevision, customized);
    }

    public Publication withMadeForKids(Boolean value, Instant now) {
        requireEditable("The Made for Kids designation");
        requireAudienceApplies(value);
        return new Publication(id, ownerId, postId, accountId, network, format, status, scheduledAt, approvedAt, publishedAt,
                externalId, permalink, failureReason, aiGenerated, value, estimatedCostUsd, items, version, createdAt,
                now, compositionRevision, customized);
    }

    /** The stored permalink when it is safe to hand out, otherwise null. */
    public String postLink() {
        return PostLink.safe(network, permalink);
    }

    /** {@link #postLink()} of a publication that is published, otherwise null. */
    public String publishedLink() {
        return status == PublicationStatus.PUBLISHED ? postLink() : null;
    }

    public Publication published(String networkId, String link, Instant now) {
        Publication moved = transitionTo(PublicationStatus.PUBLISHED, now);
        return new Publication(id, ownerId, postId, accountId, network, format, moved.status, scheduledAt, approvedAt,
                moved.publishedAt, networkId != null ? networkId : externalId, link != null ? link : permalink,
                failureReason, aiGenerated, madeForKids, estimatedCostUsd, items, version, createdAt, now, compositionRevision,
                customized);
    }

    public Publication recordPublishedRef(String networkId, String link, Instant now) {
        return new Publication(id, ownerId, postId, accountId, network, format, status, scheduledAt, approvedAt,
                publishedAt, networkId != null ? networkId : externalId, link != null ? link : permalink,
                failureReason, aiGenerated, madeForKids, estimatedCostUsd, items, version, createdAt, now, compositionRevision,
                customized);
    }

    public Publication failed(String reason, Instant now) {
        Publication moved = transitionTo(PublicationStatus.FAILED, now);
        return new Publication(id, ownerId, postId, accountId, network, format, moved.status, scheduledAt, approvedAt,
                publishedAt, externalId, permalink, reason, aiGenerated, madeForKids, estimatedCostUsd, items, version,
                createdAt, now, compositionRevision, customized);
    }

    public Publication needsAttention(String reason, Instant now) {
        Publication moved = transitionTo(PublicationStatus.NEEDS_ATTENTION, now);
        return new Publication(id, ownerId, postId, accountId, network, format, moved.status, scheduledAt, approvedAt,
                publishedAt, externalId, permalink, reason, aiGenerated, madeForKids, estimatedCostUsd, items, version,
                createdAt, now, compositionRevision, customized);
    }

    /** Records which revision of the composition of its post produced this publication. */
    public Publication composedAt(long revision) {
        return new Publication(id, ownerId, postId, accountId, network, format, status, scheduledAt, approvedAt,
                publishedAt, externalId, permalink, failureReason, aiGenerated, madeForKids, estimatedCostUsd, items,
                version, createdAt, updatedAt, revision, customized);
    }

    /** Marks a direct edit: the composition of the post no longer overwrites this publication. */
    public Publication customizedByOwner() {
        return new Publication(id, ownerId, postId, accountId, network, format, status, scheduledAt, approvedAt,
                publishedAt, externalId, permalink, failureReason, aiGenerated, madeForKids, estimatedCostUsd, items,
                version, createdAt, updatedAt, compositionRevision, true);
    }

    /**
     * Replaces the content of a draft with what its composition produces now. The publication stays a draft.
     *
     * @throws DomainException when the publication is not a draft or was edited directly
     */
    public Publication recomposed(PublicationFormat newFormat, List<PublicationItem> newItems, Instant slot,
            boolean newAiGenerated, Boolean newMadeForKids, long revision, Instant now) {
        if (status != PublicationStatus.DRAFT || customized) {
            throw new DomainException("Only a draft that was not edited directly can be recomposed");
        }
        requireAudienceApplies(newMadeForKids);
        return new Publication(id, ownerId, postId, accountId, network, newFormat, status, slot, approvedAt,
                publishedAt, externalId, permalink, null, newAiGenerated, newMadeForKids, estimatedCostUsd, newItems,
                version, createdAt, now, revision, false);
    }

    private void requireAudienceApplies(Boolean value) {
        if (network.refusesAudience(value)) {
            throw new AudienceNotApplicableException();
        }
    }

    private void requireEditable(String what) {
        if (status != PublicationStatus.DRAFT && status != PublicationStatus.SCHEDULED) {
            throw new DomainException(what + " can only change while the publication is DRAFT or SCHEDULED, it is " + status);
        }
    }
}
