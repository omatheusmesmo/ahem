package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "audit_event")
public class AuditEventEntity extends PanacheEntityBase {

    @Id
    public UUID id;

    @Column(nullable = false)
    public Instant at;

    @Column(nullable = false, length = 128)
    public String actor;

    @Column(name = "actor_type", nullable = false, length = 32)
    public String actorType;

    @Column(nullable = false, length = 64)
    public String action;

    @Column(length = 256)
    public String target;

    @Column(nullable = false, length = 32)
    public String outcome;

    @Column(name = "client_address", length = 128)
    public String clientAddress;

    @Column(name = "actor_user_id")
    public UUID actorUserId;
}
