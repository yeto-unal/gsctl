package io.github.yetounal.gsctl.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record CoverageStoreSpec(
        String name,
        String type,
        String url,
        Boolean enabled,
        String description,
        List<LayerSpec> layers
) {
    public CoverageStoreSpec {
        type = (type == null || type.isBlank()) ? "GeoTIFF" : type;
        enabled = enabled == null ? Boolean.TRUE : enabled;
        layers = layers == null ? List.of() : List.copyOf(layers);
    }

    public boolean isEnabled() {
        return Boolean.TRUE.equals(enabled);
    }
}
