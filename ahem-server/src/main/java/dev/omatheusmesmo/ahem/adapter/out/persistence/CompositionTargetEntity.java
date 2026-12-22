package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CascadeType;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "post_composition_target")
public class CompositionTargetEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id", nullable = false)
    public CompositionEntity composition;

    @Column(name = "account_id", nullable = false)
    public UUID accountId;

    @Column(nullable = false)
    public int position;

    @Enumerated(EnumType.STRING)
    @Column(length = 32)
    public PublicationFormat format;

    @Column(name = "scheduled_at")
    public Instant scheduledAt;

    @Column(name = "single_post", nullable = false)
    public boolean singlePost;

    @Column(name = "made_for_kids")
    public Boolean madeForKids;

    @Column(name = "override_title")
    public String overrideTitle;

    @Column(name = "override_text", columnDefinition = "text")
    public String overrideText;

    @Column(name = "media_overridden", nullable = false)
    public boolean mediaOverridden;

    @ElementCollection
    @CollectionTable(name = "post_composition_target_media", joinColumns = @JoinColumn(name = "target_id"))
    @OrderColumn(name = "position")
    @Column(name = "media_asset_id", nullable = false)
    public List<UUID> media = new ArrayList<>();

    @OneToMany(mappedBy = "target", cascade = CascadeType.ALL, orphanRemoval = true)
    public List<CompositionItemEntity> items = new ArrayList<>();
}
