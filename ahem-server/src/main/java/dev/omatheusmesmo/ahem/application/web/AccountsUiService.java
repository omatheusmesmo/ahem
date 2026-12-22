package dev.omatheusmesmo.ahem.application.web;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.oauth.AccountHealth;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.oauth.NetworkAppService;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.NetworkApp;

@ApplicationScoped
public class AccountsUiService {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("UTC"));

    private final AccountService accounts;
    private final OAuthConfig oauthConfig;
    private final NetworkAppService apps;

    AccountsUiService(AccountService accounts, OAuthConfig oauthConfig, NetworkAppService apps) {
        this.accounts = accounts;
        this.oauthConfig = oauthConfig;
        this.apps = apps;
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
        List<NetworkApp> ownApps = apps.list(ownerId);
        for (Network network : Network.values()) {
            boolean instanceApp = NetworkClientSettings.isConfigured(oauthConfig, network)
                    && apps.mayUseInstanceApp(ownerId, network);
            String ownClientId = ownApps.stream()
                    .filter(app -> app.network() == network)
                    .map(NetworkApp::clientId)
                    .findFirst()
                    .orElse(null);
            panels.add(new NetworkPanel(network, "/oauth/callback/" + network.name().toLowerCase(Locale.ROOT), instanceApp,
                    ownClientId, byNetwork.get(network)));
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

    public record NetworkPanel(Network network, String callbackPath, boolean instanceApp, String ownClientId,
            List<AccountCard> accounts) {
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
