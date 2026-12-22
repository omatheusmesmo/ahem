package dev.omatheusmesmo.ahem.cli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.omatheusmesmo.ahem.cli.CliException;
import dev.omatheusmesmo.ahem.cli.StepUpDemand;

class StepUpTest {

    private final List<String> sent = new ArrayList<>();

    @Test
    void asksForTheCodeOnlyWhenTheServerDemandsIt() throws CliException {
        String result = StepUp.send(null, () -> " 123456 ", code -> {
            sent.add(code);
            if (code == null) {
                throw StepUpDemand.exception();
            }
            return "done";
        });

        assertEquals("done", result);
        assertEquals(Arrays.asList(null, "123456"), sent);
    }

    @Test
    void neverRetriesACodeThatWasRefused() {
        CliException refused = assertThrows(CliException.class, () -> StepUp.send("000000", () -> "123456", code -> {
            sent.add(code);
            throw StepUpDemand.exception();
        }));

        assertEquals(List.of("000000"), sent);
        assertTrue(refused.detail().contains("--totp"), refused.detail());
    }
}
