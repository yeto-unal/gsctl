package io.github.yetounal.gsctl.model;

import java.util.List;

/**
 * Root declarative configuration for a GeoServer instance or subset of workspaces.
 */
public record GeoServerConfig(
        String apiVersion,
        List<WorkspaceSpec> workspaces
) {
    public static final String CURRENT_API_VERSION = "gsctl/v1";

    public GeoServerConfig {
        apiVersion = apiVersion == null || apiVersion.isBlank() ? CURRENT_API_VERSION : apiVersion;
        workspaces = workspaces == null ? List.of() : List.copyOf(workspaces);
    }
}
