package io.github.yetounal.gsctl.config;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.fasterxml.jackson.dataformat.yaml.YAMLGenerator;
import io.github.yetounal.gsctl.model.GeoServerConfig;
import io.github.yetounal.gsctl.model.StyleSpec;
import io.github.yetounal.gsctl.model.WorkspaceSpec;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Loads and writes declarative GeoServer YAML configurations, resolving
 * environment placeholders and external style files relative to the config path.
 */
public final class ConfigLoader {

    private final ObjectMapper yamlMapper;

    public ConfigLoader() {
        YAMLFactory factory = YAMLFactory.builder()
                .disable(YAMLGenerator.Feature.WRITE_DOC_START_MARKER)
                .enable(YAMLGenerator.Feature.MINIMIZE_QUOTES)
                .build();
        this.yamlMapper = new ObjectMapper(factory)
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    public record LoadedConfig(GeoServerConfig config, List<String> missingEnvVars, Path baseDir) {
    }

    public LoadedConfig load(Path configFile) throws IOException {
        return load(configFile, System.getenv());
    }

    public LoadedConfig load(Path configFile, Map<String, String> env) throws IOException {
        Path normalized = configFile.toAbsolutePath().normalize();
        Path baseDir = normalized.getParent();
        String rawYaml = Files.readString(normalized, StandardCharsets.UTF_8);

        EnvSubstitutor.SubstitutionResult sub = EnvSubstitutor.substitute(rawYaml, env);
        GeoServerConfig rawConfig = yamlMapper.readValue(sub.resolved(), GeoServerConfig.class);
        GeoServerConfig resolvedConfig = resolveStyleContents(rawConfig, baseDir);
        return new LoadedConfig(resolvedConfig, sub.missingVariables(), baseDir);
    }

    public LoadedConfig loadFromString(String rawYaml, Path baseDir, Map<String, String> env) throws IOException {
        EnvSubstitutor.SubstitutionResult sub = EnvSubstitutor.substitute(rawYaml, env);
        GeoServerConfig rawConfig = yamlMapper.readValue(sub.resolved(), GeoServerConfig.class);
        GeoServerConfig resolvedConfig = resolveStyleContents(rawConfig, baseDir);
        return new LoadedConfig(resolvedConfig, sub.missingVariables(), baseDir);
    }

    public String toYaml(GeoServerConfig config) throws IOException {
        return yamlMapper.writeValueAsString(config);
    }

    private GeoServerConfig resolveStyleContents(GeoServerConfig config, Path baseDir) throws IOException {
        if (baseDir == null) {
            return config;
        }
        List<WorkspaceSpec> updatedWorkspaces = new ArrayList<>();
        for (WorkspaceSpec ws : config.workspaces()) {
            List<StyleSpec> updatedStyles = new ArrayList<>();
            for (StyleSpec style : ws.styles()) {
                if (style.file() != null && !style.file().isBlank()) {
                    Path stylePath = baseDir.resolve(style.file()).normalize();
                    if (Files.isRegularFile(stylePath)) {
                        String content = Files.readString(stylePath, StandardCharsets.UTF_8);
                        updatedStyles.add(style.withResolvedContent(content));
                    } else {
                        updatedStyles.add(style);
                    }
                } else {
                    updatedStyles.add(style);
                }
            }
            updatedWorkspaces.add(new WorkspaceSpec(
                    ws.name(),
                    ws.isolated(),
                    ws.defaultWorkspace(),
                    updatedStyles,
                    ws.datastores(),
                    ws.coveragestores()
            ));
        }
        return new GeoServerConfig(config.apiVersion(), updatedWorkspaces);
    }
}
