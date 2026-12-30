package io.github.yetounal.gsctl.config;

import io.github.yetounal.gsctl.model.CoverageStoreSpec;
import io.github.yetounal.gsctl.model.DataStoreSpec;
import io.github.yetounal.gsctl.model.GeoServerConfig;
import io.github.yetounal.gsctl.model.LayerSpec;
import io.github.yetounal.gsctl.model.StyleSpec;
import io.github.yetounal.gsctl.model.WorkspaceSpec;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Validates declarative GeoServer configuration structure, env vars, style XML,
 * and referential integrity before running plan/apply.
 */
public final class ConfigValidator {

    private static final Set<String> SUPPORTED_STYLE_FORMATS = Set.of("sld", "css", "mbstyle");

    public ValidationResult validate(ConfigLoader.LoadedConfig loaded) {
        List<ValidationIssue> issues = new ArrayList<>();
        GeoServerConfig config = loaded.config();

        for (String missingVar : loaded.missingEnvVars()) {
            issues.add(ValidationIssue.error("env", "Missing required environment variable: ${" + missingVar + "}"));
        }

        if (!GeoServerConfig.CURRENT_API_VERSION.equals(config.apiVersion())) {
            issues.add(ValidationIssue.error("apiVersion",
                    "Unsupported apiVersion '" + config.apiVersion() + "'. Expected '" + GeoServerConfig.CURRENT_API_VERSION + "'"));
        }

        if (config.workspaces().isEmpty()) {
            issues.add(ValidationIssue.warning("workspaces", "No workspaces defined in configuration"));
        }

        Set<String> seenWorkspaces = new HashSet<>();
        int defaultWsCount = 0;

        for (int i = 0; i < config.workspaces().size(); i++) {
            WorkspaceSpec ws = config.workspaces().get(i);
            String wsPath = "workspaces[" + i + "]";

            if (isBlank(ws.name())) {
                issues.add(ValidationIssue.error(wsPath + ".name", "Workspace name must not be blank"));
                continue;
            }
            if (!seenWorkspaces.add(ws.name())) {
                issues.add(ValidationIssue.error(wsPath + ".name", "Duplicate workspace name: " + ws.name()));
            }
            if (ws.defaultWorkspace()) {
                defaultWsCount++;
            }

            Set<String> definedStyles = validateStyles(ws, wsPath, loaded.baseDir(), issues);
            validateDataStores(ws, wsPath, definedStyles, issues);
            validateCoverageStores(ws, wsPath, definedStyles, issues);
        }

        if (defaultWsCount > 1) {
            issues.add(ValidationIssue.error("workspaces", "At most one workspace may set defaultWorkspace: true"));
        }

        return new ValidationResult(issues);
    }

    private Set<String> validateStyles(WorkspaceSpec ws, String wsPath, Path baseDir, List<ValidationIssue> issues) {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < ws.styles().size(); i++) {
            StyleSpec style = ws.styles().get(i);
            String path = wsPath + ".styles[" + i + "]";
            if (isBlank(style.name())) {
                issues.add(ValidationIssue.error(path + ".name", "Style name must not be blank"));
                continue;
            }
            if (!seen.add(style.name())) {
                issues.add(ValidationIssue.error(path + ".name", "Duplicate style name in workspace '" + ws.name() + "': " + style.name()));
            }
            if (!SUPPORTED_STYLE_FORMATS.contains(style.format())) {
                issues.add(ValidationIssue.error(path + ".format",
                        "Unsupported style format '" + style.format() + "'. Supported: " + SUPPORTED_STYLE_FORMATS));
            }
            if (isBlank(style.file()) && isBlank(style.resolvedContent())) {
                issues.add(ValidationIssue.error(path + ".file", "Style '" + style.name() + "' must specify a 'file' path"));
            } else if (!isBlank(style.file()) && isBlank(style.resolvedContent())) {
                String expected = baseDir != null ? baseDir.resolve(style.file()).normalize().toString() : style.file();
                if (baseDir == null || !Files.isRegularFile(baseDir.resolve(style.file()))) {
                    issues.add(ValidationIssue.error(path + ".file", "Style file not found: " + expected));
                }
            } else if ("sld".equals(style.format()) && !isBlank(style.resolvedContent())) {
                validateSldXml(style.resolvedContent(), path, issues);
            }
        }
        return seen;
    }

    private void validateDataStores(WorkspaceSpec ws, String wsPath, Set<String> definedStyles, List<ValidationIssue> issues) {
        Set<String> seenStores = new HashSet<>();
        Set<String> seenLayers = new HashSet<>();

        for (int i = 0; i < ws.datastores().size(); i++) {
            DataStoreSpec ds = ws.datastores().get(i);
            String path = wsPath + ".datastores[" + i + "]";
            if (isBlank(ds.name())) {
                issues.add(ValidationIssue.error(path + ".name", "DataStore name must not be blank"));
                continue;
            }
            if (!seenStores.add(ds.name())) {
                issues.add(ValidationIssue.error(path + ".name", "Duplicate datastore name: " + ds.name()));
            }
            if ("postgis".equalsIgnoreCase(ds.type())) {
                requireConnParam(ds, "host", path, issues);
                requireConnParam(ds, "database", path, issues);
                requireConnParam(ds, "user", path, issues);
            }
            validateLayers(ds.layers(), path + ".layers", seenLayers, definedStyles, issues);
        }
    }

    private void validateCoverageStores(WorkspaceSpec ws, String wsPath, Set<String> definedStyles, List<ValidationIssue> issues) {
        Set<String> seenStores = new HashSet<>();
        Set<String> seenLayers = new HashSet<>();

        for (int i = 0; i < ws.coveragestores().size(); i++) {
            CoverageStoreSpec cs = ws.coveragestores().get(i);
            String path = wsPath + ".coveragestores[" + i + "]";
            if (isBlank(cs.name())) {
                issues.add(ValidationIssue.error(path + ".name", "CoverageStore name must not be blank"));
                continue;
            }
            if (!seenStores.add(cs.name())) {
                issues.add(ValidationIssue.error(path + ".name", "Duplicate coveragestore name: " + cs.name()));
            }
            if (isBlank(cs.url())) {
                issues.add(ValidationIssue.error(path + ".url", "CoverageStore '" + cs.name() + "' requires a 'url'"));
            }
            validateLayers(cs.layers(), path + ".layers", seenLayers, definedStyles, issues);
        }
    }

    private void validateLayers(List<LayerSpec> layers, String basePath, Set<String> seenLayers,
                                Set<String> definedStyles, List<ValidationIssue> issues) {
        for (int i = 0; i < layers.size(); i++) {
            LayerSpec layer = layers.get(i);
            String path = basePath + "[" + i + "]";
            if (isBlank(layer.name())) {
                issues.add(ValidationIssue.error(path + ".name", "Layer name must not be blank"));
                continue;
            }
            if (!seenLayers.add(layer.name())) {
                issues.add(ValidationIssue.error(path + ".name", "Duplicate layer name: " + layer.name()));
            }
            if (!isBlank(layer.defaultStyle()) && !definedStyles.contains(layer.defaultStyle())) {
                issues.add(ValidationIssue.warning(path + ".defaultStyle",
                        "Style '" + layer.defaultStyle() + "' is not declared in this workspace (assuming global/pre-existing GeoServer style)"));
            }
        }
    }

    private void requireConnParam(DataStoreSpec ds, String key, String path, List<ValidationIssue> issues) {
        if (isBlank(ds.connection().get(key))) {
            issues.add(ValidationIssue.error(path + ".connection." + key,
                    "PostGIS datastore '" + ds.name() + "' requires connection." + key));
        }
    }

    private void validateSldXml(String xml, String path, List<ValidationIssue> issues) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setNamespaceAware(true);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.parse(new InputSource(new StringReader(xml)));
        } catch (Exception e) {
            issues.add(ValidationIssue.error(path + ".file", "Invalid SLD XML: " + e.getMessage()));
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
