package dev.omatheusmesmo.ahem.cli;

public class StepUpRequiredCliException extends CliException {

    static final String PROBLEM_TYPE = "urn:ahem:problem:step-up-required";

    StepUpRequiredCliException(int status, String title, String detail, String instance) {
        super(CliException.AUTHENTICATION, status, title, detail, instance);
    }

    public CliException namingTheOption() {
        String reason = detail() == null ? "" : detail() + " ";
        return new CliException(exitCode(), status(), title(),
                reason + "Pass the current authenticator code with --totp", instance());
    }
}
