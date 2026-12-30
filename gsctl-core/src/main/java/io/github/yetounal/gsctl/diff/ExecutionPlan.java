package io.github.yetounal.gsctl.diff;

import java.util.List;

public record ExecutionPlan(List<ResourceChange> changes) {

    public ExecutionPlan {
        changes = changes == null ? List.of() : List.copyOf(changes);
    }

    public boolean isEmpty() {
        return changes.isEmpty();
    }

    public long createCount() {
        return changes.stream().filter(c -> c.type() == ChangeType.CREATE).count();
    }

    public long updateCount() {
        return changes.stream().filter(c -> c.type() == ChangeType.UPDATE).count();
    }

    public long deleteCount() {
        return changes.stream().filter(c -> c.type() == ChangeType.DELETE).count();
    }
}
