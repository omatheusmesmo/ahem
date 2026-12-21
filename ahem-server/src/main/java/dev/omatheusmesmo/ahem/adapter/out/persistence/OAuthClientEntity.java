package dev.omatheusmesmo.ahem.adapter.out.persistence;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;

@Entity
@Table(name = "oauth_client")
public class OAuthClientEntity extends PanacheEntityBase {

    @Id
    @Column(length = 128)
    public String id;

    @Column(name = "client_name", nullable = false, length = 256)
    public String clientName;

    @Column(name = "redirect_uris", nullable = false)
    public String redirectUris;

    @Column(name = "token_endpoint_auth_method", nullable = false, length = 32)
    public String tokenEndpointAuthMethod;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt;
}
