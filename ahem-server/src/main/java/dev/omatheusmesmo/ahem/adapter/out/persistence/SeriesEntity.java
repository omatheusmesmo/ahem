package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "series")
public class SeriesEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    public UUID ownerUserId;

    @Column(nullable = false, length = 128)
    public String slug;

    @Column(nullable = false)
    public String title;

    @Column(nullable = false, length = 64)
    public String timezone;

    @Column(name = "quiet_weekdays", nullable = false, length = 64)
    public String quietWeekdays;
}
