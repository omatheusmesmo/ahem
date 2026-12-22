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
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "post_composition")
public class CompositionEntity extends PanacheEntityBase {

    @Id
    @Column(name = "post_id")
    public UUID postId;

    public String title;

    @Column(nullable = false, columnDefinition = "text")
    public String body;

    @Column(name = "ai_generated", nullable = false)
    public boolean aiGenerated;

    @Column(nullable = false)
    public long revision;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    public Instant updatedAt;

    @ElementCollection
    @CollectionTable(name = "post_composition_media", joinColumns = @JoinColumn(name = "post_id"))
    @OrderColumn(name = "position")
    @Column(name = "media_asset_id", nullable = false)
    public List<UUID> media = new ArrayList<>();

    @OneToMany(mappedBy = "composition", cascade = CascadeType.ALL, orphanRemoval = true)
    public List<CompositionTargetEntity> targets = new ArrayList<>();
}
