package io.github.yetounal.gsctl.engine;

import io.github.yetounal.gsctl.diff.ResourceChange;

import java.util.List;

public record ApplyResult(
        List<ResourceChange> applied,
        List<Failure> failures,
        boolean dryRun
) {
    public record Failure(ResourceChange change, String errorMessage) {
    }

    public ApplyResult {
        applied = applied == null ? List.of() : List.copyOf(applied);
        failures = failures == null ? List.of() : List.copyOf(failures);
    }

    public boolean isSuccess() {
        return failures.isEmpty();
    }
}
