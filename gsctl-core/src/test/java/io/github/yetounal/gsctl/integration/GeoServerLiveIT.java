package io.github.yetounal.gsctl.integration;

import io.github.yetounal.gsctl.client.HttpGeoServerClient;
import io.github.yetounal.gsctl.config.ConfigLoader;
import io.github.yetounal.gsctl.diff.ExecutionPlan;
import io.github.yetounal.gsctl.diff.PlanDiffer;
import io.github.yetounal.gsctl.engine.ApplyEngine;
import io.github.yetounal.gsctl.engine.ApplyResult;
import io.github.yetounal.gsctl.engine.ExportEngine;
import io.github.yetounal.gsctl.model.GeoServerConfig;
import io.github.yetounal.gsctl.model.StyleSpec;
import io.github.yetounal.gsctl.model.WorkspaceSpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end integration test against a real GeoServer container.
 * Automatically skipped when Docker is unavailable locally; runs in GitHub Actions CI.
 */
@Testcontainers(disabledWithoutDocker = true)
class GeoServerLiveIT {

    private static final String SAMPLE_SLD = """
            <?xml version="1.0" encoding="UTF-8"?>
            <StyledLayerDescriptor version="1.0.0"
                xmlns="http://www.opengis.net/sld"
                xmlns:ogc="http://www.opengis.net/ogc">
              <NamedLayer>
                <Name>radar_point</Name>
                <UserStyle>
                  <Title>Radar Point</Title>
                  <FeatureTypeStyle>
                    <Rule>
                      <PointSymbolizer>
                        <Graphic>
                          <Mark>
                            <WellKnownName>circle</WellKnownName>
                            <Fill><CssParameter name="fill">#e63946</CssParameter></Fill>
                          </Mark>
                          <Size>8</Size>
                        </Graphic>
                      </PointSymbolizer>
                    </Rule>
                  </FeatureTypeStyle>
                </UserStyle>
              </NamedLayer>
            </StyledLayerDescriptor>
            """;

    @Container
    static GenericContainer<?> geoserver = new GenericContainer<>("docker.osgeo.org/geoserver:2.26.2")
            .withExposedPorts(8080)
            .waitingFor(Wait.forHttp("/geoserver/rest/about/version.json")
                    .withBasicCredentials("admin", "geoserver")
                    .forStatusCode(200)
                    .withStartupTimeout(Duration.ofMinutes(3)));

    @Test
    void fullPlanApplyIdempotencyAndExportLifecycle(@TempDir Path tempDir) throws Exception {
        String baseUrl = "http://" + geoserver.getHost() + ":" + geoserver.getMappedPort(8080) + "/geoserver";
        HttpGeoServerClient client = new HttpGeoServerClient(baseUrl, "admin", "geoserver");
        client.ping();

        StyleSpec style = new StyleSpec("radar_point", "styles/radar_point.sld", "sld", SAMPLE_SLD);
        WorkspaceSpec ws = new WorkspaceSpec("defense_demo", false, false, List.of(style), List.of(), List.of());
        GeoServerConfig desired = new GeoServerConfig("gsctl/v1", List.of(ws));

        PlanDiffer differ = new PlanDiffer();
        ExecutionPlan initialPlan = differ.plan(desired, client, false);
        assertThat(initialPlan.createCount()).isEqualTo(2);

        ApplyResult applyResult = new ApplyEngine().apply(initialPlan, client, false);
        assertThat(applyResult.failures()).isEmpty();
        assertThat(applyResult.isSuccess()).isTrue();

        // Idempotency verification against live GeoServer
        ExecutionPlan secondPlan = differ.plan(desired, client, false);
        assertThat(secondPlan.changes()).isEmpty();

        // Export verification
        Path exported = tempDir.resolve("exported.yaml");
        ExportEngine.ExportResult exportRes = new ExportEngine(new ConfigLoader())
                .export(client, List.of("defense_demo"), exported);
        assertThat(exportRes.workspaceCount()).isEqualTo(1);
        assertThat(Files.readString(exported)).contains("name: defense_demo").contains("name: radar_point");
    }
}
