package io.github.yetounal.gsctl.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.yetounal.gsctl.model.CoverageStoreSpec;
import io.github.yetounal.gsctl.model.DataStoreSpec;
import io.github.yetounal.gsctl.model.LayerSpec;
import io.github.yetounal.gsctl.model.StyleSpec;
import io.github.yetounal.gsctl.model.WorkspaceSpec;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Production java.net.http.HttpClient implementation of GeoServerClient.
 * Handles GeoServer REST JSON quirks (empty string collections, entry-array connectionParameters, etc.).
 */
public final class HttpGeoServerClient implements GeoServerClient {

    private static final String JSON = "application/json";
    private final String baseRestUrl;
    private final String basicAuthHeader;
    private final HttpClient http;
    private final ObjectMapper mapper;

    public HttpGeoServerClient(String geoserverUrl, String username, String password) {
        this(geoserverUrl, username, password, Duration.ofSeconds(30));
    }

    public HttpGeoServerClient(String geoserverUrl, String username, String password, Duration timeout) {
        String trimmed = geoserverUrl.endsWith("/") ? geoserverUrl.substring(0, geoserverUrl.length() - 1) : geoserverUrl;
        this.baseRestUrl = trimmed.endsWith("/rest") ? trimmed : trimmed + "/rest";
        String credentials = username + ":" + password;
        this.basicAuthHeader = "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(StandardCharsets.UTF_8));
        this.http = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .build();
        this.mapper = new ObjectMapper();
    }

    @Override
    public void ping() {
        HttpResponse<String> resp = send("GET", "/about/version.json", null, JSON, JSON);
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new GeoServerException(resp.statusCode(), "Failed to connect to GeoServer: " + resp.body());
        }
    }

    @Override
    public List<String> listWorkspaceNames() {
        JsonNode root = getJson("/workspaces.json").orElse(null);
        if (root == null) {
            return List.of();
        }
        return extractNamedArray(root, "workspaces", "workspace");
    }

    @Override
    public Optional<String> getDefaultWorkspaceName() {
        return getJson("/workspaces/default.json")
                .map(n -> n.path("workspace").path("name").asText(null))
                .filter(s -> s != null && !s.isBlank());
    }

    @Override
    public void setDefaultWorkspace(String workspaceName) {
        ObjectNode body = mapper.createObjectNode();
        body.putObject("workspace").put("name", workspaceName);
        expectSuccess(send("PUT", "/workspaces/default.json", body.toString(), JSON, JSON),
                "Failed to set default workspace to " + workspaceName);
    }

    @Override
    public Optional<WorkspaceSpec> getWorkspaceSnapshot(String workspaceName) {
        Optional<JsonNode> wsJson = getJson("/workspaces/" + enc(workspaceName) + ".json");
        if (wsJson.isEmpty()) {
            return Optional.empty();
        }
        JsonNode wsNode = wsJson.get().path("workspace");
        boolean isolated = wsNode.path("isolated").asBoolean(false);
        boolean isDefault = getDefaultWorkspaceName().map(workspaceName::equals).orElse(false);

        List<StyleSpec> styles = listStyles(workspaceName);
        List<DataStoreSpec> datastores = listDataStores(workspaceName);
        List<CoverageStoreSpec> coveragestores = listCoverageStores(workspaceName);

        return Optional.of(new WorkspaceSpec(workspaceName, isolated, isDefault, styles, datastores, coveragestores));
    }

    @Override
    public void createWorkspace(WorkspaceSpec spec) {
        ObjectNode body = mapper.createObjectNode();
        ObjectNode ws = body.putObject("workspace");
        ws.put("name", spec.name());
        ws.put("isolated", spec.isolated());
        expectSuccess(send("POST", "/workspaces.json", body.toString(), JSON, JSON),
                "Failed to create workspace " + spec.name());
        if (spec.defaultWorkspace()) {
            setDefaultWorkspace(spec.name());
        }
    }

    @Override
    public void updateWorkspace(WorkspaceSpec spec) {
        ObjectNode body = mapper.createObjectNode();
        ObjectNode ws = body.putObject("workspace");
        ws.put("name", spec.name());
        ws.put("isolated", spec.isolated());
        expectSuccess(send("PUT", "/workspaces/" + enc(spec.name()) + ".json", body.toString(), JSON, JSON),
                "Failed to update workspace " + spec.name());
        if (spec.defaultWorkspace()) {
            setDefaultWorkspace(spec.name());
        }
    }

    @Override
    public void deleteWorkspace(String workspaceName, boolean recurse) {
        expectSuccess(send("DELETE", "/workspaces/" + enc(workspaceName) + "?recurse=" + recurse, null, JSON, JSON),
                "Failed to delete workspace " + workspaceName);
    }

    private List<StyleSpec> listStyles(String workspace) {
        JsonNode root = getJson("/workspaces/" + enc(workspace) + "/styles.json").orElse(null);
        if (root == null) {
            return List.of();
        }
        List<String> names = extractNamedArray(root, "styles", "style");
        List<StyleSpec> result = new ArrayList<>();
        for (String name : names) {
            Optional<JsonNode> meta = getJson("/workspaces/" + enc(workspace) + "/styles/" + enc(name) + ".json");
            String format = meta.map(m -> m.path("style").path("format").asText("sld")).orElse("sld");
            String content = getStyleContent(workspace, name, format).orElse("");
            result.add(new StyleSpec(name, "styles/" + workspace + "/" + name + "." + extensionFor(format), format, content));
        }
        return result;
    }

    private Optional<String> getStyleContent(String workspace, String styleName, String format) {
        String accept = contentTypeForStyle(format);
        String ext = extensionFor(format);
        HttpResponse<String> resp = send("GET", "/workspaces/" + enc(workspace) + "/styles/" + enc(styleName) + "." + ext,
                null, null, accept);
        if (resp.statusCode() == 404) {
            return Optional.empty();
        }
        expectSuccess(resp, "Failed to read style content for " + workspace + ":" + styleName);
        return Optional.ofNullable(resp.body());
    }

    @Override
    public void createStyle(String workspace, StyleSpec spec) {
        if (spec.resolvedContent() != null && !spec.resolvedContent().isBlank()) {
            String contentType = contentTypeForStyle(spec.format());
            expectSuccess(send("POST", "/workspaces/" + enc(workspace) + "/styles?name=" + enc(spec.name()) + "&raw=true",
                    spec.resolvedContent(), contentType, JSON),
                    "Failed to create style " + workspace + ":" + spec.name());
            return;
        }

        ObjectNode body = mapper.createObjectNode();
        ObjectNode style = body.putObject("style");
        style.put("name", spec.name());
        style.put("filename", spec.name() + "." + extensionFor(spec.format()));
        expectSuccess(send("POST", "/workspaces/" + enc(workspace) + "/styles", body.toString(), JSON, JSON),
                "Failed to create style metadata " + workspace + ":" + spec.name());
    }

    @Override
    public void updateStyle(String workspace, StyleSpec spec) {
        String contentType = contentTypeForStyle(spec.format());
        String content = spec.resolvedContent() == null ? "" : spec.resolvedContent();
        expectSuccess(send("PUT", "/workspaces/" + enc(workspace) + "/styles/" + enc(spec.name()) + "?raw=true",
                content, contentType, JSON),
                "Failed to upload style content " + workspace + ":" + spec.name());
    }

    @Override
    public void deleteStyle(String workspace, String styleName) {
        expectSuccess(send("DELETE", "/workspaces/" + enc(workspace) + "/styles/" + enc(styleName) + "?purge=true&recurse=true",
                null, JSON, JSON),
                "Failed to delete style " + workspace + ":" + styleName);
    }

    private List<DataStoreSpec> listDataStores(String workspace) {
        JsonNode root = getJson("/workspaces/" + enc(workspace) + "/datastores.json").orElse(null);
        if (root == null) {
            return List.of();
        }
        List<String> names = extractNamedArray(root, "dataStores", "dataStore");
        List<DataStoreSpec> stores = new ArrayList<>();
        for (String name : names) {
            Optional<JsonNode> dsJson = getJson("/workspaces/" + enc(workspace) + "/datastores/" + enc(name) + ".json");
            if (dsJson.isEmpty()) {
                continue;
            }
            JsonNode ds = dsJson.get().path("dataStore");
            boolean enabled = ds.path("enabled").asBoolean(true);
            String description = ds.path("description").asText(null);
            Map<String, String> conn = parseConnectionParameters(ds.path("connectionParameters"));
            String type = conn.remove("dbtype");
            if (type == null || type.isBlank()) {
                type = ds.path("type").asText("postgis");
            }
            // Normalize GeoServer's 'passwd' key back to 'password'
            if (conn.containsKey("passwd")) {
                conn.put("password", conn.remove("passwd"));
            }
            List<LayerSpec> layers = listFeatureTypes(workspace, name);
            stores.add(new DataStoreSpec(name, type, enabled, description, conn, layers));
        }
        return stores;
    }

    @Override
    public void createDataStore(String workspace, DataStoreSpec spec) {
        ObjectNode body = buildDataStorePayload(spec);
        expectSuccess(send("POST", "/workspaces/" + enc(workspace) + "/datastores.json", body.toString(), JSON, JSON),
                "Failed to create datastore " + workspace + ":" + spec.name());
    }

    @Override
    public void updateDataStore(String workspace, DataStoreSpec spec) {
        ObjectNode body = buildDataStorePayload(spec);
        expectSuccess(send("PUT", "/workspaces/" + enc(workspace) + "/datastores/" + enc(spec.name()) + ".json",
                body.toString(), JSON, JSON),
                "Failed to update datastore " + workspace + ":" + spec.name());
    }

    @Override
    public void deleteDataStore(String workspace, String datastoreName, boolean recurse) {
        expectSuccess(send("DELETE", "/workspaces/" + enc(workspace) + "/datastores/" + enc(datastoreName) + "?recurse=" + recurse,
                null, JSON, JSON),
                "Failed to delete datastore " + workspace + ":" + datastoreName);
    }

    private ObjectNode buildDataStorePayload(DataStoreSpec spec) {
        ObjectNode root = mapper.createObjectNode();
        ObjectNode ds = root.putObject("dataStore");
        ds.put("name", spec.name());
        ds.put("enabled", spec.isEnabled());
        if (spec.description() != null) {
            ds.put("description", spec.description());
        }
        ObjectNode connParams = ds.putObject("connectionParameters");
        ArrayNode entries = connParams.putArray("entry");
        addEntry(entries, "dbtype", spec.type());
        for (Map.Entry<String, String> e : spec.connection().entrySet()) {
            String key = "password".equals(e.getKey()) ? "passwd" : e.getKey();
            addEntry(entries, key, e.getValue());
        }
        return root;
    }

    private List<CoverageStoreSpec> listCoverageStores(String workspace) {
        JsonNode root = getJson("/workspaces/" + enc(workspace) + "/coveragestores.json").orElse(null);
        if (root == null) {
            return List.of();
        }
        List<String> names = extractNamedArray(root, "coverageStores", "coverageStore");
        List<CoverageStoreSpec> stores = new ArrayList<>();
        for (String name : names) {
            Optional<JsonNode> csJson = getJson("/workspaces/" + enc(workspace) + "/coveragestores/" + enc(name) + ".json");
            if (csJson.isEmpty()) {
                continue;
            }
            JsonNode cs = csJson.get().path("coverageStore");
            String type = cs.path("type").asText("GeoTIFF");
            String url = cs.path("url").asText("");
            boolean enabled = cs.path("enabled").asBoolean(true);
            String description = cs.path("description").asText(null);
            List<LayerSpec> layers = listCoverages(workspace, name);
            stores.add(new CoverageStoreSpec(name, type, url, enabled, description, layers));
        }
        return stores;
    }

    @Override
    public void createCoverageStore(String workspace, CoverageStoreSpec spec) {
        ObjectNode body = buildCoverageStorePayload(workspace, spec);
        expectSuccess(send("POST", "/workspaces/" + enc(workspace) + "/coveragestores.json", body.toString(), JSON, JSON),
                "Failed to create coveragestore " + workspace + ":" + spec.name());
    }

    @Override
    public void updateCoverageStore(String workspace, CoverageStoreSpec spec) {
        ObjectNode body = buildCoverageStorePayload(workspace, spec);
        expectSuccess(send("PUT", "/workspaces/" + enc(workspace) + "/coveragestores/" + enc(spec.name()) + ".json",
                body.toString(), JSON, JSON),
                "Failed to update coveragestore " + workspace + ":" + spec.name());
    }

    @Override
    public void deleteCoverageStore(String workspace, String coveragestoreName, boolean recurse) {
        expectSuccess(send("DELETE", "/workspaces/" + enc(workspace) + "/coveragestores/" + enc(coveragestoreName) + "?recurse=" + recurse,
                null, JSON, JSON),
                "Failed to delete coveragestore " + workspace + ":" + coveragestoreName);
    }

    private ObjectNode buildCoverageStorePayload(String workspace, CoverageStoreSpec spec) {
        ObjectNode root = mapper.createObjectNode();
        ObjectNode cs = root.putObject("coverageStore");
        cs.put("name", spec.name());
        cs.put("type", spec.type());
        cs.put("url", spec.url());
        cs.put("enabled", spec.isEnabled());
        if (spec.description() != null) {
            cs.put("description", spec.description());
        }
        cs.putObject("workspace").put("name", workspace);
        return root;
    }

    private List<LayerSpec> listFeatureTypes(String workspace, String datastore) {
        JsonNode root = getJson("/workspaces/" + enc(workspace) + "/datastores/" + enc(datastore) + "/featuretypes.json").orElse(null);
        if (root == null) {
            return List.of();
        }
        List<String> names = extractNamedArray(root, "featureTypes", "featureType");
        List<LayerSpec> layers = new ArrayList<>();
        for (String name : names) {
            Optional<JsonNode> ftJson = getJson("/workspaces/" + enc(workspace) + "/datastores/" + enc(datastore) + "/featuretypes/" + enc(name) + ".json");
            if (ftJson.isEmpty()) {
                continue;
            }
            JsonNode ft = ftJson.get().path("featureType");
            layers.add(parseLayerNode(workspace, ft));
        }
        return layers;
    }

    @Override
    public void createFeatureType(String workspace, String datastore, LayerSpec spec) {
        ObjectNode body = buildResourceLayerPayload("featureType", spec);
        expectSuccess(send("POST", "/workspaces/" + enc(workspace) + "/datastores/" + enc(datastore) + "/featuretypes.json",
                body.toString(), JSON, JSON),
                "Failed to create featureType " + workspace + ":" + spec.name());
        if (spec.defaultStyle() != null && !spec.defaultStyle().isBlank()) {
            setLayerDefaultStyle(workspace, spec.name(), spec.defaultStyle());
        }
    }

    @Override
    public void updateFeatureType(String workspace, String datastore, LayerSpec spec) {
        ObjectNode body = buildResourceLayerPayload("featureType", spec);
        expectSuccess(send("PUT", "/workspaces/" + enc(workspace) + "/datastores/" + enc(datastore) + "/featuretypes/" + enc(spec.name()) + ".json",
                body.toString(), JSON, JSON),
                "Failed to update featureType " + workspace + ":" + spec.name());
        if (spec.defaultStyle() != null && !spec.defaultStyle().isBlank()) {
            setLayerDefaultStyle(workspace, spec.name(), spec.defaultStyle());
        }
    }

    @Override
    public void deleteFeatureType(String workspace, String datastore, String layerName, boolean recurse) {
        expectSuccess(send("DELETE", "/workspaces/" + enc(workspace) + "/datastores/" + enc(datastore) + "/featuretypes/" + enc(layerName) + "?recurse=" + recurse,
                null, JSON, JSON),
                "Failed to delete featureType " + workspace + ":" + layerName);
    }

    private List<LayerSpec> listCoverages(String workspace, String coveragestore) {
        JsonNode root = getJson("/workspaces/" + enc(workspace) + "/coveragestores/" + enc(coveragestore) + "/coverages.json").orElse(null);
        if (root == null) {
            return List.of();
        }
        List<String> names = extractNamedArray(root, "coverages", "coverage");
        List<LayerSpec> layers = new ArrayList<>();
        for (String name : names) {
            Optional<JsonNode> cJson = getJson("/workspaces/" + enc(workspace) + "/coveragestores/" + enc(coveragestore) + "/coverages/" + enc(name) + ".json");
            if (cJson.isEmpty()) {
                continue;
            }
            layers.add(parseLayerNode(workspace, cJson.get().path("coverage")));
        }
        return layers;
    }

    @Override
    public void createCoverage(String workspace, String coveragestore, LayerSpec spec) {
        ObjectNode body = buildResourceLayerPayload("coverage", spec);
        expectSuccess(send("POST", "/workspaces/" + enc(workspace) + "/coveragestores/" + enc(coveragestore) + "/coverages.json",
                body.toString(), JSON, JSON),
                "Failed to create coverage " + workspace + ":" + spec.name());
        if (spec.defaultStyle() != null && !spec.defaultStyle().isBlank()) {
            setLayerDefaultStyle(workspace, spec.name(), spec.defaultStyle());
        }
    }

    @Override
    public void updateCoverage(String workspace, String coveragestore, LayerSpec spec) {
        ObjectNode body = buildResourceLayerPayload("coverage", spec);
        expectSuccess(send("PUT", "/workspaces/" + enc(workspace) + "/coveragestores/" + enc(coveragestore) + "/coverages/" + enc(spec.name()) + ".json",
                body.toString(), JSON, JSON),
                "Failed to update coverage " + workspace + ":" + spec.name());
        if (spec.defaultStyle() != null && !spec.defaultStyle().isBlank()) {
            setLayerDefaultStyle(workspace, spec.name(), spec.defaultStyle());
        }
    }

    @Override
    public void deleteCoverage(String workspace, String coveragestore, String layerName, boolean recurse) {
        expectSuccess(send("DELETE", "/workspaces/" + enc(workspace) + "/coveragestores/" + enc(coveragestore) + "/coverages/" + enc(layerName) + "?recurse=" + recurse,
                null, JSON, JSON),
                "Failed to delete coverage " + workspace + ":" + layerName);
    }

    @Override
    public void setLayerDefaultStyle(String workspace, String layerName, String styleName) {
        ObjectNode root = mapper.createObjectNode();
        ObjectNode layer = root.putObject("layer");
        ObjectNode style = layer.putObject("defaultStyle");
        style.put("name", styleName);
        expectSuccess(send("PUT", "/layers/" + enc(workspace) + ":" + enc(layerName) + ".json",
                root.toString(), JSON, JSON),
                "Failed to set defaultStyle '" + styleName + "' on layer " + workspace + ":" + layerName);
    }

    private LayerSpec parseLayerNode(String workspace, JsonNode node) {
        String name = node.path("name").asText();
        String nativeName = node.path("nativeName").asText(name);
        String title = node.path("title").asText(name);
        String abstractText = node.path("abstract").asText(null);
        String srs = node.path("srs").asText(null);
        boolean enabled = node.path("enabled").asBoolean(true);
        boolean advertised = node.path("advertised").asBoolean(true);
        String defaultStyle = getLayerDefaultStyle(workspace, name).orElse(null);
        return new LayerSpec(name, nativeName, title, abstractText, srs, enabled, advertised, defaultStyle);
    }

    private Optional<String> getLayerDefaultStyle(String workspace, String layerName) {
        return getJson("/layers/" + enc(workspace) + ":" + enc(layerName) + ".json")
                .map(n -> n.path("layer").path("defaultStyle").path("name").asText(null))
                .filter(s -> s != null && !s.isBlank())
                .map(s -> s.contains(":") ? s.substring(s.indexOf(':') + 1) : s);
    }

    private ObjectNode buildResourceLayerPayload(String rootKey, LayerSpec spec) {
        ObjectNode root = mapper.createObjectNode();
        ObjectNode node = root.putObject(rootKey);
        node.put("name", spec.name());
        node.put("nativeName", spec.nativeName());
        node.put("title", spec.title());
        if (spec.abstractText() != null) {
            node.put("abstract", spec.abstractText());
        }
        if (spec.srs() != null) {
            node.put("srs", spec.srs());
        }
        node.put("enabled", spec.isEnabled());
        node.put("advertised", spec.isAdvertised());
        return root;
    }

    private Optional<JsonNode> getJson(String path) {
        HttpResponse<String> resp = send("GET", path, null, null, JSON);
        if (resp.statusCode() == 404) {
            return Optional.empty();
        }
        expectSuccess(resp, "GET " + path + " failed");
        if (resp.body() == null || resp.body().isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(mapper.readTree(resp.body()));
        } catch (IOException e) {
            throw new GeoServerException("Failed to parse JSON response from " + path, e);
        }
    }

    private HttpResponse<String> send(String method, String path, String body, String contentType, String accept) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(baseRestUrl + path))
                    .header("Authorization", basicAuthHeader);
            if (accept != null) {
                builder.header("Accept", accept);
            }
            if (contentType != null) {
                builder.header("Content-Type", contentType);
            }
            HttpRequest.BodyPublisher publisher = body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8);
            builder.method(method, publisher);

            return http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GeoServerException("Interrupted during " + method + " " + path, e);
        } catch (IOException e) {
            throw new GeoServerException("HTTP error during " + method + " " + path + ": " + e.getMessage(), e);
        }
    }

    private static void expectSuccess(HttpResponse<String> resp, String errorPrefix) {
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new GeoServerException(resp.statusCode(), errorPrefix + " — " + resp.body());
        }
    }

    private static List<String> extractNamedArray(JsonNode root, String containerKey, String itemKey) {
        JsonNode container = root.path(containerKey);
        if (container.isMissingNode() || container.isNull() || container.isTextual()) {
            return List.of();
        }
        JsonNode items = container.path(itemKey);
        if (!items.isArray()) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        for (JsonNode item : items) {
            String name = item.path("name").asText(null);
            if (name != null && !name.isBlank()) {
                names.add(name);
            }
        }
        return names;
    }

    private static Map<String, String> parseConnectionParameters(JsonNode connParams) {
        Map<String, String> map = new LinkedHashMap<>();
        JsonNode entries = connParams.path("entry");
        if (entries.isArray()) {
            for (JsonNode entry : entries) {
                String key = entry.path("@key").asText(null);
                String val = entry.path("$").asText("");
                if (key != null && !key.isBlank()) {
                    map.put(key, val);
                }
            }
        }
        return map;
    }

    private static void addEntry(ArrayNode entries, String key, String value) {
        ObjectNode entry = entries.addObject();
        entry.put("@key", key);
        entry.put("$", value == null ? "" : value);
    }

    private static String contentTypeForStyle(String format) {
        return switch (format == null ? "sld" : format.toLowerCase()) {
            case "css" -> "application/vnd.geoserver.geocss+css";
            case "mbstyle" -> "application/vnd.geoserver.mbstyle+json";
            default -> "application/vnd.ogc.sld+xml";
        };
    }

    private static String extensionFor(String format) {
        return switch (format == null ? "sld" : format.toLowerCase()) {
            case "css" -> "css";
            case "mbstyle" -> "json";
            default -> "sld";
        };
    }

    private static String enc(String segment) {
        return URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
