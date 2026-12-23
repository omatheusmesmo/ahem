package dev.omatheusmesmo.ahem.adapter.in.problem;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ProblemLogTest {

    @Test
    void userTextCannotStartALineOrCloseAQuotedValue() {
        String forged = "a\r\nstatus=200\" " + (char) 0x2028 + (char) 0x202e + "b";

        assertEquals("a__status=200' __b", ProblemLog.singleLine(forged));
    }
}
