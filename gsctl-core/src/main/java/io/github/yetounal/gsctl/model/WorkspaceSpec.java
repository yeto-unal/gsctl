package io.github.yetounal.gsctl.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_EMPTY)
public record WorkspaceSpec(
        String name,
        boolean isolated,
        boolean defaultWorkspace,
        List<StyleSpec> styles,
        List<DataStoreSpec> datastores,
        List<CoverageStoreSpec> coveragestores
) {
    public WorkspaceSpec {
        styles = styles == null ? List.of() : List.copyOf(styles);
        datastores = datastores == null ? List.of() : List.copyOf(datastores);
        coveragestores = coveragestores == null ? List.of() : List.copyOf(coveragestores);
    }
}
