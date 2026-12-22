package dev.omatheusmesmo.ahem.password;

public class PasswordRejectedException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    public PasswordRejectedException(String message) {
        super(message);
    }
}
