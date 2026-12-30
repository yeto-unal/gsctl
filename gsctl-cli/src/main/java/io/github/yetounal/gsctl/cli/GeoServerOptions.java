package io.github.yetounal.gsctl.cli;

import io.github.yetounal.gsctl.client.GeoServerClient;
import io.github.yetounal.gsctl.client.HttpGeoServerClient;
import picocli.CommandLine.Option;

public class GeoServerOptions {

    @Option(names = {"--url"}, description = "GeoServer base URL (env: GEOSERVER_URL)",
            defaultValue = "${GEOSERVER_URL:-http://localhost:8080/geoserver}")
    public String url;

    @Option(names = {"-u", "--user"}, description = "GeoServer username (env: GEOSERVER_USER)",
            defaultValue = "${GEOSERVER_USER:-admin}")
    public String user;

    @Option(names = {"-p", "--password"}, description = "GeoServer password (env: GEOSERVER_PASSWORD)",
            defaultValue = "${GEOSERVER_PASSWORD:-geoserver}")
    public String password;

    public GeoServerClient createClient() {
        return new HttpGeoServerClient(url, user, password);
    }
}
