package io.github.yetounal.gsctl.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ConfigValidatorTest {

    private static final String VALID_SLD = """
            <?xml version="1.0" encoding="UTF-8"?>
            <StyledLayerDescriptor version="1.0.0" xmlns="http://www.opengis.net/sld">
              <NamedLayer><Name>radar</Name></NamedLayer>
            </StyledLayerDescriptor>
            """;

    @Test
    void validatesCleanConfig(@TempDir Path tempDir) throws Exception {
        Files.createDirectories(tempDir.resolve("styles"));
        Files.writeString(tempDir.resolve("styles/radar.sld"), VALID_SLD);

        Path cfg = tempDir.resolve("geoserver.yaml");
        Files.writeString(cfg, """
                apiVersion: gsctl/v1
                workspaces:
                  - name: defense_gis
                    defaultWorkspace: true
                    styles:
                      - name: radar
                        file: styles/radar.sld
                    datastores:
                      - name: postgis_main
                        type: postgis
                        connection:
                          host: ${PG_HOST:-localhost}
                          database: gisdb
                          user: gis
                          password: ${PG_PASS}
                        layers:
                          - name: sites
                            srs: EPSG:4326
                            defaultStyle: radar
                """);

        ConfigLoader loader = new ConfigLoader();
        var loaded = loader.load(cfg, Map.of("PG_PASS", "secret"));
        ValidationResult result = new ConfigValidator().validate(loaded);

        assertThat(result.isValid()).isTrue();
        assertThat(result.errors()).isEmpty();
        assertThat(result.warnings()).isEmpty();
    }

    @Test
    void catchesMissingEnvAndInvalidSldXml(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("broken.sld"), "<StyledLayerDescriptor><Unclosed></StyledLayerDescriptor>");

        Path cfg = tempDir.resolve("geoserver.yaml");
        Files.writeString(cfg, """
                apiVersion: gsctl/v1
                workspaces:
                  - name: ws1
                    styles:
                      - name: broken
                        file: broken.sld
                    datastores:
                      - name: pg
                        type: postgis
                        connection:
                          host: localhost
                          database: gis
                          user: ${MISSING_USER}
                """);

        var loaded = new ConfigLoader().load(cfg, Map.of());
        ValidationResult result = new ConfigValidator().validate(loaded);

        assertThat(result.isValid()).isFalse();
        assertThat(result.errors())
                .anySatisfy(e -> assertThat(e.message()).contains("MISSING_USER"))
                .anySatisfy(e -> assertThat(e.message()).contains("Invalid SLD XML"));
    }

    @Test
    void rejectsMultipleDefaultWorkspaces(@TempDir Path tempDir) throws Exception {
        Path cfg = tempDir.resolve("geoserver.yaml");
        Files.writeString(cfg, """
                apiVersion: gsctl/v1
                workspaces:
                  - name: ws1
                    defaultWorkspace: true
                  - name: ws2
                    defaultWorkspace: true
                """);

        var loaded = new ConfigLoader().load(cfg, Map.of());
        ValidationResult result = new ConfigValidator().validate(loaded);

        assertThat(result.isValid()).isFalse();
        assertThat(result.errors()).anySatisfy(e -> assertThat(e.message()).contains("At most one workspace"));
    }
}
