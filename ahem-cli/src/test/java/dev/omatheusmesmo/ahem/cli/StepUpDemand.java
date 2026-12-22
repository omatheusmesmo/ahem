package dev.omatheusmesmo.ahem.cli;

public final class StepUpDemand {

    private StepUpDemand() {
    }

    public static CliException exception() {
        return new StepUpRequiredCliException(403, "Step-up authentication required", "Provide a code.", null, null);
    }
}
