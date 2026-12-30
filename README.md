# gsctl — Declarative GitOps & Drift Detection for GeoServer

**English** | [Türkçe](README.tr.md)

**`gsctl`** is a zero-state, declarative **GitOps CLI and Java SDK** for [GeoServer](https://geoserver.org/). Define your workspaces, PostGIS datastores, GeoTIFF coverage stores, SLD/CSS styles, and layers in Git as clean YAML — then run `validate`, `plan`, `apply`, `drift`, and `export` across dev, staging, and production without clicking through the GeoServer UI or maintaining brittle `curl` scripts.

---

## Why `gsctl`?

Managing GeoServer in production usually breaks down in one of three ways:
- **ClickOps drift:** Someone edits a layer title, style, or connection pool in the GeoServer UI and prod silently diverges from staging.
- **Brittle imperative scripts:** Bash/Python `curl` scripts fail on re-runs, aren't idempotent, and don't show a diff before mutating production.
- **Heavy state management:** Terraform providers require remote state buckets, HCL boilerplate, and lock management that most GIS/Java teams don't want.

**`gsctl` takes a stateless live-diff approach** (like `kubectl diff` + `apply`):
- **No state file to corrupt** — diffs Git YAML directly against the live GeoServer REST API.
- **True idempotency** — normalizes CRLF/LF in SLD styles, ignores GeoServer's auto-injected default datastore parameters, and handles `crypt1:` encrypted passwords gracefully.
- **Brownfield onboarding in 30 seconds** — `gsctl export` reverse-engineers an existing GeoServer into YAML + `.sld` files and automatically replaces secrets with `${ENV_VAR}` placeholders.
- **CI/CD native** — `gsctl drift` exits with `0` (in sync), `2` (drift detected), or `1` (error), and supports `--output json`.
- **Reusable Java SDK (`gsctl-core`)** — embed the typed `GeoServerClient`, `PlanDiffer`, and `ApplyEngine` directly inside Spring Boot / JVM applications.

---

## Quick Start

### 1. Build

```bash
mvn clean package
```

This produces a standalone executable fat JAR at `gsctl-cli/target/gsctl.jar`.

### 2. Declare your GeoServer state (`geoserver.yaml`)

```yaml
apiVersion: gsctl/v1
workspaces:
  - name: defense_gis
    isolated: false
    defaultWorkspace: true
    styles:
      - name: radar_sites
        file: styles/radar_sites.sld
        format: sld
    datastores:
      - name: postgis_main
        type: postgis
        enabled: true
        connection:
          host: ${POSTGIS_HOST:-localhost}
          port: "5432"
          database: gisdb
          schema: public
          user: ${POSTGIS_USER}
          password: ${POSTGIS_PASSWORD}
        layers:
          - name: radar_stations
            nativeName: radar_stations
            title: Active Radar Stations
            srs: EPSG:4326
            defaultStyle: radar_sites
```

### 3. Validate, Plan, Apply, and Detect Drift

```bash
# Validate YAML schema, required ${ENV_VAR}s, and SLD XML (XXE-safe)
java -jar gsctl-cli/target/gsctl.jar validate -f examples/geoserver.yaml

# Preview dependency-ordered diff against live GeoServer (secrets masked as ********)
java -jar gsctl-cli/target/gsctl.jar plan -f examples/geoserver.yaml \
  --url http://localhost:8080/geoserver --user admin --password geoserver

# Apply idempotently (use --prune to also delete undeclared remote resources)
java -jar gsctl-cli/target/gsctl.jar apply -f examples/geoserver.yaml

# CI/CD drift check (exit 0 = in sync, exit 2 = drift detected, exit 1 = error)
java -jar gsctl-cli/target/gsctl.jar drift -f examples/geoserver.yaml --output json

# Reverse-engineer an existing GeoServer workspace into YAML + SLD files
java -jar gsctl-cli/target/gsctl.jar export --workspace defense_gis -o geoserver.yaml
```

### Example `plan` Output

```text
  + create workspace/defense_gis
      isolated = "false"
      defaultWorkspace = "true"
  + create style/defense_gis:radar_sites
      format = "sld"
      sha256 = "a91f4c08b2d1"
  + create datastore/defense_gis:postgis_main
      type = "postgis"
      enabled = "true"
      connection.host = "localhost"
      connection.password = "********"
  + create layer/defense_gis:radar_stations (postgis_main)
      nativeName = "radar_stations"
      title = "Active Radar Stations"
      srs = "EPSG:4326"
      defaultStyle = "radar_sites"

Plan: 4 to create, 0 to update, 0 to delete.
```

---

## Architecture

Multi-module Java 21 Maven project:

```text
gsctl/
├── gsctl-core/     # Reusable Java SDK (model, YAML/env loader, SLD validator, REST client, diff/plan/apply/export engines)
├── gsctl-cli/      # Picocli CLI (validate, plan, apply, export, drift, ANSI/JSON renderer, shaded fat JAR)
├── examples/       # Sample geoserver.yaml + SLD style
└── Dockerfile      # Multi-stage Alpine JRE 21 container image
```

### Dependency Execution Order
- **Create / Update:** `workspace` → `style` → `datastore` → `coveragestore` → `layer` (FeatureType / Coverage)
- **Delete (`--prune`):** Reverse order so dependent layers are cleanly removed before stores and workspaces.

---

## Testing

```bash
# Fast unit & WireMock HTTP tests
mvn test

# Live GeoServer integration tests via Testcontainers (requires Docker)
mvn failsafe:integration-test failsafe:verify
```

---

## Roadmap (v0.2+)
- [ ] RBAC & Security rules (`layers.properties`, roles, user/group access rules)
- [ ] Layer Groups & GeoWebCache (GWC) tile caching configuration
- [ ] Multi-environment overlays (`base.yaml` + `prod.yaml`)
- [ ] GraalVM native binary builds via GitHub Releases

---

## License

Apache License 2.0
