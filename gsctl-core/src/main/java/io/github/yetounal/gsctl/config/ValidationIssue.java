package io.github.yetounal.gsctl.config;

public record ValidationIssue(
        Severity severity,
        String path,
        String message
) {
    public enum Severity {
        ERROR,
        WARNING
    }

    public static ValidationIssue error(String path, String message) {
        return new ValidationIssue(Severity.ERROR, path, message);
    }

    public static ValidationIssue warning(String path, String message) {
        return new ValidationIssue(Severity.WARNING, path, message);
    }
}
