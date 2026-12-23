package dev.omatheusmesmo.ahem.domain;

import java.util.Arrays;
import java.util.Optional;

/** How a browser reaches an authenticator: a hint it reports at registration and gets back with the credential. */
public enum PasskeyTransport {
    USB("usb"),
    NFC("nfc"),
    BLE("ble"),
    SMART_CARD("smart-card"),
    HYBRID("hybrid"),
    INTERNAL("internal");

    private final String wireName;

    PasskeyTransport(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }

    public static Optional<PasskeyTransport> fromWireName(String wireName) {
        return Arrays.stream(values()).filter(transport -> transport.wireName.equals(wireName)).findFirst();
    }
}
