package dev.omatheusmesmo.ahem.adapter.in.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import org.junit.jupiter.api.Test;

class ClientAddressPrefixResolverTest {

    @Test
    void addressesInTheSameSlash64ShareOneKey() {
        assertEquals(
                ClientAddressPrefixResolver.groupedKey("2001:db8:1:2::1"),
                ClientAddressPrefixResolver.groupedKey("2001:db8:1:2:ffff:ffff:ffff:9"));
    }

    @Test
    void addressesInDifferentSlash64sGetDifferentKeys() {
        assertNotEquals(
                ClientAddressPrefixResolver.groupedKey("2001:db8:1:2::1"),
                ClientAddressPrefixResolver.groupedKey("2001:db8:1:3::1"));
    }

    @Test
    void distinctIpv4AddressesGetDistinctKeys() {
        assertNotEquals(
                ClientAddressPrefixResolver.groupedKey("198.51.100.7"),
                ClientAddressPrefixResolver.groupedKey("198.51.100.8"));
    }

    @Test
    void anUnresolvableAddressFallsIntoOneSharedKey() {
        assertEquals("unknown", ClientAddressPrefixResolver.groupedKey(null));
        assertEquals("unknown", ClientAddressPrefixResolver.groupedKey(""));
        assertEquals("unknown", ClientAddressPrefixResolver.groupedKey("unknown"));
    }
}
