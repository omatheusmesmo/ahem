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
import dev.omatheusmesmo.ahem.application.media.PublicMediaReadiness;
import dev.omatheusmesmo.ahem.application.oauth.AccountHealth;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.oauth.NetworkAppService;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.oauth.OAuthService;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.NetworkApp;

@ApplicationScoped
public class AccountsUiService {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("UTC"));

    private final AccountService accounts;
    private final OAuthConfig oauthConfig;
    private final NetworkAppService apps;
    private final OAuthService oauth;

    AccountsUiService(AccountService accounts, OAuthConfig oauthConfig, NetworkAppService apps, OAuthService oauth) {
        this.oauth = oauth;
        this.accounts = accounts;
        this.oauthConfig = oauthConfig;
        this.apps = apps;
    }

    @Transactional
    public Page snapshot(UUID ownerId, boolean administrator) {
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
            boolean connectEnabled = NetworkClientSettings.isConfigured(oauthConfig, network);
            boolean instanceApp = connectEnabled && apps.mayUseInstanceApp(ownerId, network);
            String ownClientId = ownApps.stream()
                    .filter(app -> app.network() == network)
                    .map(NetworkApp::clientId)
                    .findFirst()
                    .orElse(null);
            Setup setup = administrator ? setup(network) : null;
            panels.add(new NetworkPanel(network, connectEnabled, instanceApp, ownClientId,
                    "/oauth/callback/" + NetworkClientSettings.slug(network), setup, byNetwork.get(network)));
        }
        return new Page(panels);
    }

    private Setup setup(Network network) {
        List<String> missing = NetworkClientSettings.missingSettings(oauthConfig, network).stream()
                .map(setting -> setting.variable(network))
                .toList();
        boolean needsHttps = !PublicMediaReadiness.https(oauthConfig.publicBaseUrl());
        if (missing.isEmpty() && !needsHttps) {
            return null;
        }
        return new Setup(missing, needsHttps, oauth.callbackUrl(network), NetworkClientSettings.slug(network));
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

    public record NetworkPanel(Network network, boolean connectEnabled, boolean instanceApp, String ownClientId,
            String callbackPath, Setup setup, List<AccountCard> accounts) {
    }

    /** What an instance administrator still has to do: names only, never a configured value. */
    public record Setup(List<String> missing, boolean needsHttps, String callbackUrl, String guide) {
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
