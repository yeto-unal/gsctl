package io.github.yetounal.gsctl.model;

/**
 * Resource kinds ordered by creation dependency order.
 * Deletion runs in reverse order.
 */
public enum ResourceKind {
    WORKSPACE(1, "workspace"),
    STYLE(2, "style"),
    DATASTORE(3, "datastore"),
    COVERAGESTORE(4, "coveragestore"),
    VECTOR_LAYER(5, "layer"),
    RASTER_LAYER(6, "coverage");

    private final int applyOrder;
    private final String label;

    ResourceKind(int applyOrder, String label) {
        this.applyOrder = applyOrder;
        this.label = label;
    }

    public int applyOrder() {
        return applyOrder;
    }

    public String label() {
        return label;
    }
}
