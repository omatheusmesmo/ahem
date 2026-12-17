package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public class PublicationItemMediaId implements Serializable {

    @Column(name = "item_id", nullable = false)
    public UUID itemId;

    @Column(nullable = false)
    public int position;

    public PublicationItemMediaId() {
    }

    public PublicationItemMediaId(UUID itemId, int position) {
        this.itemId = itemId;
        this.position = position;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof PublicationItemMediaId that)) {
            return false;
        }
        return position == that.position && Objects.equals(itemId, that.itemId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(itemId, position);
    }
}
