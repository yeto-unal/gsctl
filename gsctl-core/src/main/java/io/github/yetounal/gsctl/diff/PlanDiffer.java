package io.github.yetounal.gsctl.diff;

import io.github.yetounal.gsctl.client.GeoServerClient;
import io.github.yetounal.gsctl.model.CoverageStoreSpec;
import io.github.yetounal.gsctl.model.DataStoreSpec;
import io.github.yetounal.gsctl.model.GeoServerConfig;
import io.github.yetounal.gsctl.model.LayerSpec;
import io.github.yetounal.gsctl.model.ResourceId;
import io.github.yetounal.gsctl.model.StyleSpec;
import io.github.yetounal.gsctl.model.WorkspaceSpec;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Computes a dependency-ordered ExecutionPlan by diffing desired declarative state
 * against the live GeoServer instance.
 */
public final class PlanDiffer {

    public ExecutionPlan plan(GeoServerConfig desired, GeoServerClient client, boolean prune) {
        List<ResourceChange> createsAndUpdates = new ArrayList<>();
        List<ResourceChange> deletes = new ArrayList<>();

        for (WorkspaceSpec desiredWs : desired.workspaces()) {
            Optional<WorkspaceSpec> liveWsOpt = client.getWorkspaceSnapshot(desiredWs.name());
            if (liveWsOpt.isEmpty()) {
                planCreateWorkspaceTree(desiredWs, createsAndUpdates);
            } else {
                diffWorkspace(desiredWs, liveWsOpt.get(), prune, createsAndUpdates, deletes);
            }
        }

        createsAndUpdates.sort(Comparator.comparingInt(c -> c.id().kind().applyOrder()));
        deletes.sort(Comparator.comparingInt((ResourceChange c) -> c.id().kind().applyOrder()).reversed());

        List<ResourceChange> ordered = new ArrayList<>(createsAndUpdates.size() + deletes.size());
        ordered.addAll(createsAndUpdates);
        ordered.addAll(deletes);
        return new ExecutionPlan(ordered);
    }

    private void planCreateWorkspaceTree(WorkspaceSpec ws, List<ResourceChange> out) {
        out.add(new ResourceChange(
                ResourceId.workspace(ws.name()),
                ChangeType.CREATE,
                List.of(
                        FieldChange.of("isolated", null, ws.isolated()),
                        FieldChange.of("defaultWorkspace", null, ws.defaultWorkspace())
                ),
                ws
        ));
        for (StyleSpec style : ws.styles()) {
            out.add(new ResourceChange(
                    ResourceId.style(ws.name(), style.name()),
                    ChangeType.CREATE,
                    List.of(FieldChange.of("format", null, style.format()),
                            FieldChange.of("sha256", null, sha256(style.resolvedContent()))),
                    style
            ));
        }
        for (DataStoreSpec ds : ws.datastores()) {
            out.add(new ResourceChange(
                    ResourceId.datastore(ws.name(), ds.name()),
                    ChangeType.CREATE,
                    createDataStoreFields(ds),
                    ds
            ));
            for (LayerSpec layer : ds.layers()) {
                out.add(new ResourceChange(
                        ResourceId.vectorLayer(ws.name(), ds.name(), layer.name()),
                        ChangeType.CREATE,
                        createLayerFields(layer),
                        layer
                ));
            }
        }
        for (CoverageStoreSpec cs : ws.coveragestores()) {
            out.add(new ResourceChange(
                    ResourceId.coveragestore(ws.name(), cs.name()),
                    ChangeType.CREATE,
                    List.of(
                            FieldChange.of("type", null, cs.type()),
                            FieldChange.of("url", null, cs.url()),
                            FieldChange.of("enabled", null, cs.isEnabled())
                    ),
                    cs
            ));
            for (LayerSpec layer : cs.layers()) {
                out.add(new ResourceChange(
                        ResourceId.rasterLayer(ws.name(), cs.name(), layer.name()),
                        ChangeType.CREATE,
                        createLayerFields(layer),
                        layer
                ));
            }
        }
    }

    private void diffWorkspace(WorkspaceSpec desired, WorkspaceSpec live, boolean prune,
                               List<ResourceChange> createsAndUpdates, List<ResourceChange> deletes) {
        List<FieldChange> wsChanges = new ArrayList<>();
        if (desired.isolated() != live.isolated()) {
            wsChanges.add(FieldChange.of("isolated", live.isolated(), desired.isolated()));
        }
        if (desired.defaultWorkspace() && !live.defaultWorkspace()) {
            wsChanges.add(FieldChange.of("defaultWorkspace", false, true));
        }
        if (!wsChanges.isEmpty()) {
            createsAndUpdates.add(new ResourceChange(ResourceId.workspace(desired.name()), ChangeType.UPDATE, wsChanges, desired));
        }

        diffStyles(desired.name(), desired.styles(), live.styles(), prune, createsAndUpdates, deletes);
        diffDataStores(desired.name(), desired.datastores(), live.datastores(), prune, createsAndUpdates, deletes);
        diffCoverageStores(desired.name(), desired.coveragestores(), live.coveragestores(), prune, createsAndUpdates, deletes);
    }

    private void diffStyles(String ws, List<StyleSpec> desiredList, List<StyleSpec> liveList, boolean prune,
                            List<ResourceChange> createsAndUpdates, List<ResourceChange> deletes) {
        Map<String, StyleSpec> liveMap = toMap(liveList, StyleSpec::name);
        Map<String, StyleSpec> desiredMap = toMap(desiredList, StyleSpec::name);

        for (StyleSpec desired : desiredList) {
            StyleSpec live = liveMap.get(desired.name());
            if (live == null) {
                createsAndUpdates.add(new ResourceChange(
                        ResourceId.style(ws, desired.name()),
                        ChangeType.CREATE,
                        List.of(FieldChange.of("format", null, desired.format()),
                                FieldChange.of("sha256", null, sha256(desired.resolvedContent()))),
                        desired
                ));
            } else {
                String liveHash = sha256(live.resolvedContent());
                String desiredHash = sha256(desired.resolvedContent());
                List<FieldChange> changes = new ArrayList<>();
                if (!Objects.equals(live.format(), desired.format())) {
                    changes.add(FieldChange.of("format", live.format(), desired.format()));
                }
                if (!Objects.equals(liveHash, desiredHash)) {
                    changes.add(FieldChange.of("sha256", liveHash, desiredHash));
                }
                if (!changes.isEmpty()) {
                    createsAndUpdates.add(new ResourceChange(ResourceId.style(ws, desired.name()), ChangeType.UPDATE, changes, desired));
                }
            }
        }

        if (prune) {
            for (StyleSpec live : liveList) {
                if (!desiredMap.containsKey(live.name())) {
                    deletes.add(new ResourceChange(ResourceId.style(ws, live.name()), ChangeType.DELETE, List.of(), null));
                }
            }
        }
    }

    private void diffDataStores(String ws, List<DataStoreSpec> desiredList, List<DataStoreSpec> liveList, boolean prune,
                                List<ResourceChange> createsAndUpdates, List<ResourceChange> deletes) {
        Map<String, DataStoreSpec> liveMap = toMap(liveList, DataStoreSpec::name);
        Map<String, DataStoreSpec> desiredMap = toMap(desiredList, DataStoreSpec::name);

        for (DataStoreSpec desired : desiredList) {
            DataStoreSpec live = liveMap.get(desired.name());
            if (live == null) {
                createsAndUpdates.add(new ResourceChange(
                        ResourceId.datastore(ws, desired.name()),
                        ChangeType.CREATE,
                        createDataStoreFields(desired),
                        desired
                ));
                for (LayerSpec layer : desired.layers()) {
                    createsAndUpdates.add(new ResourceChange(
                            ResourceId.vectorLayer(ws, desired.name(), layer.name()),
                            ChangeType.CREATE,
                            createLayerFields(layer),
                            layer
                    ));
                }
            } else {
                List<FieldChange> changes = diffDataStoreFields(desired, live);
                if (!changes.isEmpty()) {
                    createsAndUpdates.add(new ResourceChange(ResourceId.datastore(ws, desired.name()), ChangeType.UPDATE, changes, desired));
                }
                diffLayers(ws, desired.name(), true, desired.layers(), live.layers(), prune, createsAndUpdates, deletes);
            }
        }

        if (prune) {
            for (DataStoreSpec live : liveList) {
                if (!desiredMap.containsKey(live.name())) {
                    for (LayerSpec liveLayer : live.layers()) {
                        deletes.add(new ResourceChange(ResourceId.vectorLayer(ws, live.name(), liveLayer.name()), ChangeType.DELETE, List.of(), null));
                    }
                    deletes.add(new ResourceChange(ResourceId.datastore(ws, live.name()), ChangeType.DELETE, List.of(), null));
                }
            }
        }
    }

    private void diffCoverageStores(String ws, List<CoverageStoreSpec> desiredList, List<CoverageStoreSpec> liveList, boolean prune,
                                    List<ResourceChange> createsAndUpdates, List<ResourceChange> deletes) {
        Map<String, CoverageStoreSpec> liveMap = toMap(liveList, CoverageStoreSpec::name);
        Map<String, CoverageStoreSpec> desiredMap = toMap(desiredList, CoverageStoreSpec::name);

        for (CoverageStoreSpec desired : desiredList) {
            CoverageStoreSpec live = liveMap.get(desired.name());
            if (live == null) {
                createsAndUpdates.add(new ResourceChange(
                        ResourceId.coveragestore(ws, desired.name()),
                        ChangeType.CREATE,
                        List.of(
                                FieldChange.of("type", null, desired.type()),
                                FieldChange.of("url", null, desired.url()),
                                FieldChange.of("enabled", null, desired.isEnabled())
                        ),
                        desired
                ));
                for (LayerSpec layer : desired.layers()) {
                    createsAndUpdates.add(new ResourceChange(
                            ResourceId.rasterLayer(ws, desired.name(), layer.name()),
                            ChangeType.CREATE,
                            createLayerFields(layer),
                            layer
                    ));
                }
            } else {
                List<FieldChange> changes = new ArrayList<>();
                if (!Objects.equals(live.type(), desired.type())) {
                    changes.add(FieldChange.of("type", live.type(), desired.type()));
                }
                if (!Objects.equals(live.url(), desired.url())) {
                    changes.add(FieldChange.of("url", live.url(), desired.url()));
                }
                if (live.isEnabled() != desired.isEnabled()) {
                    changes.add(FieldChange.of("enabled", live.isEnabled(), desired.isEnabled()));
                }
                if (desired.description() != null && !Objects.equals(live.description(), desired.description())) {
                    changes.add(FieldChange.of("description", live.description(), desired.description()));
                }
                if (!changes.isEmpty()) {
                    createsAndUpdates.add(new ResourceChange(ResourceId.coveragestore(ws, desired.name()), ChangeType.UPDATE, changes, desired));
                }
                diffLayers(ws, desired.name(), false, desired.layers(), live.layers(), prune, createsAndUpdates, deletes);
            }
        }

        if (prune) {
            for (CoverageStoreSpec live : liveList) {
                if (!desiredMap.containsKey(live.name())) {
                    for (LayerSpec liveLayer : live.layers()) {
                        deletes.add(new ResourceChange(ResourceId.rasterLayer(ws, live.name(), liveLayer.name()), ChangeType.DELETE, List.of(), null));
                    }
                    deletes.add(new ResourceChange(ResourceId.coveragestore(ws, live.name()), ChangeType.DELETE, List.of(), null));
                }
            }
        }
    }

    private void diffLayers(String ws, String store, boolean vector, List<LayerSpec> desiredList, List<LayerSpec> liveList,
                            boolean prune, List<ResourceChange> createsAndUpdates, List<ResourceChange> deletes) {
        Map<String, LayerSpec> liveMap = toMap(liveList, LayerSpec::name);
        Map<String, LayerSpec> desiredMap = toMap(desiredList, LayerSpec::name);

        for (LayerSpec desired : desiredList) {
            ResourceId id = vector ? ResourceId.vectorLayer(ws, store, desired.name()) : ResourceId.rasterLayer(ws, store, desired.name());
            LayerSpec live = liveMap.get(desired.name());
            if (live == null) {
                createsAndUpdates.add(new ResourceChange(id, ChangeType.CREATE, createLayerFields(desired), desired));
            } else {
                List<FieldChange> changes = new ArrayList<>();
                if (!Objects.equals(live.title(), desired.title())) {
                    changes.add(FieldChange.of("title", live.title(), desired.title()));
                }
                if (desired.abstractText() != null && !Objects.equals(live.abstractText(), desired.abstractText())) {
                    changes.add(FieldChange.of("abstract", live.abstractText(), desired.abstractText()));
                }
                if (desired.srs() != null && !Objects.equals(live.srs(), desired.srs())) {
                    changes.add(FieldChange.of("srs", live.srs(), desired.srs()));
                }
                if (live.isEnabled() != desired.isEnabled()) {
                    changes.add(FieldChange.of("enabled", live.isEnabled(), desired.isEnabled()));
                }
                if (live.isAdvertised() != desired.isAdvertised()) {
                    changes.add(FieldChange.of("advertised", live.isAdvertised(), desired.isAdvertised()));
                }
                if (desired.defaultStyle() != null && !Objects.equals(live.defaultStyle(), desired.defaultStyle())) {
                    changes.add(FieldChange.of("defaultStyle", live.defaultStyle(), desired.defaultStyle()));
                }
                if (!changes.isEmpty()) {
                    createsAndUpdates.add(new ResourceChange(id, ChangeType.UPDATE, changes, desired));
                }
            }
        }

        if (prune) {
            for (LayerSpec live : liveList) {
                if (!desiredMap.containsKey(live.name())) {
                    ResourceId id = vector ? ResourceId.vectorLayer(ws, store, live.name()) : ResourceId.rasterLayer(ws, store, live.name());
                    deletes.add(new ResourceChange(id, ChangeType.DELETE, List.of(), null));
                }
            }
        }
    }

    private List<FieldChange> diffDataStoreFields(DataStoreSpec desired, DataStoreSpec live) {
        List<FieldChange> changes = new ArrayList<>();
        if (!desired.type().equalsIgnoreCase(live.type())) {
            changes.add(FieldChange.of("type", live.type(), desired.type()));
        }
        if (desired.isEnabled() != live.isEnabled()) {
            changes.add(FieldChange.of("enabled", live.isEnabled(), desired.isEnabled()));
        }
        if (desired.description() != null && !Objects.equals(live.description(), desired.description())) {
            changes.add(FieldChange.of("description", live.description(), desired.description()));
        }
        // Only compare declared connection parameters so GeoServer's auto-populated defaults don't cause false drift.
        for (Map.Entry<String, String> entry : desired.connection().entrySet()) {
            String key = entry.getKey();
            String desiredVal = entry.getValue();
            String liveVal = live.connection().get(key);
            // GeoServer returns encrypted passwords prefixed with "crypt1:". Treat as in-sync when desired is present.
            if ("password".equalsIgnoreCase(key) && liveVal != null && liveVal.startsWith("crypt1:") && desiredVal != null && !desiredVal.isBlank()) {
                continue;
            }
            if (!Objects.equals(liveVal, desiredVal)) {
                changes.add(FieldChange.of("connection." + key, liveVal, desiredVal));
            }
        }
        return changes;
    }

    private static List<FieldChange> createDataStoreFields(DataStoreSpec ds) {
        List<FieldChange> fields = new ArrayList<>();
        fields.add(FieldChange.of("type", null, ds.type()));
        fields.add(FieldChange.of("enabled", null, ds.isEnabled()));
        for (Map.Entry<String, String> e : ds.connection().entrySet()) {
            fields.add(FieldChange.of("connection." + e.getKey(), null, e.getValue()));
        }
        return fields;
    }

    private static List<FieldChange> createLayerFields(LayerSpec layer) {
        List<FieldChange> fields = new ArrayList<>();
        fields.add(FieldChange.of("nativeName", null, layer.nativeName()));
        fields.add(FieldChange.of("title", null, layer.title()));
        if (layer.srs() != null) {
            fields.add(FieldChange.of("srs", null, layer.srs()));
        }
        if (layer.defaultStyle() != null) {
            fields.add(FieldChange.of("defaultStyle", null, layer.defaultStyle()));
        }
        return fields;
    }

    private static <T> Map<String, T> toMap(List<T> items, Function<T, String> keyFn) {
        return items.stream().collect(Collectors.toMap(keyFn, Function.identity(), (a, b) -> b, LinkedHashMap::new));
    }

    static String sha256(String content) {
        String normalized = content == null ? "" : content.replace("\r\n", "\n").trim();
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(normalized.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest).substring(0, 12);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
