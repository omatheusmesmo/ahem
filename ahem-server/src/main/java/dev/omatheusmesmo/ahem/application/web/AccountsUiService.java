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
import dev.omatheusmesmo.ahem.application.content.XTextLength;
import dev.omatheusmesmo.ahem.application.oauth.AccountHealth;
import dev.omatheusmesmo.ahem.application.oauth.AccountHealthStatus;
import dev.omatheusmesmo.ahem.application.oauth.AccountService;
import dev.omatheusmesmo.ahem.application.oauth.ConnectionCheck;
import dev.omatheusmesmo.ahem.application.oauth.ConnectionChecks;
import dev.omatheusmesmo.ahem.application.oauth.NetworkAppService;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.application.oauth.OAuthConfig;
import dev.omatheusmesmo.ahem.application.oauth.OAuthService;
import dev.omatheusmesmo.ahem.application.oauth.PastedTokenService;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.NetworkApp;
import dev.omatheusmesmo.ahem.domain.SocialAccount;

@ApplicationScoped
public class AccountsUiService {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.of("UTC"));

    private final AccountService accounts;
    private final OAuthConfig oauthConfig;
    private final NetworkAppService apps;
    private final OAuthService oauth;

    private final ConnectionChecks checks;
    private final PastedTokenService pastedTokens;

    AccountsUiService(AccountService accounts, OAuthConfig oauthConfig, NetworkAppService apps, OAuthService oauth,
            ConnectionChecks checks, PastedTokenService pastedTokens) {
        this.pastedTokens = pastedTokens;
        this.checks = checks;
        this.oauth = oauth;
        this.accounts = accounts;
        this.oauthConfig = oauthConfig;
        this.apps = apps;
    }

    @Transactional
    public Page snapshot(UUID ownerId, boolean administrator) {
        List<AccountHealth> health = accounts.expiry(ownerId, PageRequest.first(100));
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
            NetworkApp ownApp = ownApps.stream()
                    .filter(app -> app.network() == network)
                    .findFirst()
                    .orElse(null);
            String ownClientId = ownApp == null ? null : ownApp.clientId();
            String ownConfigurationId = ownApp == null ? null : ownApp.configurationId();
            Setup setup = administrator ? setup(network) : null;
            panels.add(new NetworkPanel(network, connectEnabled, instanceApp, ownClientId,
                    NetworkClientSettings.callbackUrl(oauthConfig, network), DeveloperPortal.of(network),
                    NetworkClientSettings.slug(network), setup, checks.check(network, administrator),
                    byNetwork.get(network), pastedTokens.accepts(network), ownConfigurationId));
        }
        return new Page(panels);
    }

    private Setup setup(Network network) {
        List<String> missing = NetworkClientSettings.missingSettings(oauthConfig, network).stream()
                .map(setting -> setting.variable(network))
                .toList();
        if (missing.isEmpty()) {
            return null;
        }
        return new Setup(missing, oauth.callbackUrl(network));
    }

    private static AccountCard toCard(AccountHealth health) {
        SocialAccount account = health.account();
        Instant expiresAt = health.connectionExpiresAt();
        return new AccountCard(
                account.id(),
                account.handle(),
                account.displayName(),
                account.status().name(),
                health.healthStatus().name(),
                expiresAt == null ? "" : WHEN.format(expiresAt),
                health.renewable(),
                health.healthStatus() != AccountHealthStatus.HEALTHY,
                account.networkAppId() == null ? "instance" : "own",
                account.network() == Network.X ? XTextLength.maxLength(account.longPosts()) : null);
    }

    public record Page(List<NetworkPanel> panels) {

        /** The network of this name, when the user has a developer app of their own for it; otherwise null. */
        public Network networkWithOwnApp(String name) {
            return panels.stream()
                    .filter(panel -> panel.ownClientId() != null && panel.network().name().equals(name))
                    .map(NetworkPanel::network)
                    .findFirst()
                    .orElse(null);
        }
    }

    /** Where the owner of an account registers a developer app. */
    public record DeveloperPortal(String name, String url) {

        static DeveloperPortal of(Network network) {
            return switch (network) {
                case X -> new DeveloperPortal("X Developer Console", "https://console.x.com");
                case LINKEDIN -> new DeveloperPortal("LinkedIn Developer Apps",
                        "https://www.linkedin.com/developers/apps");
                case INSTAGRAM -> new DeveloperPortal("Meta App Dashboard", "https://developers.facebook.com/apps/");
                case YOUTUBE -> new DeveloperPortal("Google Auth Platform clients",
                        "https://console.developers.google.com/auth/clients");
            };
        }
    }

    public record NetworkPanel(Network network, boolean connectEnabled, boolean instanceApp, String ownClientId,
            String callbackUrl, DeveloperPortal portal, String guide, Setup setup, List<ConnectionCheck> checks,
            List<AccountCard> accounts, boolean pasteToken, String ownConfigurationId) {

        /**
         * The template asks this instead of comparing {@code network} with a name: Qute compares an enum with a
         * string by {@code equals}, which is never true, so such a block would silently never render.
         */
        public boolean instagram() {
            return network == Network.INSTAGRAM;
        }

        /** @see #instagram() */
        public boolean youTube() {
            return network == Network.YOUTUBE;
        }
    }

    /** What an instance administrator still has to do: names only, never a configured value. */
    public record Setup(List<String> missing, String callbackUrl) {
    }

    /**
     * @param attention whether the connection has ended or ends soon and only the user can renew it
     * @param app which developer app a reconnect uses, the one that connected the account
     * @param xPostLimit characters of one post for an X account, null for other networks
     */
    public record AccountCard(
            UUID id,
            String handle,
            String displayName,
            String accountStatus,
            String healthStatus,
            String expiresAt,
            boolean renewable,
            boolean attention,
            String app, Integer xPostLimit) {
    }
}
