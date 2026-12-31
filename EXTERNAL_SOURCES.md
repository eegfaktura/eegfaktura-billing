# External sources

Every source outside this repository that the build, the tests or the running service depends
on. A new source is agreed with the maintainers first; its row is added here in the
same change. Licences were read from each
artifact's own POM in the local Maven repository on 2026-10-01.

## Build and toolchain

| Source | Used for | Version / licence | Trust / pinning |
|---|---|---|---|
| Maven Central (`repo.maven.apache.org`) | all dependencies and plugins | — | official |
| Maven wrapper (`.mvn/wrapper`) | `./mvnw` | Maven 3.8.7, wrapper 3.1.1; Apache-2.0 | pinned in `maven-wrapper.properties` |
| Docker Hub `maven:3-eclipse-temurin-21` | builder stage of the `Dockerfile`, local test runs | Apache-2.0 (Maven), GPLv2+CE (OpenJDK) | **floating tag** (`known-errors.md` #9) |
| Docker Hub `eclipse-temurin:21-jre-jammy` | runtime image | GPLv2+CE | **floating tag** (`known-errors.md` #9) |
| `quay.io/keycloak/keycloak:26.7` | token issuer of the local setup in `massdatatest/docker-compose.yaml` | Apache-2.0 | by minor tag; not used in the build or CI |
| GitHub Actions: `actions/checkout`, `docker/metadata-action`, `docker/login-action`, `docker/build-push-action`, `actions/attest-build-provenance`, Snyk | CI (`.github/workflows/`) | — | by major tag in `rolling-release.yml`; by SHA in `snyk.yml` |
| GitHub Actions in `test.yml` (pinned by commit SHA): `actions/checkout` v4.2.2 (2024-10-23), `actions/setup-java` v6.0.1 (2026-09-09), `actions/upload-artifact` v7.0.1 (2026-04-10) | build, test and coverage report in CI | MIT (actions repositories) | SHA verified with `git ls-remote` / GitHub API on 2026-10-01 |
| Trivy (`aquasecurity/trivy` release binary) | CI `security-scan.yml`: secrets in changed files, vulnerable dependencies, misconfigurations | 0.75.0 (2026-10-01); Apache-2.0 | SHA-256 checked in the workflow |
| OSV-Scanner (`google/osv-scanner` release binary) | CI `security-scan.yml`: vulnerable dependencies | 2.6.0 (2026-09-14); Apache-2.0 | SHA-256 checked in the workflow |
| Gitleaks (`gitleaks/gitleaks` release binary) | CI `security-scan.yml`: secrets in the new commits | 8.30.1 (2026-03-21); MIT | SHA-256 checked in the workflow |
| `actions/upload-artifact` v7.0.1, `actions/download-artifact` v8.0.1 (2026-03-11) in `security-scan.yml` | the poms of the sbt export between two jobs (unused here: no `build.sbt`) | MIT | by SHA `043fb46…`, `3e5f45b2cfb9172054b4087a40e8e0b5a5461e7c` |
| Trivy vulnerability/check databases, OSV database (osv.dev, deps.dev) | data the scanners fetch on every CI run | — | official; data, not pinned |
| Apache Maven (release binary) and `org.apache.maven.plugins:maven-dependency-plugin` in `security-scan.yml` | resolves the poms before the dependency scan, so Trivy does not ask Maven Central | 3.9.11 (2025-07-12), 3.8.1 (2024-10-24); Apache-2.0 | Maven checked by SHA-512 in the workflow; the plugin by exact version |
| `actions/cache` v4.2.3 (2025-03-19), `sbt/setup-sbt` v1.5.11 (2026-09-24) in `security-scan.yml` | cache of the resolved poms; sbt for the pom export (unused here: no `build.sbt`) | MIT | by SHA `5a3ec84…`, `6158cb0…` |
| Temurin JDK via `actions/setup-java` in `pr-checks.yml` | unit test job | 21.0.11+10; GPL-2.0 with Classpath Exception | exact version |
| `org.jacoco:jacoco-maven-plugin` | coverage report and gate (`pom.xml`) | 0.8.13 (Maven Central 2025-04-02); EPL-2.0 (from the POM) | exact version; build only, not in the jar |
| GitHub Container Registry `ghcr.io/eegfaktura/eegfaktura-billing` | where the image is published | AGPL-3.0 | tags per release |

## Libraries (runtime)

| Artifact | Used for | Version | Licence |
|---|---|---|---|
| Spring Boot starters (web, validation, data-jpa, flyway, security, oauth2-client, oauth2-resource-server, mail) | the service | 4.0.10 (parent POM) | Apache-2.0 |
| `org.postgresql:postgresql` | JDBC driver | from the Spring Boot parent | BSD-2-Clause |
| `org.flywaydb:flyway-database-postgresql` | schema migrations | from the Spring Boot parent | Apache-2.0 |
| `net.sf.jasperreports:jasperreports` | PDF documents | 7.0.7 | LGPL |
| `jasperreports-functions`, `-fonts`, `-jdt`, `-pdf` | report functions, fonts, compiler, PDF export | 7.0.2 | LGPL |
| `org.apache.poi:poi`, `poi-ooxml` | XLSX export | 5.4.1 | Apache-2.0 |
| `com.googlecode.owasp-java-html-sanitizer:owasp-java-html-sanitizer` | allowlist sanitizer for the EEG-edited mail texts (`mail-html-policy.json`) | 20261011.1 (2026-10-11) | Apache-2.0 and BSD-2-Clause (both in its parent POM) |
| `org.springdoc:springdoc-openapi-starter-webmvc-ui` | OpenAPI / Swagger UI | 3.0.3 | Apache-2.0 |
| `org.projectlombok:lombok` | accessors at compile time (not in the jar) | from the Spring Boot parent | MIT |

## Libraries (tests only)

| Artifact | Used for | Version | Licence |
|---|---|---|---|
| `spring-boot-starter-test` (JUnit 5, Mockito, AssertJ), `spring-boot-starter-webmvc-test`, `-data-jpa-test`, `-security-test` | tests | from the Spring Boot parent | EPL-2.0 / MIT / Apache-2.0 |
| `org.testcontainers:testcontainers-junit-jupiter`, `testcontainers-postgresql` | PostgreSQL in the integration tests | from the Spring Boot parent | MIT |
| Docker Hub PostgreSQL image (started by Testcontainers) | the test database (`PostgresContainerHolder`) and the separate contract database of M6 (`LegacyBaseDatabase`, same image) | `postgres:15.19-alpine`, pinned by digest in `PostgresContainerHolder.IMAGE` | PostgreSQL licence |
| `org.hamcrest:hamcrest-all` | assertions | 1.3 | BSD |
| `org.jacoco:jacoco-maven-plugin` | coverage (build time, agent in the test JVM) | 0.8.13 | EPL-2.0 |
| `net.datafaker:datafaker` | generated test data | 2.2.2 | Apache-2.0 |
| `com.auth0:java-jwt` | signs the tokens of the web tests (test scope; no longer in the application) | 4.5.0 | MIT |
| `org.json:json` | JSON classes for the JSONassert compare in the web tests (test scope; no longer in the application) | 20260719 | Public Domain |
| `org.apache.pdfbox:pdfbox` (with `pdfbox-io`, `fontbox`, same version) | reading the text of the generated PDFs in the billing scenarios (M3) | 3.0.8 (Maven Central 2026-07-08, latest release) | Apache-2.0 (licence header of the POM; `<licenses>` inherited from `org.apache:apache:39`); its optional Bouncy Castle dependencies are not pulled; `commons-logging` stays at 1.3.5 from JasperReports |
| `com.icegreen:greenmail` (core; without its `junit:junit` dependency, excluded in the POM) | local SMTP server in the mail tests (M5), started once per JVM by `support/GreenMailHolder` on a free port | 2.1.14 (Maven Central 2026-09-19, latest release) | Apache-2.0 (`<licenses>` of the parent `com.icegreen:greenmail-parent:2.1.14`); its `jakarta.mail-api`/`org.eclipse.angus:jakarta.mail`/`jakarta.activation-api` are managed by Spring Boot 4.0.10 to 2.1.5/2.0.5/2.1.4, the versions GreenMail declares; `angus-activation` 2.0.3 runtime |
| eegfaktura-v3 `billing-arithmetic-cases.json` (copied file, `src/test/resources/v3oracle/`) | expected item amounts for `BillingArithmeticOracleTests` (M3 optional item) | v3 commit `0b785d2`, file from `f6540a0`, sha256 `830d846c…` | AGPL-3.0 (same organisation); never fetched by the build, refreshed by hand |
| eegfaktura-v3 `docker/legacy-base/01, 02, 04, 05_….up.sql` and eegfaktura-backend `migrations/20260711120000_zvt_time_tariff.up.sql` (`81ab6f8`, 2026-09-26, copied 2026-10-21 as `06_…`) and `migrations/20261028130000_joining_fee.up.sql` (`9b3427b`, branch `feat/joining-fee`, copied 2026-10-27 as `07_…`, renamed 28.10.2026) and `migrations/20261106090000_billing_masterdata_eeg_area.up.sql` (`c3d89f2`, branch `feat/p2p-eva`, copied 2026-11-05 as `08_…`) and `migrations/20261116090000_joining_fee_text.up.sql` (`5dca2f1`, branch `feat/joining-fee-invoice-text`, copied 2026-11-16 as `09_…`) and `migrations/20261130090000_billing_masterdata_eeg_legal.up.sql` (`17d745f`, branch `feat/legal-in-billing-masterdata-263`, copied 2026-11-30 as `10_…`) (copied files, `src/test/resources/legacy-base/`) | builds the real legacy view `base.billing_masterdata` for the M6 view contract tests | v3 commit `ad120d1d712765f37c418b770e7c099f8bb4fd10` (2026-09-29; v3 copied them from `eegfaktura-backend/migrations` at `da3d505`), byte-identical (`cmp`), sha256 in the README there and in `LegacyMasterdataViewContractTests` | AGPL-3.0 (same organisation, same licence as billing); never fetched by the build, refreshed by hand |
| eegfaktura-v3 `backend/src/main/resources/db/migration/V190__billing_masterdata_v3.sql` (copied file, `src/test/resources/contracts/v3view/`) | column names of v3's `billing_masterdata_v3` for the M6 name check | v3 commit `0b785d2` (file last changed in `12514bc`), byte-identical, sha256 `cb9434d3…` | AGPL-3.0 (same organisation); never fetched by the build, refreshed by hand |
| Request/response fixtures from eegfaktura-web and eegfaktura-v3 (`src/test/resources/contracts/`) | caller contract tests (M6) | web `c37a0b7` (2026-09-27), v3 `0b785d2` (2026-10-01); written by hand from the callers' code, not copied files | AGPL-3.0 (same organisation); refresh steps in `contracts/README.md` |
| eegfaktura-v3 world snapshot (generated data, `src/test/resources/v3world/`) | realistic communities and allocations for `BillingV3WorldTests` (M3 optional item 1) | v3 commit `c75b60d`, seed 7, exported 2026-10-08 (master data again 2026-10-09), sha256 in the README there | AGPL-3.0 (same organisation); fictional data; never fetched by the build, refreshed by hand |

## Runtime services

| Service | Used for | Notes |
|---|---|---|
| PostgreSQL database `eegfaktura` | schema `billingj`; reads `base.billing_masterdata` | shared with the other services (`known-errors.md` #10) |
| Keycloak realm `EEGFaktura` | issues the tokens; billing verifies them with the keys of the realm (`JWT_ISSUER_URI`) | billing calls the realm for OIDC discovery and its signing keys |
| SMTP relay (`MAIL_HOST`, in the platform `eegfaktura-postfix`) | sending invoices by mail | |

No licence audit runs automatically yet; the licences above were checked by hand from the POMs.
