package io.github.yetounal.gsctl.model;

import java.util.Objects;

public record ResourceId(
        ResourceKind kind,
        String workspace,
        String store,
        String name
) {
    public ResourceId {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(name, "name");
    }

    public static ResourceId workspace(String name) {
        return new ResourceId(ResourceKind.WORKSPACE, name, null, name);
    }

    public static ResourceId style(String workspace, String name) {
        return new ResourceId(ResourceKind.STYLE, workspace, null, name);
    }

    public static ResourceId datastore(String workspace, String name) {
        return new ResourceId(ResourceKind.DATASTORE, workspace, name, name);
    }

    public static ResourceId coveragestore(String workspace, String name) {
        return new ResourceId(ResourceKind.COVERAGESTORE, workspace, name, name);
    }

    public static ResourceId vectorLayer(String workspace, String datastore, String name) {
        return new ResourceId(ResourceKind.VECTOR_LAYER, workspace, datastore, name);
    }

    public static ResourceId rasterLayer(String workspace, String coveragestore, String name) {
        return new ResourceId(ResourceKind.RASTER_LAYER, workspace, coveragestore, name);
    }

    public String displayId() {
        return switch (kind) {
            case WORKSPACE -> "workspace/" + name;
            case STYLE -> "style/" + workspace + ":" + name;
            case DATASTORE -> "datastore/" + workspace + ":" + name;
            case COVERAGESTORE -> "coveragestore/" + workspace + ":" + name;
            case VECTOR_LAYER -> "layer/" + workspace + ":" + name + " (" + store + ")";
            case RASTER_LAYER -> "coverage/" + workspace + ":" + name + " (" + store + ")";
        };
    }
}
