package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "kit_import_link")
public class KitImportLinkEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "series_id", nullable = false)
    public UUID seriesId;

    @Column(name = "post_kit_folder", nullable = false)
    public String postKitFolder;

    @Column(name = "publication_kit_folder", nullable = false)
    public String publicationKitFolder;

    @Column(name = "post_id", nullable = false)
    public UUID postId;

    @Column(name = "publication_id", nullable = false)
    public UUID publicationId;
}
