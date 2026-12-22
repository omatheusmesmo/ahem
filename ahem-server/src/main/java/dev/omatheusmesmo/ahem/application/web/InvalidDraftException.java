package dev.omatheusmesmo.ahem.application.web;

import java.util.List;

import dev.omatheusmesmo.ahem.domain.DomainException;

/**
 * The composer form cannot be turned into a composition.
 */
public class InvalidDraftException extends DomainException {

    private final transient List<ComposePage.Problem> problems;

    public InvalidDraftException(List<ComposePage.Problem> problems) {
        super(problems.stream().map(ComposePage.Problem::message).reduce((a, b) -> a + " " + b).orElse(""));
        this.problems = List.copyOf(problems);
    }

    public List<ComposePage.Problem> problems() {
        return problems;
    }
}
