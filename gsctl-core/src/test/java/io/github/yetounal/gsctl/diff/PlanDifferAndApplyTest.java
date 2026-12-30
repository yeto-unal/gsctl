package io.github.yetounal.gsctl.diff;

import io.github.yetounal.gsctl.client.GeoServerClient;
import io.github.yetounal.gsctl.config.ConfigLoader;
import io.github.yetounal.gsctl.engine.ApplyEngine;
import io.github.yetounal.gsctl.engine.ApplyResult;
import io.github.yetounal.gsctl.engine.ExportEngine;
import io.github.yetounal.gsctl.model.CoverageStoreSpec;
import io.github.yetounal.gsctl.model.DataStoreSpec;
import io.github.yetounal.gsctl.model.GeoServerConfig;
import io.github.yetounal.gsctl.model.LayerSpec;
import io.github.yetounal.gsctl.model.ResourceKind;
import io.github.yetounal.gsctl.model.StyleSpec;
import io.github.yetounal.gsctl.model.WorkspaceSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class PlanDifferAndApplyTest {

    @Test
    void createsInDependencyOrderAndIsIdempotentOnSecondPlan() {
        InMemoryGeoServerClient client = new InMemoryGeoServerClient();

        StyleSpec style = new StyleSpec("radar_style", "styles/radar.sld", "sld", "<sld>v1</sld>\n");
        LayerSpec vectorLayer = new LayerSpec("radar_sites", "radar_sites", "Radar Sites", "desc", "EPSG:4326", true, true, "radar_style");
        DataStoreSpec ds = new DataStoreSpec("postgis_main", "postgis", true, "Main PG",
                Map.of("host", "localhost", "port", "5432", "database", "gisdb", "user", "gis", "password", "secret"),
                List.of(vectorLayer));
        LayerSpec rasterLayer = new LayerSpec("dem", "dem", "Turkey DEM", null, "EPSG:4326", true, true, "radar_style");
        CoverageStoreSpec cs = new CoverageStoreSpec("dem_store", "GeoTIFF", "file:data/dem.tif", true, null, List.of(rasterLayer));
        WorkspaceSpec ws = new WorkspaceSpec("defense_gis", false, true, List.of(style), List.of(ds), List.of(cs));
        GeoServerConfig desired = new GeoServerConfig("gsctl/v1", List.of(ws));

        PlanDiffer differ = new PlanDiffer();
        ExecutionPlan firstPlan = differ.plan(desired, client, false);

        assertThat(firstPlan.createCount()).isEqualTo(6);
        assertThat(firstPlan.changes().stream().map(c -> c.id().kind()).toList()).containsExactly(
                ResourceKind.WORKSPACE,
                ResourceKind.STYLE,
                ResourceKind.DATASTORE,
                ResourceKind.COVERAGESTORE,
                ResourceKind.VECTOR_LAYER,
                ResourceKind.RASTER_LAYER
        );

        // Secrets must be masked in the plan diff
        ResourceChange dsCreate = firstPlan.changes().stream()
                .filter(c -> c.id().kind() == ResourceKind.DATASTORE).findFirst().orElseThrow();
        assertThat(dsCreate.fieldChanges())
                .anySatisfy(fc -> {
                    assertThat(fc.field()).isEqualTo("connection.password");
                    assertThat(fc.after()).isEqualTo("********");
                });

        ApplyResult applyResult = new ApplyEngine().apply(firstPlan, client, false);
        assertThat(applyResult.isSuccess()).isTrue();
        assertThat(applyResult.applied()).hasSize(6);

        // Simulate GeoServer returning crypt1 encrypted password, CRLF style endings, and extra server defaults
        client.simulateGeoServerServerNormalization("defense_gis", "postgis_main", "radar_style");

        // Second plan must detect ZERO changes (true idempotency)
        ExecutionPlan secondPlan = differ.plan(desired, client, false);
        assertThat(secondPlan.isEmpty()).isTrue();
    }

    @Test
    void detectsUpdatesAndPrunesInReverseDependencyOrder() {
        InMemoryGeoServerClient client = new InMemoryGeoServerClient();
        LayerSpec l1 = new LayerSpec("layer1", "layer1", "Old Title", null, "EPSG:4326", true, true, null);
        LayerSpec l2 = new LayerSpec("obsolete", "obsolete", "Obsolete", null, "EPSG:4326", true, true, null);
        DataStoreSpec ds = new DataStoreSpec("pg", "postgis", true, null, Map.of("host", "localhost"), List.of(l1, l2));
        WorkspaceSpec liveWs = new WorkspaceSpec("ws", false, false, List.of(), List.of(ds), List.of());
        client.seedWorkspace(liveWs);

        LayerSpec l1Updated = new LayerSpec("layer1", "layer1", "New Title", null, "EPSG:4326", true, true, null);
        DataStoreSpec dsDesired = new DataStoreSpec("pg", "postgis", true, null, Map.of("host", "localhost"), List.of(l1Updated));
        GeoServerConfig desired = new GeoServerConfig("gsctl/v1", List.of(
                new WorkspaceSpec("ws", false, false, List.of(), List.of(dsDesired), List.of())
        ));

        ExecutionPlan planWithoutPrune = new PlanDiffer().plan(desired, client, false);
        assertThat(planWithoutPrune.updateCount()).isEqualTo(1);
        assertThat(planWithoutPrune.deleteCount()).isZero();

        ExecutionPlan planWithPrune = new PlanDiffer().plan(desired, client, true);
        assertThat(planWithPrune.updateCount()).isEqualTo(1);
        assertThat(planWithPrune.deleteCount()).isEqualTo(1);
        assertThat(planWithPrune.changes().getLast().type()).isEqualTo(ChangeType.DELETE);
        assertThat(planWithPrune.changes().getLast().id().name()).isEqualTo("obsolete");
    }

    @Test
    void exportsWorkspaceSanitizingSecretsAndWritingStyleFiles(@TempDir Path tempDir) throws Exception {
        InMemoryGeoServerClient client = new InMemoryGeoServerClient();
        StyleSpec style = new StyleSpec("heat", "styles/ops/heat.sld", "sld", "<StyledLayerDescriptor/>");
        DataStoreSpec ds = new DataStoreSpec("pg_main", "postgis", true, null,
                Map.of("host", "db.local", "password", "crypt1:abcdef", "namespace", "http://ops"), List.of());
        client.seedWorkspace(new WorkspaceSpec("ops", false, true, List.of(style), List.of(ds), List.of()));

        Path outYaml = tempDir.resolve("geoserver.yaml");
        ExportEngine.ExportResult res = new ExportEngine(new ConfigLoader()).export(client, List.of("ops"), outYaml);

        assertThat(res.workspaceCount()).isEqualTo(1);
        assertThat(res.styleFiles()).hasSize(1);
        assertThat(Files.readString(tempDir.resolve("styles/ops/heat.sld"))).isEqualTo("<StyledLayerDescriptor/>");

        String yaml = Files.readString(outYaml);
        assertThat(yaml)
                .contains("name: ops")
                .contains("${OPS_PG_MAIN_PASSWORD}")
                .doesNotContain("crypt1:abcdef")
                .doesNotContain("namespace:");
    }

    /**
     * Minimal in-memory GeoServerClient for fast unit tests.
     */
    static class InMemoryGeoServerClient implements GeoServerClient {
        private final Map<String, WorkspaceSpec> workspaces = new LinkedHashMap<>();
        private String defaultWorkspace;

        void seedWorkspace(WorkspaceSpec ws) {
            workspaces.put(ws.name(), ws);
            if (ws.defaultWorkspace()) {
                defaultWorkspace = ws.name();
            }
        }

        void simulateGeoServerServerNormalization(String wsName, String dsName, String styleName) {
            WorkspaceSpec ws = workspaces.get(wsName);
            List<StyleSpec> styles = ws.styles().stream()
                    .map(s -> s.name().equals(styleName) ? s.withResolvedContent(s.resolvedContent().replace("\n", "\r\n")) : s)
                    .toList();
            List<DataStoreSpec> stores = ws.datastores().stream().map(d -> {
                if (!d.name().equals(dsName)) return d;
                Map<String, String> conn = new LinkedHashMap<>(d.connection());
                conn.put("password", "crypt1:encrypted-blob");
                conn.put("namespace", "http://" + wsName);
                conn.put("validate connections", "true");
                return new DataStoreSpec(d.name(), d.type(), d.enabled(), d.description(), conn, d.layers());
            }).toList();
            workspaces.put(wsName, new WorkspaceSpec(ws.name(), ws.isolated(), ws.defaultWorkspace(), styles, stores, ws.coveragestores()));
        }

        @Override public void ping() {}
        @Override public List<String> listWorkspaceNames() { return new ArrayList<>(workspaces.keySet()); }
        @Override public Optional<String> getDefaultWorkspaceName() { return Optional.ofNullable(defaultWorkspace); }
        @Override public void setDefaultWorkspace(String name) { defaultWorkspace = name; }

        @Override
        public Optional<WorkspaceSpec> getWorkspaceSnapshot(String name) {
            return Optional.ofNullable(workspaces.get(name));
        }

        @Override
        public void createWorkspace(WorkspaceSpec spec) {
            workspaces.put(spec.name(), new WorkspaceSpec(spec.name(), spec.isolated(), spec.defaultWorkspace(), List.of(), List.of(), List.of()));
            if (spec.defaultWorkspace()) defaultWorkspace = spec.name();
        }

        @Override
        public void updateWorkspace(WorkspaceSpec spec) {
            WorkspaceSpec cur = workspaces.get(spec.name());
            workspaces.put(spec.name(), new WorkspaceSpec(spec.name(), spec.isolated(), spec.defaultWorkspace(), cur.styles(), cur.datastores(), cur.coveragestores()));
            if (spec.defaultWorkspace()) defaultWorkspace = spec.name();
        }

        @Override public void deleteWorkspace(String name, boolean recurse) { workspaces.remove(name); }

        @Override
        public void createStyle(String ws, StyleSpec spec) {
            updateStyle(ws, spec);
        }

        @Override
        public void updateStyle(String ws, StyleSpec spec) {
            WorkspaceSpec cur = workspaces.get(ws);
            List<StyleSpec> styles = new ArrayList<>(cur.styles().stream().filter(s -> !s.name().equals(spec.name())).toList());
            styles.add(spec);
            workspaces.put(ws, new WorkspaceSpec(cur.name(), cur.isolated(), cur.defaultWorkspace(), styles, cur.datastores(), cur.coveragestores()));
        }

        @Override
        public void deleteStyle(String ws, String styleName) {
            WorkspaceSpec cur = workspaces.get(ws);
            List<StyleSpec> styles = cur.styles().stream().filter(s -> !s.name().equals(styleName)).toList();
            workspaces.put(ws, new WorkspaceSpec(cur.name(), cur.isolated(), cur.defaultWorkspace(), styles, cur.datastores(), cur.coveragestores()));
        }

        @Override
        public void createDataStore(String ws, DataStoreSpec spec) {
            WorkspaceSpec cur = workspaces.get(ws);
            List<DataStoreSpec> stores = new ArrayList<>(cur.datastores());
            stores.add(new DataStoreSpec(spec.name(), spec.type(), spec.enabled(), spec.description(), spec.connection(), List.of()));
            workspaces.put(ws, new WorkspaceSpec(cur.name(), cur.isolated(), cur.defaultWorkspace(), cur.styles(), stores, cur.coveragestores()));
        }

        @Override
        public void updateDataStore(String ws, DataStoreSpec spec) {
            WorkspaceSpec cur = workspaces.get(ws);
            List<DataStoreSpec> stores = cur.datastores().stream()
                    .map(d -> d.name().equals(spec.name())
                            ? new DataStoreSpec(spec.name(), spec.type(), spec.enabled(), spec.description(), spec.connection(), d.layers())
                            : d)
                    .toList();
            workspaces.put(ws, new WorkspaceSpec(cur.name(), cur.isolated(), cur.defaultWorkspace(), cur.styles(), stores, cur.coveragestores()));
        }

        @Override
        public void deleteDataStore(String ws, String name, boolean recurse) {
            WorkspaceSpec cur = workspaces.get(ws);
            List<DataStoreSpec> stores = cur.datastores().stream().filter(d -> !d.name().equals(name)).toList();
            workspaces.put(ws, new WorkspaceSpec(cur.name(), cur.isolated(), cur.defaultWorkspace(), cur.styles(), stores, cur.coveragestores()));
        }

        @Override
        public void createCoverageStore(String ws, CoverageStoreSpec spec) {
            WorkspaceSpec cur = workspaces.get(ws);
            List<CoverageStoreSpec> stores = new ArrayList<>(cur.coveragestores());
            stores.add(new CoverageStoreSpec(spec.name(), spec.type(), spec.url(), spec.enabled(), spec.description(), List.of()));
            workspaces.put(ws, new WorkspaceSpec(cur.name(), cur.isolated(), cur.defaultWorkspace(), cur.styles(), cur.datastores(), stores));
        }

        @Override
        public void updateCoverageStore(String ws, CoverageStoreSpec spec) {
            WorkspaceSpec cur = workspaces.get(ws);
            List<CoverageStoreSpec> stores = cur.coveragestores().stream()
                    .map(c -> c.name().equals(spec.name())
                            ? new CoverageStoreSpec(spec.name(), spec.type(), spec.url(), spec.enabled(), spec.description(), c.layers())
                            : c)
                    .toList();
            workspaces.put(ws, new WorkspaceSpec(cur.name(), cur.isolated(), cur.defaultWorkspace(), cur.styles(), cur.datastores(), stores));
        }

        @Override
        public void deleteCoverageStore(String ws, String name, boolean recurse) {
            WorkspaceSpec cur = workspaces.get(ws);
            List<CoverageStoreSpec> stores = cur.coveragestores().stream().filter(c -> !c.name().equals(name)).toList();
            workspaces.put(ws, new WorkspaceSpec(cur.name(), cur.isolated(), cur.defaultWorkspace(), cur.styles(), cur.datastores(), stores));
        }

        @Override
        public void createFeatureType(String ws, String ds, LayerSpec spec) {
            updateFeatureType(ws, ds, spec);
        }

        @Override
        public void updateFeatureType(String ws, String ds, LayerSpec spec) {
            WorkspaceSpec cur = workspaces.get(ws);
            List<DataStoreSpec> stores = cur.datastores().stream().map(d -> {
                if (!d.name().equals(ds)) return d;
                List<LayerSpec> layers = new ArrayList<>(d.layers().stream().filter(l -> !l.name().equals(spec.name())).toList());
                layers.add(spec);
                return new DataStoreSpec(d.name(), d.type(), d.enabled(), d.description(), d.connection(), layers);
            }).toList();
            workspaces.put(ws, new WorkspaceSpec(cur.name(), cur.isolated(), cur.defaultWorkspace(), cur.styles(), stores, cur.coveragestores()));
        }

        @Override
        public void deleteFeatureType(String ws, String ds, String name, boolean recurse) {
            WorkspaceSpec cur = workspaces.get(ws);
            List<DataStoreSpec> stores = cur.datastores().stream().map(d -> {
                if (!d.name().equals(ds)) return d;
                List<LayerSpec> layers = d.layers().stream().filter(l -> !l.name().equals(name)).toList();
                return new DataStoreSpec(d.name(), d.type(), d.enabled(), d.description(), d.connection(), layers);
            }).toList();
            workspaces.put(ws, new WorkspaceSpec(cur.name(), cur.isolated(), cur.defaultWorkspace(), cur.styles(), stores, cur.coveragestores()));
        }

        @Override
        public void createCoverage(String ws, String cs, LayerSpec spec) {
            updateCoverage(ws, cs, spec);
        }

        @Override
        public void updateCoverage(String ws, String cs, LayerSpec spec) {
            WorkspaceSpec cur = workspaces.get(ws);
            List<CoverageStoreSpec> stores = cur.coveragestores().stream().map(c -> {
                if (!c.name().equals(cs)) return c;
                List<LayerSpec> layers = new ArrayList<>(c.layers().stream().filter(l -> !l.name().equals(spec.name())).toList());
                layers.add(spec);
                return new CoverageStoreSpec(c.name(), c.type(), c.url(), c.enabled(), c.description(), layers);
            }).toList();
            workspaces.put(ws, new WorkspaceSpec(cur.name(), cur.isolated(), cur.defaultWorkspace(), cur.styles(), cur.datastores(), stores));
        }

        @Override
        public void deleteCoverage(String ws, String cs, String name, boolean recurse) {
            WorkspaceSpec cur = workspaces.get(ws);
            List<CoverageStoreSpec> stores = cur.coveragestores().stream().map(c -> {
                if (!c.name().equals(cs)) return c;
                List<LayerSpec> layers = c.layers().stream().filter(l -> !l.name().equals(name)).toList();
                return new CoverageStoreSpec(c.name(), c.type(), c.url(), c.enabled(), c.description(), layers);
            }).toList();
            workspaces.put(ws, new WorkspaceSpec(cur.name(), cur.isolated(), cur.defaultWorkspace(), cur.styles(), cur.datastores(), stores));
        }

        @Override public void setLayerDefaultStyle(String ws, String layerName, String styleName) {}
    }
}
