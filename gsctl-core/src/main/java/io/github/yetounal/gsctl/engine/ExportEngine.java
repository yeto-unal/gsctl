package io.github.yetounal.gsctl.engine;

import io.github.yetounal.gsctl.client.GeoServerClient;
import io.github.yetounal.gsctl.config.ConfigLoader;
import io.github.yetounal.gsctl.config.EnvSubstitutor;
import io.github.yetounal.gsctl.model.DataStoreSpec;
import io.github.yetounal.gsctl.model.GeoServerConfig;
import io.github.yetounal.gsctl.model.StyleSpec;
import io.github.yetounal.gsctl.model.WorkspaceSpec;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Reverse-engineers a live GeoServer instance (or selected workspaces) into
 * declarative YAML + external style files, automatically replacing secrets
 * with environment variable placeholders.
 */
public final class ExportEngine {

    private final ConfigLoader configLoader;

    public ExportEngine(ConfigLoader configLoader) {
        this.configLoader = configLoader;
    }

    public record ExportResult(Path configFile, List<Path> styleFiles, int workspaceCount) {
    }

    public ExportResult export(GeoServerClient client, List<String> workspaceFilter, Path outputFile) throws IOException {
        Path normalizedOut = outputFile.toAbsolutePath().normalize();
        Path baseDir = normalizedOut.getParent();
        if (baseDir != null) {
            Files.createDirectories(baseDir);
        }

        List<String> targetWorkspaces = (workspaceFilter == null || workspaceFilter.isEmpty())
                ? client.listWorkspaceNames()
                : workspaceFilter;

        List<WorkspaceSpec> exportedWorkspaces = new ArrayList<>();
        List<Path> writtenStyleFiles = new ArrayList<>();

        for (String wsName : targetWorkspaces) {
            Optional<WorkspaceSpec> snapOpt = client.getWorkspaceSnapshot(wsName);
            if (snapOpt.isEmpty()) {
                continue;
            }
            WorkspaceSpec snap = snapOpt.get();

            // Write style files to disk
            for (StyleSpec style : snap.styles()) {
                if (style.file() != null && style.resolvedContent() != null && baseDir != null) {
                    Path stylePath = baseDir.resolve(style.file()).normalize();
                    Files.createDirectories(stylePath.getParent());
                    Files.writeString(stylePath, style.resolvedContent(), StandardCharsets.UTF_8);
                    writtenStyleFiles.add(stylePath);
                }
            }

            // Sanitize datastore secrets into ${ENV_VAR} placeholders
            List<DataStoreSpec> sanitizedStores = snap.datastores().stream()
                    .map(ds -> sanitizeDataStore(wsName, ds))
                    .toList();

            exportedWorkspaces.add(new WorkspaceSpec(
                    snap.name(),
                    snap.isolated(),
                    snap.defaultWorkspace(),
                    snap.styles(),
                    sanitizedStores,
                    snap.coveragestores()
            ));
        }

        GeoServerConfig config = new GeoServerConfig(GeoServerConfig.CURRENT_API_VERSION, exportedWorkspaces);
        String yaml = configLoader.toYaml(config);
        Files.writeString(normalizedOut, yaml, StandardCharsets.UTF_8);

        return new ExportResult(normalizedOut, writtenStyleFiles, exportedWorkspaces.size());
    }

    private static DataStoreSpec sanitizeDataStore(String workspace, DataStoreSpec ds) {
        Map<String, String> cleanConn = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : ds.connection().entrySet()) {
            String key = e.getKey();
            if ("namespace".equalsIgnoreCase(key)) {
                continue; // GeoServer auto-populates namespace from workspace
            }
            if (EnvSubstitutor.isSecretKey(key)) {
                String envVar = toEnvVar(workspace + "_" + ds.name() + "_" + key);
                cleanConn.put(key, "${" + envVar + "}");
            } else {
                cleanConn.put(key, e.getValue());
            }
        }
        return new DataStoreSpec(ds.name(), ds.type(), ds.enabled(), ds.description(), cleanConn, ds.layers());
    }

    private static String toEnvVar(String raw) {
        return raw.replaceAll("[^A-Za-z0-9]+", "_").toUpperCase(Locale.ROOT);
    }
}
