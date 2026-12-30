package io.github.yetounal.gsctl.diff;

import io.github.yetounal.gsctl.model.ResourceId;

import java.util.List;

public record ResourceChange(
        ResourceId id,
        ChangeType type,
        List<FieldChange> fieldChanges,
        Object desiredPayload
) {
    public ResourceChange {
        fieldChanges = fieldChanges == null ? List.of() : List.copyOf(fieldChanges);
    }
}
