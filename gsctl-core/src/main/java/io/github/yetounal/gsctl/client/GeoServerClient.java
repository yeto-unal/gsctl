package io.github.yetounal.gsctl.client;

import io.github.yetounal.gsctl.model.CoverageStoreSpec;
import io.github.yetounal.gsctl.model.DataStoreSpec;
import io.github.yetounal.gsctl.model.LayerSpec;
import io.github.yetounal.gsctl.model.StyleSpec;
import io.github.yetounal.gsctl.model.WorkspaceSpec;

import java.util.List;
import java.util.Optional;

/**
 * Typed client interface for GeoServer REST API operations needed by gsctl.
 */
public interface GeoServerClient {

    void ping();

    List<String> listWorkspaceNames();

    Optional<String> getDefaultWorkspaceName();

    void setDefaultWorkspace(String workspaceName);

    Optional<WorkspaceSpec> getWorkspaceSnapshot(String workspaceName);

    void createWorkspace(WorkspaceSpec spec);

    void updateWorkspace(WorkspaceSpec spec);

    void deleteWorkspace(String workspaceName, boolean recurse);

    void createStyle(String workspace, StyleSpec spec);

    void updateStyle(String workspace, StyleSpec spec);

    void deleteStyle(String workspace, String styleName);

    void createDataStore(String workspace, DataStoreSpec spec);

    void updateDataStore(String workspace, DataStoreSpec spec);

    void deleteDataStore(String workspace, String datastoreName, boolean recurse);

    void createCoverageStore(String workspace, CoverageStoreSpec spec);

    void updateCoverageStore(String workspace, CoverageStoreSpec spec);

    void deleteCoverageStore(String workspace, String coveragestoreName, boolean recurse);

    void createFeatureType(String workspace, String datastore, LayerSpec spec);

    void updateFeatureType(String workspace, String datastore, LayerSpec spec);

    void deleteFeatureType(String workspace, String datastore, String layerName, boolean recurse);

    void createCoverage(String workspace, String coveragestore, LayerSpec spec);

    void updateCoverage(String workspace, String coveragestore, LayerSpec spec);

    void deleteCoverage(String workspace, String coveragestore, String layerName, boolean recurse);

    void setLayerDefaultStyle(String workspace, String layerName, String styleName);
}
