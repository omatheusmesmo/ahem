package dev.omatheusmesmo.ahem.application.web;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.oauth.AccountHealth;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.domain.Network;

@ApplicationScoped
public class AccountsUiService {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("UTC"));

    private final AccountService accounts;
    private final OAuthConfig oauthConfig;

    AccountsUiService(AccountService accounts, OAuthConfig oauthConfig) {
        this.accounts = accounts;
        this.oauthConfig = oauthConfig;
    }

    @Transactional
    public Page snapshot(UUID ownerId) {
        List<AccountHealth> health = accounts.health(ownerId, PageRequest.first(100));
        Map<Network, List<AccountCard>> byNetwork = new EnumMap<>(Network.class);
        for (Network network : Network.values()) {
            byNetwork.put(network, new ArrayList<>());
        }
        for (AccountHealth row : health) {
            byNetwork.get(row.account().network()).add(toCard(row));
        }
        List<NetworkPanel> panels = new ArrayList<>();
        for (Network network : Network.values()) {
            boolean connectEnabled = NetworkClientSettings.isConfigured(oauthConfig, network);
            panels.add(new NetworkPanel(network, connectEnabled, byNetwork.get(network)));
        }
        return new Page(panels);
    }

    private static AccountCard toCard(AccountHealth health) {
        return new AccountCard(
                health.account().id(),
                health.account().handle(),
                health.account().displayName(),
                health.account().status().name(),
                health.healthStatus().name(),
                format(health.accessTokenExpiresAt()),
                format(health.refreshTokenExpiresAt()),
                format(health.reauthRequiredBy()));
    }

    private static String format(Instant instant) {
        return instant == null ? "" : WHEN.format(instant);
    }

    public record Page(List<NetworkPanel> panels) {
    }

    public record NetworkPanel(Network network, boolean connectEnabled, List<AccountCard> accounts) {
    }

    public record AccountCard(
            UUID id,
            String handle,
            String displayName,
            String accountStatus,
            String healthStatus,
            String accessExpiresAt,
            String refreshExpiresAt,
            String reauthBy) {
    }
}
