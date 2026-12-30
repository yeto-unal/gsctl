package io.github.yetounal.gsctl.engine;

import io.github.yetounal.gsctl.client.GeoServerClient;
import io.github.yetounal.gsctl.diff.ChangeType;
import io.github.yetounal.gsctl.diff.ExecutionPlan;
import io.github.yetounal.gsctl.diff.ResourceChange;
import io.github.yetounal.gsctl.model.CoverageStoreSpec;
import io.github.yetounal.gsctl.model.DataStoreSpec;
import io.github.yetounal.gsctl.model.LayerSpec;
import io.github.yetounal.gsctl.model.ResourceId;
import io.github.yetounal.gsctl.model.StyleSpec;
import io.github.yetounal.gsctl.model.WorkspaceSpec;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Executes a dependency-ordered ExecutionPlan against a GeoServerClient.
 */
public final class ApplyEngine {

    public ApplyResult apply(ExecutionPlan plan, GeoServerClient client, boolean dryRun) {
        return apply(plan, client, dryRun, c -> {});
    }

    public ApplyResult apply(ExecutionPlan plan, GeoServerClient client, boolean dryRun,
                             Consumer<ResourceChange> progressListener) {
        if (dryRun) {
            return new ApplyResult(plan.changes(), List.of(), true);
        }

        List<ResourceChange> applied = new ArrayList<>();
        List<ApplyResult.Failure> failures = new ArrayList<>();

        for (ResourceChange change : plan.changes()) {
            try {
                executeChange(change, client);
                applied.add(change);
                progressListener.accept(change);
            } catch (Exception e) {
                failures.add(new ApplyResult.Failure(change, e.getMessage()));
            }
        }
        return new ApplyResult(applied, failures, false);
    }

    private void executeChange(ResourceChange change, GeoServerClient client) {
        ResourceId id = change.id();
        ChangeType type = change.type();
        Object payload = change.desiredPayload();

        switch (id.kind()) {
            case WORKSPACE -> {
                switch (type) {
                    case CREATE -> client.createWorkspace((WorkspaceSpec) payload);
                    case UPDATE -> client.updateWorkspace((WorkspaceSpec) payload);
                    case DELETE -> client.deleteWorkspace(id.name(), true);
                }
            }
            case STYLE -> {
                switch (type) {
                    case CREATE -> client.createStyle(id.workspace(), (StyleSpec) payload);
                    case UPDATE -> client.updateStyle(id.workspace(), (StyleSpec) payload);
                    case DELETE -> client.deleteStyle(id.workspace(), id.name());
                }
            }
            case DATASTORE -> {
                switch (type) {
                    case CREATE -> client.createDataStore(id.workspace(), (DataStoreSpec) payload);
                    case UPDATE -> client.updateDataStore(id.workspace(), (DataStoreSpec) payload);
                    case DELETE -> client.deleteDataStore(id.workspace(), id.name(), true);
                }
            }
            case COVERAGESTORE -> {
                switch (type) {
                    case CREATE -> client.createCoverageStore(id.workspace(), (CoverageStoreSpec) payload);
                    case UPDATE -> client.updateCoverageStore(id.workspace(), (CoverageStoreSpec) payload);
                    case DELETE -> client.deleteCoverageStore(id.workspace(), id.name(), true);
                }
            }
            case VECTOR_LAYER -> {
                switch (type) {
                    case CREATE -> client.createFeatureType(id.workspace(), id.store(), (LayerSpec) payload);
                    case UPDATE -> client.updateFeatureType(id.workspace(), id.store(), (LayerSpec) payload);
                    case DELETE -> client.deleteFeatureType(id.workspace(), id.store(), id.name(), true);
                }
            }
            case RASTER_LAYER -> {
                switch (type) {
                    case CREATE -> client.createCoverage(id.workspace(), id.store(), (LayerSpec) payload);
                    case UPDATE -> client.updateCoverage(id.workspace(), id.store(), (LayerSpec) payload);
                    case DELETE -> client.deleteCoverage(id.workspace(), id.store(), id.name(), true);
                }
            }
        }
    }
}
