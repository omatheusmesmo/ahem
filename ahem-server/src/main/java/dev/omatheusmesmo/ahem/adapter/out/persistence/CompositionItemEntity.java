package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "post_composition_target_item")
public class CompositionItemEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "target_id", nullable = false)
    public CompositionTargetEntity target;

    @Column(nullable = false)
    public int position;

    public String title;

    @Column(nullable = false, columnDefinition = "text")
    public String text;

    @Column(name = "alt_text", length = 1000)
    public String altText;

    @ElementCollection
    @CollectionTable(name = "post_composition_target_item_media", joinColumns = @JoinColumn(name = "item_id"))
    public List<PublicationItemMediaEmbeddable> media = new ArrayList<>();
}
