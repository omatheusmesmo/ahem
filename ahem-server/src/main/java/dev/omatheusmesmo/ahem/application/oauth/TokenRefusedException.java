package dev.omatheusmesmo.ahem.application.oauth;

/**
 * The network said that the grant behind a refresh token is no longer valid. Only a new connection
 * of the account can fix it.
 */
public class TokenRefusedException extends OAuthProviderException {

    public TokenRefusedException(String message) {
        super(message);
    }
}
