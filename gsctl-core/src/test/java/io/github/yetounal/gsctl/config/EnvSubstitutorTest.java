package io.github.yetounal.gsctl.config;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class EnvSubstitutorTest {

    @Test
    void substitutesEnvVarsAndDefaults() {
        String yaml = """
                host: ${PG_HOST:-localhost}
                port: ${PG_PORT:-5432}
                password: ${PG_PASSWORD}
                """;
        var result = EnvSubstitutor.substitute(yaml, Map.of("PG_HOST", "db.internal", "PG_PASSWORD", "s3cr3t"));

        assertThat(result.missingVariables()).isEmpty();
        assertThat(result.resolved())
                .contains("host: db.internal")
                .contains("port: 5432")
                .contains("password: s3cr3t");
    }

    @Test
    void reportsMissingRequiredVariables() {
        var result = EnvSubstitutor.substitute("user: ${DB_USER}\npass: ${DB_PASS}", Map.of("DB_USER", "gis"));

        assertThat(result.missingVariables()).containsExactly("DB_PASS");
        assertThat(result.resolved()).contains("user: gis").contains("${DB_PASS}");
    }

    @Test
    void masksSecretKeys() {
        assertThat(EnvSubstitutor.maskIfSecret("connection.password", "top-secret")).isEqualTo("********");
        assertThat(EnvSubstitutor.maskIfSecret("passwd", "top-secret")).isEqualTo("********");
        assertThat(EnvSubstitutor.maskIfSecret("apiToken", "abc")).isEqualTo("********");
        assertThat(EnvSubstitutor.maskIfSecret("connection.host", "localhost")).isEqualTo("localhost");
    }
}
