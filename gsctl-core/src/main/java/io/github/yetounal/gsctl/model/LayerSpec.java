package io.github.yetounal.gsctl.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record LayerSpec(
        String name,
        String nativeName,
        String title,
        @JsonProperty("abstract") String abstractText,
        String srs,
        Boolean enabled,
        Boolean advertised,
        String defaultStyle
) {
    public LayerSpec {
        nativeName = (nativeName == null || nativeName.isBlank()) ? name : nativeName;
        title = (title == null || title.isBlank()) ? name : title;
        enabled = enabled == null ? Boolean.TRUE : enabled;
        advertised = advertised == null ? Boolean.TRUE : advertised;
    }

    public boolean isEnabled() {
        return Boolean.TRUE.equals(enabled);
    }

    public boolean isAdvertised() {
        return Boolean.TRUE.equals(advertised);
    }
}
