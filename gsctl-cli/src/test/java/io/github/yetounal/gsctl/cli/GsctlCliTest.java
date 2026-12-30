package io.github.yetounal.gsctl.cli;

import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;

@WireMockTest
class GsctlCliTest {

    @Test
    void validateSubcommandSucceedsOnValidYaml(@TempDir Path tempDir) throws Exception {
        Path cfg = tempDir.resolve("geoserver.yaml");
        Files.writeString(cfg, """
                apiVersion: gsctl/v1
                workspaces:
                  - name: city_gis
                    isolated: false
                """);

        StringWriter out = new StringWriter();
        StringWriter err = new StringWriter();
        CommandLine cmd = new CommandLine(new GsctlApplication())
                .setOut(new PrintWriter(out))
                .setErr(new PrintWriter(err));

        int code = cmd.execute("validate", "-f", cfg.toString());
        assertThat(code).isZero();
        assertThat(out.toString()).contains("is valid");
    }

    @Test
    void driftReturnsExitCode2WhenRemoteDiffersAnd0WhenInSync(WireMockRuntimeInfo wm, @TempDir Path tempDir) throws Exception {
        Path cfg = tempDir.resolve("geoserver.yaml");
        Files.writeString(cfg, """
                apiVersion: gsctl/v1
                workspaces:
                  - name: city_gis
                    isolated: false
                """);

        // Case 1: Workspace does not exist remotely -> drift detected (exit 2)
        stubFor(get(urlEqualTo("/geoserver/rest/workspaces/city_gis.json")).willReturn(notFound()));

        StringWriter out1 = new StringWriter();
        int driftCode = new CommandLine(new GsctlApplication())
                .setOut(new PrintWriter(out1))
                .execute("drift", "-f", cfg.toString(),
                        "--url", wm.getHttpBaseUrl() + "/geoserver",
                        "--output", "json");

        assertThat(driftCode).isEqualTo(DriftCommand.EXIT_DRIFT_DETECTED);
        assertThat(out1.toString()).contains("\"inSync\" : false").contains("workspace/city_gis");

        // Case 2: Workspace matches remotely -> in sync (exit 0)
        stubFor(get(urlEqualTo("/geoserver/rest/workspaces/city_gis.json"))
                .willReturn(okJson("{\"workspace\": {\"name\": \"city_gis\", \"isolated\": false}}")));
        stubFor(get(urlEqualTo("/geoserver/rest/workspaces/default.json")).willReturn(notFound()));
        stubFor(get(urlEqualTo("/geoserver/rest/workspaces/city_gis/styles.json")).willReturn(okJson("{\"styles\": \"\"}")));
        stubFor(get(urlEqualTo("/geoserver/rest/workspaces/city_gis/datastores.json")).willReturn(okJson("{\"dataStores\": \"\"}")));
        stubFor(get(urlEqualTo("/geoserver/rest/workspaces/city_gis/coveragestores.json")).willReturn(okJson("{\"coverageStores\": \"\"}")));

        StringWriter out2 = new StringWriter();
        int syncCode = new CommandLine(new GsctlApplication())
                .setOut(new PrintWriter(out2))
                .execute("drift", "-f", cfg.toString(),
                        "--url", wm.getHttpBaseUrl() + "/geoserver",
                        "--no-color");

        assertThat(syncCode).isEqualTo(DriftCommand.EXIT_IN_SYNC);
        assertThat(out2.toString()).contains("No changes");
    }
}
