package com.clinicpilot.common;

import java.util.List;

/** Several request fields failed rules at once, e.g. everything missing before a prescription can be signed. */
public class InvalidFieldsException extends RuntimeException {

    public record FieldProblem(String field, String message) {
    }

    private final List<FieldProblem> problems;

    public InvalidFieldsException(String message, List<FieldProblem> problems) {
        super(message);
        this.problems = List.copyOf(problems);
    }

    public List<FieldProblem> getProblems() {
        return problems;
    }
}
