package io.github.yetounal.gsctl.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record DataStoreSpec(
        String name,
        String type,
        Boolean enabled,
        String description,
        Map<String, String> connection,
        List<LayerSpec> layers
) {
    public DataStoreSpec {
        type = (type == null || type.isBlank()) ? "postgis" : type;
        enabled = enabled == null ? Boolean.TRUE : enabled;
        connection = connection == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(connection));
        layers = layers == null ? List.of() : List.copyOf(layers);
    }

    public boolean isEnabled() {
        return Boolean.TRUE.equals(enabled);
    }
}
