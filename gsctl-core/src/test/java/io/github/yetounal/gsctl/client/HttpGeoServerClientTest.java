package io.github.yetounal.gsctl.client;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import io.github.yetounal.gsctl.model.DataStoreSpec;
import io.github.yetounal.gsctl.model.WorkspaceSpec;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;

@WireMockTest
class HttpGeoServerClientTest {

    @Test
    void handlesGeoServerEmptyStringCollectionsGracefully(WireMockRuntimeInfo wm) {
        stubFor(get(urlEqualTo("/geoserver/rest/workspaces.json"))
                .willReturn(okJson("{\"workspaces\": \"\"}")));

        HttpGeoServerClient client = new HttpGeoServerClient(wm.getHttpBaseUrl() + "/geoserver", "admin", "geoserver");
        assertThat(client.listWorkspaceNames()).isEmpty();
    }

    @Test
    void fetchesWorkspaceSnapshotWithPostgisEntries(WireMockRuntimeInfo wm) {
        stubFor(get(urlEqualTo("/geoserver/rest/workspaces/gis.json"))
                .willReturn(okJson("{\"workspace\": {\"name\": \"gis\", \"isolated\": false}}")));
        stubFor(get(urlEqualTo("/geoserver/rest/workspaces/default.json"))
                .willReturn(okJson("{\"workspace\": {\"name\": \"gis\"}}")));
        stubFor(get(urlEqualTo("/geoserver/rest/workspaces/gis/styles.json"))
                .willReturn(okJson("{\"styles\": \"\"}")));
        stubFor(get(urlEqualTo("/geoserver/rest/workspaces/gis/coveragestores.json"))
                .willReturn(okJson("{\"coverageStores\": \"\"}")));
        stubFor(get(urlEqualTo("/geoserver/rest/workspaces/gis/datastores.json"))
                .willReturn(okJson("{\"dataStores\": {\"dataStore\": [{\"name\": \"pg_main\"}]}}")));
        stubFor(get(urlEqualTo("/geoserver/rest/workspaces/gis/datastores/pg_main.json"))
                .willReturn(okJson("""
                        {
                          "dataStore": {
                            "name": "pg_main",
                            "enabled": true,
                            "connectionParameters": {
                              "entry": [
                                {"@key": "dbtype", "$": "postgis"},
                                {"@key": "host", "$": "db.internal"},
                                {"@key": "port", "$": "5432"},
                                {"@key": "passwd", "$": "crypt1:xyz"}
                              ]
                            }
                          }
                        }
                        """)));
        stubFor(get(urlEqualTo("/geoserver/rest/workspaces/gis/datastores/pg_main/featuretypes.json"))
                .willReturn(okJson("{\"featureTypes\": \"\"}")));

        HttpGeoServerClient client = new HttpGeoServerClient(wm.getHttpBaseUrl() + "/geoserver", "admin", "geoserver");
        Optional<WorkspaceSpec> snap = client.getWorkspaceSnapshot("gis");

        assertThat(snap).isPresent();
        assertThat(snap.get().defaultWorkspace()).isTrue();
        assertThat(snap.get().datastores()).hasSize(1);
        DataStoreSpec ds = snap.get().datastores().getFirst();
        assertThat(ds.type()).isEqualTo("postgis");
        assertThat(ds.connection()).containsEntry("host", "db.internal").containsEntry("password", "crypt1:xyz");
    }

    @Test
    void postsDataStoreMappingPasswordToPasswd(WireMockRuntimeInfo wm) {
        stubFor(post(urlEqualTo("/geoserver/rest/workspaces/gis/datastores.json"))
                .withRequestBody(containing("\"@key\":\"passwd\""))
                .withRequestBody(containing("\"$\":\"secret123\""))
                .willReturn(created()));

        HttpGeoServerClient client = new HttpGeoServerClient(wm.getHttpBaseUrl() + "/geoserver", "admin", "geoserver");
        client.createDataStore("gis", new DataStoreSpec("pg", "postgis", true, null,
                Map.of("host", "localhost", "password", "secret123"), List.of()));

        verify(1, postRequestedFor(urlEqualTo("/geoserver/rest/workspaces/gis/datastores.json")));
    }
}
