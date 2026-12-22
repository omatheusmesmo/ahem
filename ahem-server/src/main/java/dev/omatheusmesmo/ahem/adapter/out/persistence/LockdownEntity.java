package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "lockdown")
public class LockdownEntity extends PanacheEntityBase {

    static final short SINGLE_ROW = 1;

    @Id
    public short id;

    @Column(nullable = false)
    public boolean active;

    @Column(name = "entered_at")
    public Instant enteredAt;

    @Column(name = "entered_by", length = 128)
    public String enteredBy;

    @Column(name = "lifted_at")
    public Instant liftedAt;

    @Column(name = "lifted_by", length = 128)
    public String liftedBy;
}
