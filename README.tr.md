# gsctl — GeoServer için Declarative GitOps ve Drift Tespit Aracı

[English](README.md) | **Türkçe**

**`gsctl`**, [GeoServer](https://geoserver.org/) için state dosyası gerektirmeyen, deklaratif (bildirimsel) bir **GitOps CLI ve Java SDK**'sıdır. Workspace, PostGIS DataStore, GeoTIFF CoverageStore, SLD/CSS stil ve katman (layer) tanımlarınızı Git'te temiz YAML olarak tutun; ardından dev, staging ve prod ortamlarında GeoServer arayüzünden elle tıklama yapmadan veya kırılgan `curl` scriptleri yazmadan `validate`, `plan`, `apply`, `drift` ve `export` komutlarını çalıştırın.

---

## Neden `gsctl`?

Üretim ortamlarında GeoServer yönetimi genellikle üç sorundan birine takılır:
- **ClickOps kayması (drift):** Birisi GeoServer web arayüzünden bir katman başlığını, stili veya bağlantı havuzunu elle değiştirir ve prod sessizce staging'den kopar.
- **Kırılgan imperative scriptler:** Bash/Python `curl` scriptleri tekrar çalıştırıldığında hata verir, idempotent değildir ve üretim ortamını değiştirmeden önce fark (diff) göstermez.
- **Ağır state yönetimi:** Terraform provider'ları çoğu GIS/Java ekibinin istemediği uzak state bucket'ları, HCL kalıpları ve lock yönetimi gerektirir.

**`gsctl` state dosyası olmadan canlı karşılaştırma (live-diff) yaklaşımını benimser** (`kubectl diff` + `apply` mantığında):
- **Bozulacak state dosyası yok** — Git'teki YAML'ı doğrudan canlı GeoServer REST API'si ile karşılaştırır.
- **Gerçek idempotency** — SLD stillerinde CRLF/LF farklarını normalize eder, GeoServer'ın otomatik eklediği varsayılan DataStore parametrelerini yok sayar ve `crypt1:` ile şifrelenmiş parolaları akıllıca yönetir.
- **30 saniyede mevcut sisteme adaptasyon** — `gsctl export` mevcut bir GeoServer'ı YAML + `.sld` dosyalarına dönüştürür ve şifreleri otomatik olarak `${ENV_VAR}` değişkenleriyle değiştirir.
- **CI/CD uyumlu** — `gsctl drift` senkronsa `0`, drift varsa `2`, hata varsa `1` çıkış koduyla döner ve `--output json` destekler.
- **Yeniden kullanılabilir Java SDK (`gsctl-core`)** — Tipli `GeoServerClient`, `PlanDiffer` ve `ApplyEngine` bileşenlerini doğrudan Spring Boot / JVM uygulamalarınıza gömebilirsiniz.

---

## Hızlı Başlangıç

### 1. Derleme

```bash
./mvnw clean package
# Windows PowerShell:
.\mvnw.cmd clean package
```

Bu komut `gsctl-cli/target/gsctl.jar` konumunda tek başına çalıştırılabilir fat JAR üretir.

### 2. GeoServer durumunu tanımlayın (`geoserver.yaml`)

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

### 3. Doğrulama, Planlama, Uygulama ve Drift Tespiti

```bash
# YAML şemasını, zorunlu ${ENV_VAR} değişkenlerini ve SLD XML'ini (XXE korumalı) doğrula
java -jar gsctl-cli/target/gsctl.jar validate -f examples/geoserver.yaml

# Canlı GeoServer ile bağımlılık sıralı diff'i gör (şifreler ******** olarak maskelenir)
java -jar gsctl-cli/target/gsctl.jar plan -f examples/geoserver.yaml \
  --url http://localhost:8080/geoserver --user admin --password geoserver

# Değişiklikleri idempotent olarak uygula (tanımsız uzak kaynakları da silmek için --prune ekleyin)
java -jar gsctl-cli/target/gsctl.jar apply -f examples/geoserver.yaml

# CI/CD drift kontrolü (exit 0 = senkron, exit 2 = drift var, exit 1 = hata)
java -jar gsctl-cli/target/gsctl.jar drift -f examples/geoserver.yaml --output json

# Mevcut bir GeoServer workspace'ini YAML + SLD dosyalarına aktar
java -jar gsctl-cli/target/gsctl.jar export --workspace defense_gis -o geoserver.yaml
```

### Örnek `plan` Çıktısı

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

## Mimari

Çok modüllü Java 21 Maven projesi:

```text
gsctl/
├── gsctl-core/     # Yeniden kullanılabilir Java SDK (model, YAML/env yükleyici, SLD doğrulayıcı, REST client, diff/plan/apply/export motorları)
├── gsctl-cli/      # Picocli CLI (validate, plan, apply, export, drift, ANSI/JSON çıktı, shaded fat JAR)
├── examples/       # Örnek geoserver.yaml + SLD stili
└── Dockerfile      # Çok aşamalı Alpine JRE 21 container imajı
```

### Bağımlılık Uygulama Sırası
- **Oluşturma / Güncelleme:** `workspace` → `style` → `datastore` → `coveragestore` → `layer` (FeatureType / Coverage)
- **Silme (`--prune`):** Ters sıra (önce katmanlar, sonra store'lar ve workspace'ler temiz şekilde silinir).

---

## Testler

```bash
# Hızlı birim ve WireMock HTTP testleri
./mvnw test

# Testcontainers ile gerçek GeoServer entegrasyon testleri (Docker gerekir)
./mvnw failsafe:integration-test failsafe:verify
```

---

## Yol Haritası (v0.2+)
- [ ] RBAC ve Güvenlik kuralları (`layers.properties`, roller, kullanıcı/grup erişim kuralları)
- [ ] Layer Groups ve GeoWebCache (GWC) tile cache konfigürasyonu
- [ ] Çoklu ortam overlay desteği (`base.yaml` + `prod.yaml`)
- [ ] GitHub Releases üzerinden GraalVM native binary dağıtımı

---

## Lisans

Apache License 2.0
