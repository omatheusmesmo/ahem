package io.github.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.LocalDate;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "post")
public class PostEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "series_id", nullable = false)
    public UUID seriesId;

    @Column(nullable = false)
    public int ordinal;

    @Column(nullable = false, length = 128)
    public String slug;

    @Column(nullable = false)
    public String title;

    @Column(name = "planned_date")
    public LocalDate plannedDate;
}
