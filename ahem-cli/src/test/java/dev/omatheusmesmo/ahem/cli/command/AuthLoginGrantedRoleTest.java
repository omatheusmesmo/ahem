package dev.omatheusmesmo.ahem.cli.command;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AuthLoginGrantedRoleTest {

    @Test
    void saysNothingWhenTheServerGrantedTheRequestedRole() {
        assertTrue(AuthLoginCommand.grantedRoleNotice("approver", "approver", false).isEmpty());
    }

    @Test
    void namesBothRolesAndTheCommandToRunWhenTheGrantDiffers() {
        String notice = AuthLoginCommand.grantedRoleNotice("approver", "reader", false).orElseThrow();

        assertTrue(notice.contains("asked for approver"), notice);
        assertTrue(notice.contains("granted reader"), notice);
        assertTrue(notice.contains("ahem auth login --role=approver"), notice);
    }
}
