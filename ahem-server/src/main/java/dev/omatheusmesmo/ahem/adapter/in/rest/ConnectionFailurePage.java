package dev.omatheusmesmo.ahem.adapter.in.rest;

import dev.omatheusmesmo.ahem.application.oauth.ConnectionFailure;
import dev.omatheusmesmo.ahem.application.oauth.NetworkClientSettings;
import dev.omatheusmesmo.ahem.domain.Network;

/**
 * What the browser shows when a connection did not finish: the cause and what to do about it. Every text is
 * written here; nothing comes from the address of the request.
 *
 * @param callbackUrl the address to register, or null when it has nothing to do with the cause
 * @param guide the page of the network in the documentation, or null when the page needs no link to it
 */
public record ConnectionFailurePage(String network, String cause, String fix, String callbackUrl, String guide) {

    static ConnectionFailurePage of(ConnectionFailure failure, Network network, String callbackUrl) {
        String name = switch (network) {
            case X -> "X";
            case LINKEDIN -> "LinkedIn";
            case INSTAGRAM -> "Instagram";
            case YOUTUBE -> "YouTube";
        };
        return switch (failure) {
            case DENIED -> page(name, "The request was declined at " + name + ", or the sign-in was cancelled.",
                    "Connect again and approve every permission.");
            case REDIRECT_MISMATCH -> new ConnectionFailurePage(name,
                    name + " refused the callback address. It may differ from the one registered in your developer"
                            + " app, or the authorization code expired.",
                    "Register exactly this address in the developer app, then connect again:", callbackUrl, null);
            case APP_NOT_ALLOWED -> new ConnectionFailurePage(name,
                    "Your developer app is not allowed to do this: its type or its products do not match.",
                    appFix(network), callbackUrl, null);
            case BAD_CLIENT_CREDENTIALS -> page(name, name + " did not accept the client id and client secret.",
                    "Copy both again from the developer portal and save them, then connect again.");
            case CODE_EXPIRED -> page(name, "The authorization code expired or was already used.",
                    "Connect again and do not reload the page that comes back from " + name + ".");
            case BLOCKED_BY_ORGANIZATION -> page(name, "The administrator of your organization blocks this app.",
                    "Use an account outside that organization, or ask its administrator to allow the app.");
            case PERSONAL_ACCOUNT -> page(name, "This Instagram account is personal.",
                    "In the Instagram app, open Settings and activity, then Account type and tools, switch to a"
                            + " professional account (Creator or Business) and connect again.");
            case IDENTITY_REFUSED -> guided(name, network,
                    name + " accepted the sign-in but refused to say which account it is.", identityFix(network));
            case API_NOT_ENABLED -> guided(name, network,
                    name + " accepted the sign-in but refused to say which account it is: the YouTube Data API v3 is"
                            + " not enabled for the Google Cloud project of the app.",
                    "Enable it in the API Library of that project, wait a minute and connect again.");
            case NO_CHANNEL -> guided(name, network,
                    name + " accepted the sign-in, but the account you signed in with has no channel.",
                    "Create a channel for it, or sign in with the account that owns the channel, then connect"
                            + " again.");
            case NETWORK_UNAVAILABLE -> page(name, name + " could not finish the request right now.",
                    "Wait a few minutes and connect again.");
            case UNKNOWN -> new ConnectionFailurePage(name, "The connection did not finish.",
                    "Start it again from the Accounts page. If it fails again, check that the developer app has this"
                            + " callback address:",
                    callbackUrl, null);
        };
    }

    private static ConnectionFailurePage page(String network, String cause, String fix) {
        return new ConnectionFailurePage(network, cause, fix, null, null);
    }

    private static ConnectionFailurePage guided(String name, Network network, String cause, String fix) {
        return new ConnectionFailurePage(name, cause, fix, null, NetworkClientSettings.slug(network));
    }

    private static String identityFix(Network network) {
        return switch (network) {
            case X -> "Check the app, its access and its credits in the X Developer Console, then connect again.";
            case LINKEDIN -> "This usually means that the app lacks the product Sign In with LinkedIn using OpenID"
                    + " Connect. Add it, then connect again.";
            case INSTAGRAM -> "This usually means that a permission was not granted, or that the app has no access to"
                    + " the account: a role on the Meta app for Instagram login, the business portfolio for unified"
                    + " login. Check both, then connect again.";
            case YOUTUBE -> "This usually means that the YouTube Data API v3 is not enabled for the Google Cloud"
                    + " project of the app, or that the Google Account has no channel. Check both, then connect again.";
        };
    }

    private static String appFix(Network network) {
        return switch (network) {
            case X -> "In the X Developer Console, set the app type to Web App, Automated App or Bot, turn on OAuth"
                    + " 2.0 with read and write access, and register this callback address:";
            case LINKEDIN -> "Add the products Sign In with LinkedIn using OpenID Connect and Share on LinkedIn to the"
                    + " app, and register this callback address:";
            case INSTAGRAM -> "Use a Meta app with the Instagram use case. With Instagram business login, add your account"
                    + " to it; with unified login, check the configuration id. Register this callback address:";
            case YOUTUBE -> "Use an OAuth client of type Web application with the YouTube Data API enabled, and"
                    + " register this callback address:";
        };
    }
}
