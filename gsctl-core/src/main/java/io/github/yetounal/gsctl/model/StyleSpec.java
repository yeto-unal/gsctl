package io.github.yetounal.gsctl.model;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record StyleSpec(
        String name,
        String file,
        String format,
        @JsonIgnore String resolvedContent
) {
    public StyleSpec {
        format = (format == null || format.isBlank()) ? "sld" : format.toLowerCase();
    }

    public StyleSpec(String name, String file, String format) {
        this(name, file, format, null);
    }

    public StyleSpec withResolvedContent(String content) {
        return new StyleSpec(name, file, format, content);
    }
}
