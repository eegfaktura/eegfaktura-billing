# Changelog

All notable changes to **eegfaktura-billing (Java invoicing/billing service)** are documented here.

The format is based on [Keep a Changelog](https://keepachangelog.com/), and
versioning follows the deployment release tags. Detailed diffs stay in the `git log`;
this changelog highlights the changes relevant for overview and operations.

Changes that are merged but not released yet are in `changelog.d/` (one file per pull request, see its
README); the release moves them here.

## [Unreleased]

## [1.19.0] – 2026-12-27

### Changed
- **CHANGELOG entries as one file per pull request in `changelog.d/`** (decided 2026-12-14): pull requests no longer
  conflict at `[Unreleased]`; the release folds the files into this CHANGELOG (format in `changelog.d/README.md`). CI
  skips commits that change only `CHANGELOG.md` and `changelog.d/` (release pull requests), as before for
  `CHANGELOG.md` alone.

### Changed (contract with eegfaktura-web and other callers)
- **A tenant refused in a controller answers 403, unreadable JSON and a malformed id answer 400** (known-errors #20, #31). Until now
  every controller except the mail template API answered these with 500. The body keeps its shape (`httpStatus`,
  `exception`); the 403 carries the message „Access denied“. eegfaktura-web needs no change. A caller that recognised a
  refused tenant by the 500 has to read the 403 first.

### Fixed
- **`mvnw` honours `JAVA_HOME`** (known-errors 261104-mm2). The wrapper blanked it and built with the first `javac` on
  the `PATH`.

## [1.18.0] – 2026-12-12

### Added
- **Send report of one run** (platform#309): `GET /api/billingRuns/{id}/mailReport` returns the same report object as
  an entry of `mailReports` for that run (tenant checked through the run, like the other per-run endpoints); 404 when
  the run does not exist or no document of the run has an outcome (e.g. mailed before 1.17.0). The list endpoint is unchanged. Caller: the
  send-report button on the billing run page in eegfaktura-web.

## [1.17.0] – 2026-12-12

### Added
- **Send report, stage 1** (platform#252): every mail run now stores the outcome per document
  (`billing_document.mail_outcome` = `HANDED_OVER`, `INVALID_ADDRESS`, `NO_MAIL_DOMAIN` or `FAILED`, with
  `mail_outcome_at` and a short German `mail_outcome_detail`; a new send overwrites) and the state of the domain check
  per run (`billing_run.mail_domain_check` = `CHECKED`, `UNAVAILABLE`, `OFF`), Flyway `V1_23`. New endpoint
  `GET /api/billingRuns/tenant/{tenantId}/mailReports` (tenant checked like `settlementState`): the last 20 runs of
  the community that have at least one outcome, newest first, with counts and the `problems` (documents not handed
  over, and handed over with address parts left out). Runs mailed before this release have no outcome and are not
  listed. **Contract change for eegfaktura-web** (new endpoint, new fields below). Delivery status of the receiving
  mail server (stage 2) is not part of this.
- **Domain check before sending** (platform#252): before a mail run billing asks the DNS per distinct domain, once per
  run, whether it takes mail (MX, else A/AAAA; NXDOMAIN, neither, or a Null-MX = no). Only a sure "no" keeps an address
  back (outcome `NO_MAIL_DOMAIN`, or the address is left out of a list); a timeout or DNS error never stops a mail.
  A self-test per run (MX of the domain of `MAIL_NO_REPLY_TO`) switches the check off for that run (`UNAVAILABLE`)
  where the DNS cannot answer external names. JDK only (JNDI DNS provider, in the runtime image), no new dependency.
  **New environment variable `BILLING_MAIL_DOMAIN_CHECK`** (default `true`; `false` = `OFF`, for networks that do not
  allow outgoing DNS queries), see the README.
- **Billing settings `ccToEeg` and `printIssuerPhone`** (platform#252, platform#305; `billing_config.cc_to_eeg` default
  false, `print_issuer_phone` default true, Flyway `V1_23`), in the `BillingConfig` GET/PUT. **Contract change for
  eegfaktura-web:** a PUT without one of the two fields keeps the stored value (an older web does not send them).

### Changed
- **Copy of the billing mails to the EEG only with `ccToEeg`** (platform#252). Until now every mail went to the member
  with the EEG's address (`issuer_mail` of the document) in Cc. Now the Cc is set only when the setting is on; it is
  read once per mail run at send time. **Behaviour change for all existing EEGs:** the setting starts off, so the copy
  stops with this release (announce it). The address stored on the document, and so on the PDF, is unchanged.
- **EEG phone number only with `printIssuerPhone`** (platform#305). When the setting is off, new documents are created
  without phone number (PDF and the contact block of the mail). Existing documents are unchanged; the default is on.
- A member whose addresses are all invalid, or all on a domain without mail, is no longer passed to the mail server
  (before: an error on the first, a bounce on the second). In the text protocol a member whose only address is on a dead
  domain is now an `FEHLER` line (before: `OK`, the mail bounced later), and a run in which every member is on a dead
  domain now ends `FAILED` (before: `SENT`), so it can be sent again. A dropped part of an address list adds
  `(nicht zugestellt, Domain nimmt keine Mails an: …)` to the protocol line. **Test and staging environments:** set
  `BILLING_MAIL_DOMAIN_CHECK=false` when the members use `example.com`/`.org`, `.local`, `.test` or `.invalid`
  (Null-MX/NXDOMAIN: those mails would not reach e.g. Mailpit). The self-test uses the domain of the no-reply sender
  (`MAIL_NO_REPLY_TO`): an internal sender domain without MX makes every run `UNAVAILABLE` (no check).
- **CI: the security scan restores the sbt cache** (shared `security-scan.yml`, synced from eegfaktura-testbench). Its
  "Build dependencies" job started sbt without a cache and fetched sbt and the build's plugins from Maven Central on every
  run (HTTP 429 in eda-xp on 2026-12-06); it now restores the repository's sbt cache, read only. The m2 cache key also
  follows `project/build.properties` and `project/*.scala` (W-261028-mm7). Without `build.sbt` nothing changes.
- **CI: the security scan also runs for a commit that changes only the CHANGELOG** (shared `security-scan.yml`).
  Such a commit skipped the whole scan, the secret scan included, and the next push's range starts after it; release
  commits still build no image (`rolling-release.yml`). The scan results kept for the CI report now carry the line numbers
  of misconfigurations (W-261207-mm2) and no scan metadata; the secrets summary names the range step's outcome.
- **CI: only the full test suite saves the Maven cache.** The unit and the full job shared setup-java's Maven cache,
  and the job that finished first saved it; when that was the unit job the plugins only `mvn verify` needs were
  missing (15 MB) and every full run fetched them again from Maven Central. The unit job now only restores the cache.
- **Send report: follow-ups of stage 1** (platform#306; response of `GET /api/billingRuns/tenant/{tenantId}/mailReports`
  unchanged, no contract change):
  - the report is read with a grouped count per run and outcome plus a query for the problem rows only, no longer by
    loading every document of the last 20 runs;
  - **DNS time budget per mail run** (`BILLING_MAIL_DOMAIN_CHECK_BUDGET_SECONDS`, default 30): once the summed lookup
    time of a run has reached it, the remaining domains are not asked (they count as accepting mail), answers already
    received stay valid, and the run is stored as `UNAVAILABLE` ("Domain-Prüfung nicht möglich" in the web). 0 = no
    lookups; a run can exceed the budget by at most one lookup;
  - the mail run no longer steers its flow with an exception for "not sent" (outcomes, protocol text and stored values
    unchanged);
  - a send failure with the SMTP error nested in another exception logs that SMTP error (type and message, address
    masked as before) instead of the outer exception;
  - an invalid address part that is in the member's and in the EEG's address is named once in the detail and in the
    run protocol.

## [1.16.0] – 2026-12-06

### Changed
- **Full-code review December 2026** (CQ 261205-mm3-2, -4, -6, -7, -8, -9, -11 to -19, -21; tracking billing 261205-mm3): unused code removed (service and repository methods, an unused mail overload and image branch, REST code in comments, unused imports, unused report parameters and fields, dead configuration keys and HELP.md); the XLSX export built from column lists; the item builders share their line-break, VAT and item helpers; the clearing-period parsing sits in one place (`ClearingPeriodIdentifierTool.parse`); the compiled default report is built once; the mail template collaborators are Spring beans; `JwtTokenService` builds the verifier once (again when the key file changes) and reads the claims from the verified token, so `org.json` leaves the application (test scope only); `BillingService.doBilling` moves into the test support; the integration tests share one Postgres container (`postgres:15.19-alpine`, pinned by digest) and one Spring context; three disabled tests of closed known errors run again. The accept/reject decisions of the token check are unchanged (pinned by new tests). Documents, exports (PDF pixel hash and XLSX parts compared before and after), mails, REST answers and the database schema are unchanged.
- **Code-quality review December 2026** (CQ 261205-mm1-1, -3 to -13; tracking billing 261205-mm1): one classifier for
  the kind of a document item (`BillingService.itemKind`) used by the PDF, the export and the participant amounts, with
  a test that pins the outputs of every item variant with and without item type; one query for the final runs that
  count (overlap check and settlement state); the recovery at start lets the update decide which RUNNING run it sets
  to FAILED; small clean-ups in code, tests and the provenance notes of the copied files. **Log:** the WARN line of a
  refused final run of a P2P/EVA community now carries `event.action=billing_run.refused` (was `billing.run.refused`,
  since 1.10.0), the same spelling as `billing_run.recovered`; a log filter or dashboard on the old value needs the new
  one. The recovery no longer writes the summary line „x of y billing runs … set to FAILED“ when a run changed between
  the read and the update; such a run is neither set nor named. Documents, exports, mails, REST answers and the
  database schema are unchanged (apart from the next entry).
- **`mailTemplateFallback` of a run comes from a column instead of a text search** (CQ 261205-mm1-2, platform#280):
  new column `billing_run.mail_template_fallback` (boolean, not null, default false, Flyway `V1_22`), written at the
  end of every mail run (true when the default text was sent because the EEG's own text could not be used, false
  otherwise). The migration sets it to true for existing runs whose stored send protocol holds the note „HINWEIS: Die
  angepasste E-Mail-Vorlage konnte nicht verwendet werden …“, so they keep their flag. The JSON field
  `mailTemplateFallback` of `BillingRunDTO` keeps its name and meaning (true only for a sent run, `SENT`); the note
  stays in the protocol. **Rollback:** an older image ignores the column (its inserts get the default) and never
  writes it, so a run re-sent on the older image keeps the value of its last send under this version. After rolling
  forward such a run can lose the hint (the older image fell back, the column says false) or show a stale one (a
  FAILED run that had fallen back was re-sent successfully with the EEG's own text, the column still says true). The
  column can stay.

### Fixed

- **A participant fee whose name starts with „Zählpunktgebühr“ is no longer counted as a metering point fee** (tracking billing 261205-mm2): the stored item type now decides the kind of a document item before the text; only items without item type (written before V1_18) keep the text rule. Visible only in the participant amounts (REST/overview), only for participant fees with such a name; PDF and export unchanged. The participant amounts are recalculated from the stored items on every read, so past runs show such a fee as a participant fee too.
- **The XLSX golden test passes on Linux again** (tracking billing 261206-mm1, pre-existing since the December review): it compared the line separator POI writes into `docProps/app.xml`, which differs between Windows and Linux; master CI was red. Test only, the export is unchanged.

### Security

- **Token check** (tracking billing 261205-mm4): security relevant — details not published.

## [1.15.1] – 2026-12-03

### Security
- **Spring Boot 4.0.10 / jackson-databind 2.21.8 and 3.1.8** (from Boot 4.0.9 / jackson-databind 2.21.7 and 3.1.7):
  fixes CVE-2026-110879 in `com.fasterxml.jackson.core:jackson-databind` and `tools.jackson.core:jackson-databind`.
  billing's own code activates no polymorphic typing; the upgrade removes the finding. The Boot patch release also
  brings the patch releases of its other managed libraries, among them Spring Framework 7.0.10 → 7.0.11, Spring
  Security 7.0.8 → 7.0.9, Spring Data 2025.1.8 → 2025.1.9, Hibernate Validator 9.0.2 → 9.0.3, Micrometer
  1.16.8 → 1.16.9 and AspectJ weaver 1.9.25.1 → 1.9.27.

## [1.15.0] – 2026-12-02

### Changed
- **The logo on the document is right-aligned** (vfeeg-development/eegfaktura-platform#261). The logo box on the
  first and on the following pages ends at the right text edge (where number, date and billing period end) instead of
  2 pt before it, and the logo sits at its right edge instead of its left. **Changes the print image for every
  community**: narrow logos move to the right; logos that fill the box stay practically where they were. The left
  side (recipient in the window of the envelope) and the mails are unchanged. Applies to the documents created by
  this version; existing PDFs are never rendered again (the PDF is made only in the billing run).
- **The label of the issuer's register number follows the legal form of the community**
  (vfeeg-development/eegfaktura-platform#263). Instead of the fixed „Firmennummer:“ the document prints „ZVR-Zahl:“
  for a Verein, „Firmenbuchnummer:“ for a Genossenschaft or Gesellschaft and „Registernummer:“ for the legal form
  „keine“ (backend 1.24.0); an empty field still prints no line. **Changes the print image for every community**
  (most of them are Vereine). **Only new documents:** the legal form is stored at the document when it is created
  (new column `billing_document.issuer_legal_form`, Flyway `V1_21`, additive, no backfill), and the label applies to
  the documents created by this version; documents created before, also drafts created before the rollout, keep
  „Firmennummer:“. The number is printed as the community stored it (no removal of a typed „ZVR“ or „FN“; the hint
  in eegfaktura-web asks for the number only). The master data in the backend are not changed. **Deploy
  eegfaktura-web#320 no later than billing** (an older web could not save the legal form). **Rollback:** billing
  first, then the backend migration down (eegfaktura-backend README, *Rollback to an older image*).

### Contract
- **Reads the new last column `eeg_legal` of `base.billing_masterdata`** (eegfaktura-backend migration
  `20261130090000_billing_masterdata_eeg_legal`, eegfaktura-backend#180). **Deploy backend before billing:** without
  the column every query of the master data fails. Test copy of the migration in
  `src/test/resources/legacy-base/10_…` (81 view columns).
- **New field `issuerLegalForm` (string, `null` for documents created before) in `BillingDocumentDTO`**, the answer
  of `GET /api/billingDocuments/{id}` and of the document lists. Additive, read by no caller yet;
  `responses/BillingDocumentDTO.json` updated.

### Fixed
- **Billing export: „Pos. Zählpunkttyp“ is filled on the metering point fee rows** (sheet „Details“) for billing
  runs from this version on: „Verbraucher“ or „Erzeuger“, the type of the fee's meter. The column was empty on these
  rows, which broke filters and pivot tables (hint from the pilot group). The fee item now stores the meter's type;
  the kWh outputs (PDF amount column and block subtotal, export unit „kWh“) recognise energy items by their item
  type instead of „has a type“, so the PDF, the participant amounts and the SEPA files stay unchanged, and the fee
  row keeps an empty unit. Documents billed before keep the empty cell (no data migration); items without an item
  type (before V1_18) render and export as before. `GET /api/billingDocumentItems/{id}` now also returns
  `meteringPointType` for a fee item of a new run (no known caller reads it). In pivot tables or filters by
  „Pos. Zählpunkttyp“, the fees of new runs now count under „Verbraucher“/„Erzeuger“ instead of „(leer)“; the fees
  of producer meters sit on the invoice. Rollback: if billing goes back to 1.14.0, the export of runs billed with this
  version shows „kWh“ as the unit on the fee rows (cosmetic; PDFs and amounts are unaffected).

## [1.14.0] – 2026-11-28

### Added
- **Billing run: `mailTemplateFallback`** (platform#280). `true` when the mails of the run went out (mail status
  SENT) with the default text because the community's own text of the mail „Rechnung / Gutschrift“ could not be used;
  `false` for a failed or running send. Derived from the run's mail protocol (the note `TEMPLATE_FALLBACK_NOTE` that
  billing writes there since 1.1.0, 22.10.2026), so it also holds for runs sent since then; no schema change. eegfaktura-web shows a hint for it below the send button.

### Contract
- **New field `mailTemplateFallback` (boolean, always written) in `BillingRunDTO`**, the answer of
  `GET /api/billingRuns/{id}` and of the run list. Additive: callers that ignore unknown fields (eegfaktura-web,
  eegfaktura-v3) are not affected. Read by eegfaktura-web (platform#280); `responses/BillingRunDTO.json` updated.

## [1.13.1] – 2026-11-28

### Fixed
- **The equipment number (Anlage-Nr.) is back on the documents** created from this version on (invoice, credit
  note, info document; vfeeg-development/eegfaktura-platform#265). Since 1.1.0 the block header of a metering point
  showed only `Zählpunkt <nr> - <name>`, and the "Anlage-Nr." line of the position rows was filtered out with the
  repeated name and metering point. The header now reads `Zählpunkt <nr> - <name> (Anlage-Nr. <nr>)`; with a tariff
  discount `(Anlage-Nr. <nr>, Rabatt <x> %)` in one parenthesis; without a name `Zählpunkt <nr> (Anlage-Nr. <nr>)`.
  Names and numbers are trimmed; blank ones are left out (a blank name no longer leaves a dangling ` - `).
  **Changes the print image** of every document with an equipment number (decided by the project team on
  23.11.2026). Documents already created are not regenerated; the Excel export is
  unchanged.

## [1.13.0] – 2026-11-16

### Added
- **Joining fee: the invoice shows the text of the tariff** (platform#260). The item of the joining fee takes its
  text from the member's membership fee tariff (`base.billing_masterdata.tariff_joining_fee_text`, tariff state at
  billing time like the amount) instead of the fixed „Beitrittsgebühr“; an empty text keeps „Beitrittsgebühr“.
  Tariffs get „Beitrittsgebühr“ by default, so documents change only where a community changed the text. Whether a
  member was charged still follows the item type `JOINING_FEE`, not the text: a changed text never charges the fee a
  second time. Final documents already created keep their text. The participant amounts count the joining fee only
  as joining fee, also when its text starts with „Zählpunktgebühr“ (the metering point fee sum went by text alone).
  The PDF sorts the member's items without a metering point by text, as before: a changed text can move the joining
  fee below the membership fee.

### Contract
- **Reads the new last column `tariff_joining_fee_text` of `base.billing_masterdata`** (eegfaktura-backend migration
  `20261116090000_joining_fee_text`). **Deploy backend before billing:** without the column every query of the master
  data fails. Test copy of the migration in `src/test/resources/legacy-base/09_…` (80 view columns).

### Changed
- Dependabot (Docker base images): no more major updates (legacy system, replaced by v3 in the medium term; majors
  only for security reasons, decision 23.10.2026), patch and minor updates come in one weekly grouped PR, new versions
  only after a 7-day cooldown. `eclipse-temurin` stays on 21 (LTS); the floating `maven:3-eclipse-temurin-21` build
  image is excluded. Security updates for the language ecosystems are unaffected.

## [1.12.0] – 2026-11-11

### Changed
- **Peer-to-peer and self-supply: preview yes, final run no** (platform#255, decision 11.11.2026): a billing run for a
  community of type P2P or EVA (`base.billing_masterdata.eeg_area`) is accepted as a **preview** and bills like any
  community („Vorlage-Rechnungen“). A **final** run is still refused before a run row is created, now with
  „Für Peer-to-Peer und Eigenversorgung erstellt eegfaktura nur eine Vorschau, keine endgültige Abrechnung.“ Before
  (since platform#229) preview and final were both refused. A preview run from before a switch to P2P/EVA can be
  repeated but not finalised.

### Fixed
- **Only a final run is mailed** (platform#255, pre-existing error): `GET /api/billingRuns/{id}/billingDocuments/sendmail`
  checked the mail status only, so a direct call could mail the documents of a preview (status NEW) to all members.
  Now it refuses every run that is not DONE before it claims the mail run, with „… nicht moeglich. Nur eine
  endgueltige Abrechnung wird versendet, Status = NEW“. web offers sending for DONE runs only, so nothing changes in
  the UI; it matters most for P2P/EVA, which have preview runs only.

## [1.11.0] – 2026-11-10

### Changed
- **Invoice PDF: thousands separator for all numbers** (platform#250, decision 09.11.2026): amounts of energy, prices,
  net, VAT and gross values and percentages print with a dot every three digits, e.g. „21.345,00 kWh“ and
  „1.234,56“ € instead of „21345,00 kWh“ and „1234,56“; values below 1.000 are unchanged. Texts billing writes into a
  document (e.g. the free kWh note) follow the same format. Applies to documents created from now on; existing
  documents keep their PDF. The Excel export writes numbers as number cells and is unchanged. In the column „Menge“
  a value that does not fit is printed in a smaller font (7 pt from about 100.000 kWh, a bold subtotal from about
  40.000 kWh) instead of moving „kWh“ to a second line — before, six-digit quantities wrapped already, and a large
  bold subtotal lost its number. Column widths are unchanged.
- **CI: no image build for a commit that only changes `CHANGELOG.md`** (platform#239): pushes and pull requests whose
  only change is the CHANGELOG, such as the release PR, skip the image build and the checks (PR checks, security
  scan, Snyk Code; the weekly schedules still run). Tag pushes still build. A release promotes
  the image of the last commit before the release PR; it has the same content.

## [1.10.1] – 2026-11-07

### Fixed
- **Recovery also covers a RUNNING run without a claim time and names every run** (eegfaktura-dev#54 #11): a RUNNING
  run whose `run_status_date_time` is `NULL` (the column is nullable) is set to FAILED like one claimed before the
  start; before, it kept blocking its period and an interval change. Instead of one line with the count, one WARN per
  run with the run id in the text, `event.action=billing_run.recovered` and the community as `tenant.id` (if a run
  changed between the read and the update, one summary line with the counts instead). A run whose
  claim time lies in the future at the check (clock or time zone changed) stays RUNNING and gets a WARN naming it
  (`event.action=billing_run.claimed_in_future`). The `tenant.id` format rule now lives in `LogFields.tenant`, used by
  `LogContextFilter` and the recovery.
- **A refused tenant writes one WARN instead of two ERRORs** (eegfaktura-dev#54 #10): a resource of another community
  (`TenantContext.validateTenant`) is the caller's error. Before, one request wrote `ERROR Tenant of the resource does
  not match…` and `ERROR Unhandled exception` with the stack trace, so any admin could raise the ERROR count at will.
  Now one `WARN` with `event.action=tenant.refused`; a new handler for `AccessDeniedException` in `RestExceptionHandler`
  answers as the catch-all did (500, `exception: AccessDeniedException`, no message) without logging. The status is
  unchanged (known-errors #20); the 403 comes with billing#101. A `Tenant` header the token does not grant
  (`JwtRequestFilter`, 403) still writes its WARN and Tomcat's `Servlet.service()` ERROR, unchanged.
- **A final run with an unknown period identifier is refused** (eegfaktura-dev#54 #9b): `POST /api/billing` with
  `preview: false` and a `clearingPeriodIdentifier` that does not name a year, half year, quarter or month
  (`Abr_Y-<year>[-<n>]`, `Abr_YH-<year>-1..2`, `Abr_YQ-<year>-1..4`, `Abr_YM-<year>-1..12`) answers 400 with
  „Unbekannter Abrechnungszeitraum: endgültig abgerechnet wird nur ein Jahr, Halbjahr, Quartal oder Monat.“ and creates
  no run. Before, such a run skipped the overlap check against final runs (R4) and could bill the same energy twice.
  eegfaktura-web and eegfaktura-v3 send only these forms (`Abr_<type>-<year>-<segment>`, a year with segment 0), so
  their runs are unchanged; previews are not checked, as before.

## [1.10.0] – 2026-11-06

### Security
- **The log encoder masks e-mail addresses, IBANs, JWTs and password values** (eegfaktura-dev#45 L8): `message`,
  `error.message` and `error.stack_trace` of the JSON format go through one filter (`LogText.masked`). Tenants, UUIDs,
  request ids and metering-point numbers stay readable. `LOG_FORMAT=text` (Q2) writes the same filtered and masked
  fields as one plain line (`EcsTextFormatter`, control characters escaped); before, Boot's console pattern wrote
  messages and stack traces unmasked. The two call-site filters of SMTP errors are gone, the formatter does it.
- **Test-mail warning without the tenant from the header** (Q8, tracking 261102-mm3): the text no longer names it; the
  line keeps the checked `tenant.id`.
- **One tenant rule for `tenant.id`** (Q7): the format check applies where the field is written, also to a tenant the
  token grants; a value without the format of a tenant leaves the field out.
- **No generated default password at start** (L9, tracking 261102-mm1): Spring's `UserDetailsServiceAutoConfiguration`
  is excluded. Its default user was never reachable, because login is by bearer token only (no httpBasic, no formLogin).
  Authentication is unchanged.
- **`tenant.id` of a superuser is validated** (L10): the raw `Tenant` header goes into `tenant.id` only with the format
  of a tenant, otherwise the field is left out. `support.access` stays.
- **No caller-chosen tenant in refusal lines** (L2): the warning and the exception of `JwtRequestFilter`, and the error
  line and the exception of `TenantContext.validateTenant`, no longer quote the `Tenant` header or a tenant from path,
  body or record. The messages changed accordingly; the status codes and the response bodies did not.

### Added
- **No billing for peer-to-peer (P2P) and self-supply (EVA) communities** (vfeeg-development/eegfaktura-platform#229,
  konzept-buergerenergie-eigenversorgung-p2p.md): `BillingMasterdata` reads the new last column `eeg_area` (text,
  `base.eeg.area`) of the backend view `base.billing_masterdata`. `POST /api/billing` (preview and final) answers
  **400** with „Für Peer-to-Peer und Eigenversorgung ist in eegfaktura keine Abrechnung vorgesehen.“ when a master-data
  row of the tenant has `eeg_area` `P2P` or `EVA`; checked after the tenant check and before a run is created or an
  existing run continued, so no `billing_run` row is written. The view has one row per participant: a P2P/EVA
  community **without participants** is not caught; its run is created and ends FAILED („Keine der übergebenen
  Energiemengen passt …“), without documents or mails. LOCAL, REGIONAL, BEG, GEA and a missing type (`NULL`) bill as
  before. No Flyway
  migration. **Deploy after the backend** migration that adds the column: without it every master-data read fails.
  Deploy order: eda-xp → backend → billing, admin-backend → admin, web → operator SQL.
  The refusal writes a WARN line `event.action=billing.run.refused` with the request's `tenant.id` and the community
  type in the message (eegfaktura-dev#56 #12); before, only the access line showed the 400.
- **Settlement state of a community** (platform#230, konzept-abrechnungsintervall.md): new read-only endpoint
  `GET /api/billingRuns/tenant/{tenantId}/settlementState` (bearer, `TenantContext.validateTenant`) answers
  `{"finalPeriods": [...], "runningPeriods": [...]}`: the clearing period identifiers of the final runs with documents
  (the runs the overlap check counts) and of the runs being calculated, without duplicates, `[]` when empty; sorted
  as text, not by time, callers must not rely on the order.
  Previews, failed runs and final runs without documents are not listed. eegfaktura-web passes it to
  eegfaktura-backend `POST /eeg/settlementinterval`. No schema change; existing endpoints unchanged.
- **Never-log test** (L11): `NeverLogSourceTests` reads the source and fails the build on a log statement that names
  personal data or credentials, or logs a whole value of a record with a personal component (Q1: identifiers split
  into words and compared with the common word list, string literals not scanned). An exception needs an allowlist
  entry with a reason.
- **Start-up line and `deployment.environment`** (L14, Q7): one line, message `service start`,
  `event.action=service.start`, `service.version` and `log.effective_level`, at every `LOG_LEVEL`. `LOG_LEVEL=warning`
  is accepted as `warn`. New optional env `DEPLOYMENT_ENVIRONMENT`, written as `deployment.environment` into every
  JSON line; unset, the field is left out.

### Fixed
- **A run left RUNNING by a crash or restart is no longer stuck** (tracking billing 261105-mm1): at start, every run
  with status RUNNING claimed before the JVM started is set to FAILED with the error summary „Berechnung abgebrochen
  (billing wurde neu gestartet). Bitte den Lauf erneut starten.“ and one WARN line with the count. FAILED can be
  claimed again, so the run can be restarted; before, the row blocked its period (and, with the settlement state, an
  interval change) until an operator fixed it. Assumes one billing instance at a time (one replica, strategy
  `Recreate` in eegfaktura-gitops `base/billing.yaml`); with several instances this would fail a run another instance
  is still calculating.
- **`request.id` and `tenant.id` also on the lines of an error dispatch after `sendError`** (L12); the lines of a
  request and of the asynchronous billing run already carried them and are now covered by tests.

### Changed
- **Logging code-quality review** (eegfaktura-dev#45 Q1–Q8): `LogFormatTests` test the formatters and the start line
  directly, without Spring restarts or global logging state (Q3); `NoDefaultUserTests` without output capture (Q4);
  refusal lines found by logger and level instead of their text (Q5); `RequestLogFilter` catches `Throwable` with
  precise rethrow (Q6). The fields of the JSON line are unchanged; changed texts: start line (Q7), test-mail warning (Q8).

## [1.9.0] – 2026-11-02

### Security
- **Spring Boot 4.0.9 / Spring Framework 7.0.10 / Spring Security 7.0.8** (from Boot 3.5.16 / Framework 6.2.19): fixes
  CVE-2026-47884 (critical, `XsltView` path limitation → SSRF/RCE) and CVE-2026-47890 (SSE stream corruption with view
  fragments) in `spring-webmvc`. Neither has a fix in the 6.2 line. billing uses neither `XsltView` nor SSE, so the
  vulnerable code paths were not reachable; the upgrade removes the findings. Tomcat moves from 10.1.60 to 11.0.27.

### Changed
- Upgrade-related changes: JSON via Jackson 3 with `spring.jackson.use-jackson2-defaults=true`
  (same wire format as before, pinned by `JsonWireFormatTests`; a bucket's lower-case `kwh` stays readable as an alias),
  Hibernate 7.2
  (the four VAT columns of `billing_document` now carry an explicit name — the new default naming
  strategy would map `vat1Percent` to `vat1_percent`), Flyway 11.14 with the new
  `spring-boot-starter-flyway` (without it Boot 4 would no longer run the migrations), springdoc 3.0.3,
  Testcontainers 2.0. No new migration, the JWT check (RS256, own filter with `java-jwt`) is unchanged.
- **springdoc (API docs and Swagger UI) is now off by default**; enable it with `SPRINGDOC_ENABLED=true`
  (default on only in the local `dev` profile). Before, `/v3/api-docs` failed with 500 on Boot 3.5
  (springdoc 2.3.0); enabled, it answers 200 for a valid EEG_ADMIN token and stays 403 without one. Off, the static
  files of the UI under `/webjars/swagger-ui/` stay reachable with an EEG_ADMIN token, without any API data.

## [1.8.1] – 2026-11-02

### Fixed
- **A final run that overlaps a final run is refused** (eegfaktura-dev tracking billing 261031-mm5). The check on a run
  compared type and identifier only, so a final run of March and one of the first quarter both went through and the energy
  of March stood on two documents. `POST /api/billing` now answers **409** with the period in `abstractText`, and
  no run is created; a final run accepted while an overlapping one was still running ends `FAILED` with the same text.
  The check ignores the case of the tenant, so it also stops the same period under another spelling. Periods side by side, a change of the interval between periods, previews and runs without documents
  are not refused. **Known limit:** final runs cannot be deleted, so a community that wants to replace months by a quarter
  needs support. Existing documents are not changed. **Contract:** new reason for the existing 409, the text contains
  „abgeschlossen“: eegfaktura-web shows it, eegfaktura-v3 (`BillingErrors.startRefusal`) maps it to a closed run and drops the text until it is changed.

## [1.8.0] – 2026-10-31

### Changed
- **Logs are JSON now — this changes what operators and Dynatrace receive from billing** (logging concept
  W-261008-ca2, alignment 2026-10-30). Every log line is one JSON object on stdout with flat ECS names, the same as
  the other services: `@timestamp` (UTC, ms), `log.level` (lower case), `log.logger`, `service.name`
  (`eegfaktura-billing`), `service.version`, `message`, and per request `request.id`, `trace.id`/`span.id`,
  `tenant.id`, `client.id`, `event.action`; errors as `error.type`/`error.message`/`error.stack_trace` in the same
  record. Other MDC entries and Spring's `process.*`/`ecs.version` are not written (whitelist). New environment
  variables: `LOG_FORMAT=json|text` (default `json`; JSON mode also switches the start banner off),
  `LOG_LEVEL=trace|debug|info|warn|error` (default `info`, an unknown value stops the start; the access lines stay at
  every level), `SERVICE_VERSION` (identifies the build: set by the image build to the commit SHA, or the version for a
  tag build; default `dev` — a promoted prod/pilot image is a re-tagged dev build, so its release version is the image
  tag (the deployment's `image:`), not `service.version`). Text lines from parse rules on the old format no longer match.
- **One access line per HTTP request** (`event.action=http.access`, logger `org.vfeeg.eegfaktura.billing.access`):
  `http.request.method`, `http.route` (the route template, never the path with ids, no query; missing when the router
  never saw the request), `http.response.status_code`, `event.outcome` (`success`/`refused` for 401 and 403/
  `failure`), `event.duration` in nanoseconds, `request.id`, and after the token check `tenant.id` (the requested
  tenant, when the token grants it) and `client.id` (the token's `azp`, the Keycloak client, not a person). **A
  superuser (operator/support) on a tenant its token does not name is logged with that `tenant.id` plus
  `support.access=true`.** Message text `<METHOD> <route> <status>`. A request refused by an exception (foreign tenant)
  is logged after the container's error dispatch with the status the client gets. Known limit: when the client
  aborts before the response is committed (`ClientAbortException`) and Tomcat skips the error dispatch, that request
  has no access line. No user, e-mail,
  IP or user agent (no user tracking, decided 2026-10-29). `X-Request-Id` is taken over when it matches
  `[A-Za-z0-9._:-]{1,128}`, otherwise generated (32 hex), and returned as response header; `traceparent` only when
  valid. Billing had no access log before, so nothing with IP or user agent was switched off.
- A billing run started in the background logs with the `request.id`/`tenant.id` of the request that started it.

### Fixed
- **Documents with amount 0 are no longer stored** (eegfaktura-dev tracking billing 13). Every participant's invoice
  and producer document, with items, was saved before the amounts were known; one with amount 0 stayed behind without
  a run. Documents and items are now saved only when the document is issued. No amount, number, PDF, Excel or ZIP
  changes: a document with amount 0 was never part of a run. **Existing rows without a run stay as they are**;
  `GET /api/billingDocuments/tenant/{tenantId}/{year}`, which failed on them with a 500, skips them and answers.
- **The mail status of a billing run tells what happened** (eegfaktura-dev tracking billing 18). **New value `FAILED`
  in `billing_run.mail_status` / `BillingRunDTO.mailStatus`:** documents existed and no mail went out. Before, such a
  run ended `SENT`. An exception outside the per-document handling no longer leaves `IN PROGRESS`: the run ends
  `FAILED`, or `SENT` when mails went out, with a note in the protocol. Two simultaneous mail runs: one conditional
  update has one winner, the other call is refused. **A `FAILED` run can be sent again** (decision 2026-10-31): no send
  reported success; the new run replaces the protocol. A mail the relay took although the send reported an error (a
  timeout after the data) would go out a second time. Every other status refuses a
  further mail run, and a run with some failed mails stays `SENT` (the protocol lists them). **Web:** the button
  „Erneut senden“ comes with web; an older web shows a `FAILED` run as „Wird versendet …“. eegfaktura-v3
  (`BillingMapper.mailStatus`) maps an unknown value to `PARTIAL` until it knows `FAILED`. A process killed during a mail run still
  leaves `IN PROGRESS`.
- **`DELETE /api/billingRuns/{id}` works on a run with preview documents and refuses final ones** (eegfaktura-dev
  tracking billing 22). It failed with a 500 on the foreign key for every run with documents. A run in status NEW or
  FAILED now goes with its preview documents, items, files and PDFs. **Refused with 409** (`ErrorResponse` with the
  German text in `error`), nothing changes: a RUNNING run, a run with a document that has a final number in any
  status, and a run with documents in any other status. **Contract:** new 409 refusal; a run without documents goes as
  before, in any status except RUNNING. No schema change, no cascade. eegfaktura-web does not call this endpoint.
  **Known limit:** this protects the delete API only. A new calculation of a NEW or FAILED run still replaces the
  run's documents without looking at their numbers. A failed final run rolls back with its numbers, so this needs a
  run that already holds numbered documents, which only an older release can have left; such documents would be
  deleted and leave gaps in the number sequence.
- **The log no longer contains the user name of a refused tenant request** (`JwtRequestFilter` wrote
  `preferred_username`, often an e-mail address) **nor the recipient address of a failed mail** (error message and
  stack trace of the invoice mail and of the test mail; tracking billing 261008-ca3): the exception of a failed send
  names the billing document, an SMTP failure is logged with its type and the masked message, other failures keep the
  stack trace. Unhandled exceptions are logged as one ERROR line instead of `printStackTrace` on stderr (#28); those
  that quote input values (unreadable body, constraint/SQL errors, type mismatch) only with their type (at DEBUG the
  stack frames, still without the messages). A mail without a valid recipient no longer quotes the address in its
  error. Failed billing run log line: billing 261030-mm1 — security relevant, details not published. Text format
  (`LOG_FORMAT=text`) shows the key-value pairs of a line. A rejected token (expired, invalid) is one DEBUG line with its type instead of a WARN with message and stack
  trace per request.
- **Test: a failed billing run leaves nothing behind, checked through the launcher** (eegfaktura-dev tracking billing 12).
  The code was fixed in 1.0.8 (the calculation rolls back, `BillingRunLauncher` records the run as FAILED); the scenario
  test `s04_threeVatRatesFailAndLeaveNothingBehind` was still disabled and called the old synchronous path. It now
  accepts, claims and launches the run like the start endpoint and is enabled. No change in behaviour.
- **Export, mail run and deletion of a billing run: database locks per run, refused instead of waiting** (eegfaktura-dev
  tracking billing 14). The in-memory lock per community (`InMemoryLockRepository`) let a third request in next to a
  waiting second one, expired after 15 minutes and did not hold across replicas. Now PostgreSQL advisory locks per
  billing run (like the final-run lock) guard `GET /api/billingRuns/{id}/billingDocuments/xlsx`, `…/archive`,
  `…/sendmail` and `DELETE /api/billingRuns/{id}`: exports only read and run next to each other and next to a mail run;
  a second mail run of the same run, a deletion while an export or mail run of the run is busy, and an export or mail
  run during a deletion are refused. **What callers see (eegfaktura-web):** those requests get **409** at once
  (before: they waited until the first had finished). **Contract (additive):** this 409 body (`ErrorResponse`) carries
  the new field `error` with the German text („Dieser Abrechnungslauf wird gerade bearbeitet …“), which the web's
  `handleErrors` shows; every other error body is unchanged (`error` is left out when not set; eegfaktura-v3's
  `LegacyErrorResponse` ignores unknown fields). Requests for different runs of a community no longer wait for
  each other. Answers are otherwise unchanged (sendmail still answers 500 with the text for its own refusals, e.g.
  mails already sent). The mail run keeps committing its status steps one by one: its locks are session locks on a
  connection of its own (not idle in a transaction), released explicitly; a failure while releasing them is logged and
  does not replace the mail run's answer.
- **A billing run request without `preview` is refused instead of running as a final run** (eegfaktura-dev tracking
  billing 34, decided 2026-10-29). **Contract (callers eegfaktura-web, eegfaktura-v3 `BillingClient`):** `POST /api/billing`
  now requires the key `preview` (true or false). Without it — missing, `null`, or misspelt such as `isPreview` — the
  answer is **400** (`ErrorResponse` with the field error `preview`) and no run is created or started; before, the
  request silently ran as a **final** run (document numbers consumed, run closed). Both callers always send `preview`
  (web: `ParticipantPane` `onDoBilling`; v3: `LegacyDoBillingParams`), so their requests are unchanged.
- **Document number prefixes with blanks: " R" and "R" are one sequence** (eegfaktura-dev tracking billing 15). The prefix
  was used untrimmed to find the last number but printed trimmed, so a prefix saved with a leading or trailing blank
  started its own sequence and could print a number that was already issued (the run then failed on the unique
  document number). The prefix is now trimmed when the billing configuration is saved and when the last number is
  read (numbers stored earlier with the untrimmed prefix count too), so both spellings continue one sequence. Where
  a community already has numbers under both spellings, the next number follows the higher of the two.
- **Logo and footer images stored before 1.2.0 get the community as owner** (eegfaktura-dev tracking billing 32, data
  part). Migration `V1_20` sets `file_data.tenant_id` for images without one, from the billing configuration that
  references them as logo or footer image — only when the configurations of exactly one community reference the
  row and nothing else does (no document PDF, no custom template, no mail-text image). `GET /api/fileData/{id}` then
  returns these images to their community (before: refused); every other row stays unchanged.

### Security
- **CI: the release workflow pins its actions by commit SHA** (eegfaktura-dev tracking W-261028-mm6). `rolling-release.yml`
  builds and pushes the shipped image, but used floating tags (`@v4`, `@v3`, …); a moved tag ran in the job that holds
  the push credentials. Now every action is pinned to a commit, the same SHAs `pr-checks.yml` and `security-scan.yml` already
  use where the action is the same, otherwise the commit the floating tag pointed to on 2026-10-28.

## [1.7.0] – 2026-10-28

### Fixed
- **A billing run without amounts, or whose amounts match no member, no longer ends as completed** (platform#189). **Contract (callers
  eegfaktura-web, eegfaktura-v3 `BillingClient`):** `POST /api/billing` (preview and final) with an empty or missing
  `allocations` list is now refused with **400** and `abstractText` „Keine Energiemengen für die Abrechnung übergeben
  – bitte die Seite neu laden und die Energiedaten des Zeitraums laden.“; no billing run row is created (before: 202,
  the run ended DONE, or NEW for a preview, with no document). When `allocations` are sent but none matches a
  member/metering point of `base.billing_masterdata`, the run now ends **FAILED** with the `errorSummary`
  „Abrechnung fehlgeschlagen: Keine der übergebenen Energiemengen passt zu einem Mitglied/Zählpunkt der Stammdaten –
  es wurde kein Beleg erstellt.“ (nothing is written — documents of an earlier preview of the run stay, as with
  every FAILED run; the run can be restarted). Runs where at least one amount
  matches are unchanged. A period with no energy at all therefore gives no run, also when members are marked
  „Beitrittsgebühr nachverrechnen“: their fee stays requested and is billed with the first run with energy (decided
  28.10.2026; before, such a run wrote fee-only invoices).

### Security
- **Security: the Spring profile `dev` no longer opens the API.** `DevSecurityConfig` (profile `dev`) replaced the
  JWT security chain with one that only disabled CSRF, so every endpoint answered without a token whenever the
  profile was switched on. No deployment uses that profile (gitops, platform, docker-compose checked 28.10.2026); the
  class is removed and the JWT chain applies in every profile. Found while assessing the Snyk Code alert
  `java/DisablesCSRFProtection` (dismissed as false positive: bearer-only, stateless API).

## [1.6.0] – 2026-10-28

### Added
- **One-time joining fee („Beitrittsgebühr“)** (konzept-beitrittsgebuehr.md, platform#217). **Deploy order: the
  eegfaktura-backend migration `20261028130000_joining_fee` first** — billing reads three new columns of the view
  `base.billing_masterdata` (`tariff_joining_fee`, `tariff_joining_fee_use_vat`, `tariff_joining_fee_vat_in_percent`,
  from the member's EEG tariff); against the old view every run fails. Rules: the fee is due in the member's first
  final run with an energy item (consumption or feed-in) when the EEG tariff has a fee > 0 and the community has no
  final document (run DONE) with an energy item or a joining fee for the member yet — existing members count as
  paid. It is billed once as the item „Beitrittsgebühr“ (1 × amount €, no discount, own VAT setting, 0 % with
  „USt nein“) on the **invoice**, never on a credit note or INFO document; a pure producer gets an own invoice.
  Previews show it without consuming it; deleting a final run makes it due again unless the member has another
  final document with energy (then „Gebühr anfordern“ charges it in the next final run). **New item on printed invoices**
  (rendered like the membership fee, after the metering-point blocks); invoices of tariffs without a fee are
  unchanged.
- Flyway `V1_18`: column `billing_document_item.item_type` (`ENERGY`, `PARTICIPANT_FEE`, `METERING_POINT_FEE`,
  `JOINING_FEE`; every new item gets it, older items stay empty and their energy items are recognised by metering
  point and a text not starting with „Zählpunktgebühr“) and index `billing_document(tenant_id, participant_id)`.
  Rollback: older image, column and index may stay.
- **Contract (caller eegfaktura-web):** `GET /api/billingDocuments/tenant/{tenantId}/joiningFeeState` (role
  `EEG_ADMIN`, `Tenant` header, path tenant validated) →
  `[{"participantId", "energyBilled", "joiningFee": {"documentNumber", "documentDate"} | null}]` for every member
  with a final document of the community (others are absent).
- **Contract (callers eegfaktura-web, eegfaktura-v3 `BillingClient` — additive):** `ParticipantAmount.joiningFee`
  (gross, 0 when none) in `POST /api/billing` results and `GET /api/billingRuns/{id}/participantAmounts`; the joining
  fee no longer ends up in `participantFee`.
- **Joining fee per member: charge later, paid outside eegfaktura** (extension 27.10.2026 of the concept). Flyway
  `V1_19`: table `billing_joining_fee_record`, one row per (tenant, member) with `kind` `CHARGE_REQUESTED` or
  `PAID_EXTERNALLY`, `paid_on`, `note` (free text, at most 200 characters, never logged), `created_by` (user of the
  token), `created_at`. Due rule now: fee > 0, no final document with the fee, not paid externally, and either the
  first energy billing or a request. A requested member is charged in the next final run even when already billed
  with energy; without a metering point in the run it gets an own invoice with only the fee (a member in the run
  without energy gets the fee on its usual invoice). Previews do not consume a request; after deleting the run the
  fee is due again and the request stays. **Rollback note:** an older image ignores the table (requests are not
  charged, members paid externally get the automatic fee) — check rows `PAID_EXTERNALLY` without a fee document
  before rolling back.
- **Contract (caller eegfaktura-web):** `PUT /api/billingDocuments/tenant/{tenantId}/participants/{participantId}/joiningFee`
  with `{"kind": "CHARGE_REQUESTED"}` or `{"kind": "PAID_EXTERNALLY", "paidOn": "YYYY-MM-DD", "note": "…"}` → 204
  (creates or replaces the member's record, so the two kinds exclude each other); `DELETE` on the same path → 204
  (idempotent). Both answer 409 once a final document with the fee exists; PUT answers 400 for a missing/unknown
  kind, a missing, malformed or future `paidOn`, `paidOn`/`note` with `CHARGE_REQUESTED`, a note over 200 characters
  or a member id that is no UUID. `joiningFeeState` gains `requested` (bool, request not billed yet) and
  `paidExternally` (`{"paidOn", "note"}` or null) and also lists members that only have a record.
- **Final runs of one community run one at a time** (PostgreSQL transaction advisory lock per tenant, two-key so it
  does not meet other advisory locks, the first step of a final run; previews take no lock). A second final run of
  the community does not wait (decided 28.10.2026, so no billing thread waits and other communities are never held
  up): it ends FAILED at once with „Ein endgültiger Abrechnungslauf dieser Gemeinschaft läuft gerade – bitte nach
  dessen Ende erneut starten“. The joining fee records (`PUT`/`DELETE …/joiningFee`) answer 409 while a final run
  of the community runs, because the run reads them once. Records are stored with the tenant in upper case.

### Changed
- **Abort text for a third VAT rate** (callers eegfaktura-web and eegfaktura-v3 show the run's `errorSummary`; the
  prefix „Abrechnung fehlgeschlagen: “ is unchanged): instead of „More than 2 VAT rates not supported. Rate 1=…“ the
  run now reports „Mitglied <member number>: mehr als zwei verschiedene USt-Sätze über 0 % auf einem Beleg (20,00 %,
  10,00 %, 13,00 %). Bitte die USt-Sätze der Tarife prüfen.“ — the member number, never the name (also logged).
- Tests: `BillingScenarioFeeTests.s07` (participant fee with VAT on but no rate → billed with 0 %) runs again;
  known-errors #17 was fixed by upstream #51 (`b373fcc`), the test stayed disabled. No change to the service.

### Fixed
- **CI: the Snyk Code scan fails visibly when it cannot run.** An invalid `SNYK_TOKEN` ended the weekly and
  push scan green without any result (`continue-on-error`); now only „issues found“ keeps the run green (the
  issues go to Code Scanning), an authentication or tool error fails it. The Snyk CLI is pinned to 1.1308.1
  instead of the latest version.
- Document numbers of two final runs of one community started at the same time (known-errors #15): the second
  run is now refused at once while the first runs (see Added), so it never fails on the unique constraint
  (tenant, document number) with a duplicate number.


## [1.5.0] – 2026-10-27

### Fixed
- **Visible change on printed documents — VAT of items with „USt nein“** (261027-mm1, also known-errors #16):
  energy items, the membership fee and the consumer meter-point fee of a tariff with „USt nein“ kept the VAT rate
  stored in the tariff. The VAT column of these items now shows **0 %**; they no longer count as a VAT rate, so
  the document no longer shows a sum line „USt 20,00 %: 0,00 €“ for them; the Excel export of the run shows 0 in
  „Pos. UST %“ and no such rate in „UST Satz 1/2 (%)“ — for a document with only „USt nein“ items the columns „UST Satz 1/2 (%)“ and „UST Satz 1/2 Summe (Euro)“ are now empty (were: rate 20, sum 0). A rate left in a „USt nein“ tariff no longer causes the abort
  „More than 2 VAT rates not supported“ or a second VAT column. VAT rates are compared numerically: `20` and `20.0`
  are one rate (before: two sums or the abort). Net, VAT and gross amounts are unchanged; inform the
  communities (pilot group first) before the rollout.

## [1.4.0] – 2026-10-27

### Changed
- **Visible change — entry names in the document ZIP of a run** (`GET /api/billingRuns/{id}/billingDocuments/archive`,
  platform#221): the number in front of each file name (a hash of the internal file id) is gone. Invoices and credit
  notes keep their file name as stored (`Abr_YM-2025-6_Rechnung_RG202500304.pdf`, unique by the document number);
  preview and INFO documents get the member number before `.pdf`
  (`Abr_YM-2025-6_Rechnung_Vorschau_<member number>.pdf`; characters `/ \ : * ? " < > |` become `_`, no suffix
  without a member number); a name that still occurs twice gets ` (2)`, ` (3)` (unlike `_<member number>`, so a counter never looks like a member number) … in a stable order (by name, then file
  id). Communities that sort or match the unpacked files by the old names need to adapt. Unchanged: the response
  shape of the endpoint, the stored file name, the PDF itself and the name of the single-document download.

## [1.3.0] – 2026-10-26

### Added
- **Fixed footer in the `billing-document` mail**: every mail (send run, default and stored text, preview
  and test mail) ends with `versandt durch EEG Faktura, ein Service des VFEEG - https://vfeeg.org/`,
  appended by the server after the sanitized body (HTML and the derived plain-text part); it is not
  editable and not part of the stored text. The list and GET of `/api/mailtemplates` return it as the new
  field `fixedFooter` (additive contract change, same field as in eegfaktura-backend; the web shows it
  below the editor and nothing when the field is missing, so the deploy order is not critical — billing
  before or together with the web).
- **Font size in mail texts**: `mail-html-policy.json` version 2 (identical copy in eegfaktura-backend)
  allows `font-size` `13px` and `20px` in the `style` of `p`, `h1`–`h3` and `li`, also together with
  `text-align`; other sizes and units are dropped. New cases in the shared `mail-html-policy-cases.json`.
- **Link rules in the `billing-document` mail text** (Variante A, decided 2026-10-26, same rules as in
  eegfaktura-backend): no links to IP addresses (IPv4, IPv6, numeric hosts), none to URL shorteners (list
  `links.blockedHosts` in the shared `mail-html-policy.json`, also their subdomains), a link text that shows
  an address (`https://…`, `www.…`, a bare domain, an e-mail address) must show the link's own host/address,
  at most 3 links and links to at most 2 main domains per text (the last two labels, or three after a
  `secondLevelSuffixes` entry such as `co.at`/`gv.at`, so subdomains of one main domain count once; mailto links
  count as links, not as domains; the fixed footer is not counted). A link text that is a file name
  (`fileExtensions`, e.g. `anleitung.pdf`) is not an address. Save, preview and test mail answer 400 in the existing error format with a
  German message per broken rule. A stored text that breaks the rules is not changed; at send time it counts
  as not renderable → the default text is sent and the send protocol carries the existing fallback note.
  `limits` of the definition has the new fields `maxLinks` and `maxLinkDomains` (additive). Shared cases:
  `mail-link-cases.json` (identical in eegfaktura-backend).
  Link texts are read as the reader sees them, with the same algorithm as eegfaktura-backend: zero-width
  characters are removed, every Unicode space (also NBSP) separates words, and every word that is an address
  (`…://…`, `www.…`, an e-mail address, a bare domain; surrounding quotes and punctuation stripped) must match
  the target — „Mehr unter https://eeg.at“ is fine, `a@b`, `office@eeg` and `z.B.` are no address, a `mailto:`
  with `%40` matches its text. The host dots `。` `．` `｡` count as `.` (`bit。ly` is a shortener); a single hex
  word like `cafe` is a host name, not an IP. **No placeholder inside a link** (new key `placeholder-in-link`,
  „Platzhalter dürfen nicht in einem Link stehen: Name der EEG“): at send time `eeg.email` would show another
  address than the target. The sanitizer now drops the links the backend drops, so both give the same verdict:
  an https link whose host part has a backslash, `%`, `^`, `{`, `|`, `}` or a backtick, an unclosed IPv6
  bracket or a port that is no number, and any URL with a space (e.g. `mailto: office@…`, before kept as `%20`);
  the link text stays. Also dropped as in the backend: an https link with more than one port (`bit.ly:80:90`),
  with user info outside Go's characters (e.g. `ü@`), with a bracket that holds no IPv6 address (`[abc]`,
  `[1.2.3.4]`) or with a control character; Unicode spaces (also NBSP) around a URL are trimmed.
  **Host characters:** a link whose host has other characters than ASCII letters, digits, `-` and `.` (fullwidth
  letters or digits, soft hyphen, zero-width characters, umlauts) is refused (new key `bad-host`, „Die
  Linkadresse enthält ungültige Zeichen: münchen.at“); an umlaut domain has to be written in its `xn--` form
  (`xn--mnchen-3ya.at`). Link texts: invisible format characters (Unicode `Cf`, e.g. soft hyphen) are removed,
  fullwidth ASCII counts as ASCII, a word also ends at a `:` not followed by `//` (`Website:bank.at`),
  punctuation and symbols at both ends of a word are stripped (`»bank.at«`, `bank.at…`, `→bank.at`; a final `/`
  stays), the alt text of an image inside a link counts as link text, and `www.eeg.at:443` shows the host
  `eeg.at`. Hosts and `mailto` addresses are compared with ASCII-only lower-casing (`İnfo@` is not `info@`); a
  `mailto` address is trimmed of Unicode spaces (also NBSP) after percent-decoding.

### Security
- **Uploaded mail images are re-encoded** (`/api/mailtemplates/{key}/files`, kind `image`): after the content
  type check the dimensions are read without decoding (more than 1200 px wide, 4000 px high or 4.8 million
  pixels → 400 „Das Bild ist zu groß …“), then the image is decoded and written again with JDK ImageIO in the
  same format (PNG lossless, JPEG quality 0.8, RGB); only these bytes are stored — EXIF/GPS, comments and data
  appended to the file are dropped. A file that does not decode → 400 „Das Bild kann nicht gelesen werden.“
  (also e.g. CMYK JPEGs). The byte limits apply to the re-encoded image. Already stored images are unchanged.

### Changed
- Default text of `billing-document` without the eegfaktura logo on top (the fixed footer names the
  sender); `defaultVersion` 1 → 2, so EEGs with an own text see the "default changed" notice. Stored texts
  are not migrated; one that still contains `mailfile:eegfaktura-logo` keeps showing the built-in logo.

## [1.2.0] – 2026-10-26

### Added
- **Editable member mail text (`billing-document`)** (konzept-mail-texte-editierbar.md): an EEG admin edits
  subject and text of the invoice/credit note mail under `/api/mailtemplates` (same schema as the backend:
  list, get, PUT with version stamp → 409 on a stale version, DELETE = back to the default, image upload,
  preview, test mail). Text is sanitized server-side with OWASP java-html-sanitizer driven by the shared
  `mail-html-policy.json`; placeholders (`{key}` in the subject, `span/div[data-ph]` in the text) are replaced
  as escaped values only. Images: PNG/JPEG checked by content, at most 3, together ≤ 500 KB; no extra PDF
  (the document PDF is always attached). Test mail goes only to the login's e-mail claim or the EEG address
  from `base.billing_masterdata`, without cc, subject prefixed `[Test] ` (send failure: 502). The
  eegfaktura logo is the built-in image `mailfile:eegfaktura-logo` (as in the backend; served under
  `/files/eegfaktura-logo`, not counted against the limits, not deletable).
  Uploads are drafts (`committed=false`, never sent) until a saved version uses them; PUT removes files the
  version no longer uses and drafts older than 24 h (a referenced older draft is committed; an image in the
  text whose file no longer exists is a 400), DELETE of a file the saved version uses answers 409.
  Uploads, saves and deletes of one mail are serialized (advisory lock), so the limits hold. A block
  placeholder is allowed only as a top-level `div`; in the subject only `{key}` with the catalog syntax is a
  placeholder (`{EEG}` stays text). `billing.footerText` is HTML (as in the PDF) and goes through the same
  sanitizer instead of being escaped. The test mail to the EEG goes to every valid address of a `;` list;
  an EEG without participants has no address in `base.billing_masterdata` (400).
- Flyway `V1_16`: tables `billing_mail_template` and `billing_mail_template_file` (additive; files in
  `file_data`). `V1_17`: column `billing_mail_template_file.committed` (additive).
- Coverage gate: JaCoCo reports coverage in `test.yml` (artifact `jacoco-report`) and `verify` fails if a
  package falls below its floor; as `test.yml` gates the image (1.1.0), **coverage below a floor now blocks
  the image and every deploy job** too. `./mvnw test` stays without the gate.
- `lombok.config` (`lombok.addLombokGeneratedAnnotation = true`) so coverage ignores generated code.
- Test builders under `src/test/.../support` (`PostgresContainerHolder`, `BillingMasterdataBuilder`,
  `AllocationBuilder`, `BillingRunFixture`); no production code changed.
- Billing scenario tests S1 – S12 (`src/test/.../scenario`, S11 waits for the rounding decision B-13): amounts,
  VAT sums, document types and numbers, run status, result text, PDF text and XLSX sums; new test-only
  dependency PDFBox 3.0.8. Five scenarios that expose known defects (#12, #13, #16, #17, #22) are
  committed disabled. No production code changed.
- `EXTERNAL_SOURCES.md` (every source of build, tests and service) and `scripts/dev/loc-check.sh`
  (lines per file). The working agreement, the tracking files and the migration-concept template are
  kept outside the repository.

### Changed
- **Billing run mail** uses the EEG's stored text, else the default. The default reproduces the former mail
  (logo, greeting, text, signature, footer) in the same frame (grey background, white 595 px box);
  layout differences inside the box: one column with even padding instead of the former table columns
  (greeting and text were indented differently), the logo is a centered paragraph instead of a 205 px
  header row, and the footer text is a normal paragraph instead of extra-small text at the bottom. **Subject:** same pattern
  `<Belegart> <Zeitraum> - <EEG>`, but the period is now the readable date range (e.g.
  `01.07.2026 - 30.09.2026` instead of `Abr_YQ-2026-3`), and with an empty EEG name the subject ends in ` -`. If a stored text cannot be rendered, the
  default is sent and the run's send protocol says so.
- `spring.servlet.multipart.max-file-size` 256KB → 512KB (image limit of the mail text; also applies to
  logo/footer uploads).
- Tests follow release 1.0.8 (asynchronous billing run, ZVT, mail): the concurrency tests exercise the claim
  (`secondStartOfARunningPeriodIsRefused`, `simultaneousStartsOfOnePeriodAcceptExactlyOne`) instead of the removed
  per-tenant lock, the two-periods case is disabled as the reproduction of the number race; the scenario tests expect
  the exceptions the service throws now (the resource answers 400/409); the mail tests expect the issuer in the subject
  and the plain-text alternative; the M3 masterdata table and the M6 legacy view (`legacy-base/06_…zvt_time_tariff`,
  copied from eegfaktura-backend) carry the ZVT columns; `responses/BillingRunDTO.json` records `errorSummary`.
  New: scenario S13 (`BillingScenarioZvtTests`, one position per window share and the ten contract refusals),
  `BillingRunLauncherTests` (FAILED summaries), the web slice covers 202/409/503 of `POST /api/billing`.
  `LegacyMasterdataViewContractTests.v3ViewHasEveryLegacyAndEntityColumnByName` is disabled: v3's cutover view
  lacks the 11 ZVT columns (known error). No production code changed.
- Mail text tests: without a Tenant header every handler of `/api/mailtemplates` is checked to answer 403,
  the writing ones (PUT, DELETE, file upload and delete, test mail) included, with nothing stored and no mail
  sent. No production code changed.

### Fixed
- Tests: the `rest` coverage gate (100 % lines) failed now and then, because the 409 for two simultaneous first
  starts of a period was only reached when the race happened in the concurrency tests; a web test covers it
  deterministically now (pre-existing, found on this PR's CI).
- The plain-text part of the billing mail decodes all HTML entities (numeric ones such as `&#64;` showed).
- Recipient and EEG name were inserted into the billing mail without HTML escaping (FreeMarker without
  output format); the FreeMarker template and dependency are removed.
- Logo/footer upload: `file_data.tenant_id` is set, and the type is checked from the content (PNG/JPEG/GIF);
  an upload without Content-Type or with other content is rejected.
- The integration tests run on Docker 29: `src/test/resources/docker-java.properties` sets the
  Docker API version Testcontainers asks for (it asked for 1.32, Docker 29 refuses below 1.40).
- `TEST_STORE_DOCUMENTS_PATH` also sets the directory for the generated PDFs and XLSX of the
  integration tests (empty by default, as in 1.1.0).
- The web-layer tests generate their JWT key pair and self-signed certificate at runtime (`TestTokens`,
  JDK `keytool`, certificate in a temp file, handed to `WebSliceTest` via `@DynamicPropertySource`); no
  private key is committed, so the secret scan stays green (known error 261009-ca1). No new dependency.
- `.gitattributes` keeps `src/test/resources/legacy-base/**` and `src/test/resources/contracts/v3view/**`
  on LF, so `LegacyMasterdataViewContractTests.copiedFilesAreUnchanged` also passes on Windows checkouts
  with `core.autocrlf=true`.
- `EXTERNAL_SOURCES.md` lists the OWASP java-html-sanitizer (20261011.1, Apache-2.0 and BSD-2-Clause) of the mail texts
  instead of FreeMarker, whose dependency this release removes.
- Mail texts: saving checks the image limits again (at most 3 images, together ≤ 500 KB) over every image the
  saved version uses. The upload counts the saved files plus drafts of the last 24 h, so with older drafts a text
  could commit more images than allowed; such a save is now a 400 and stores nothing.

## [1.1.0] – 2026-10-21

### Added
- **Time-of-use tariffs (ZVT)**: a time-based tariff prices up to two named
  daytime windows (T1/T2) plus a base price. The caller (web) sends per
  metering point the window sums from energystore (`allocations[].buckets:
  [{key: BASE|T1|T2, kWh}]`) plus the used window definitions
  (`allocations[].timeWindows`) — billing prices each bucket separately
  (1–3 positions per metering point, labels `Tarif: Basis` /
  `Tarif: <Name> (HH:MM - HH:MM)`), discount/VAT/rounding per position as
  before. Fail-loud contract guards: a time-based tariff without buckets, a
  mismatch between the sent windows and the current masterdata windows (the
  view is live, no tariff snapshot) or buckets on a simple tariff abort the
  run with a clear error (`FAILED` + errorSummary in the async path). New
  masterdata fields come from the extended backend view
  `base.billing_masterdata` (no billing-side Flyway). Free kWh remain
  simple-mode-only.

### Changed
- **ZVT: tariff options without energy are left out** (pilot feedback 20.10.2026, RC103172). A time-based tariff
  printed every option even at 0 kWh (decision of 12.07.), e.g. a night window of a PV producer as a 0 kWh line on
  every credit note and in the billing Excel. Options with 0 kWh are no longer created, the base line included;
  options with energy stay, also at a price of 0.
- **PDF: no „Zwischensumme Zählpunkt“ for a single position** (pilot feedback 20.10.2026). A metering point block
  with one position (simple tariff without metering point fee) repeated it as subtotal. The subtotal now appears
  only when the block has two or more positions (time-based tariff, metering point fee).
- **PDF layout: items are now grouped per metering point on ALL documents**
  (invoice, credit note, RC credit note, info): a bold block header
  `Zählpunkt <nr> - <name> (Rabatt xx %)`, the item rows without the
  repeated metering point id, the metering point fee inside its block, and
  a bold `Zwischensumme Zählpunkt <nr>` (net/VAT/gross) per block.
  Participant-level positions (membership fee) follow after the blocks.
  Metering point fee items now carry the `metering_point_id` (grouping
  key); per-metering-point amounts in the API aggregate multiple positions
  per metering point into one entry. The `Zwischensumme Zählpunkt` row is
  framed by a faint separator line above and below (no line between the
  individual tariff-variant rows, no grey background); the subtotal label
  reads `Zwischensumme Zählpunkt` without the metering point id and also
  shows the summed energy amount (kWh) of the block's energy positions.
- **Billing run is now asynchronous** (`POST /api/billing` → `202 Accepted` + `billingRunId`,
  progress via polling `GET /api/billingRuns/{id}`): the synchronous call used to run for
  minutes on large communities, hit proxy timeouts (504 while the run kept going server-side)
  and an impatient second click queued a full second run behind the per-tenant in-memory lock.
  Duplicate starts now get `409 Conflict` with the id of the already-running run; a full
  executor answers `503` and rolls the status claim back. The in-memory lock is replaced by an
  atomic DB status claim (`RUNNING` only from `NEW`/`FAILED`) — safe across replicas.
- `BillingRunStatus` gains `RUNNING` and `FAILED` (appended — ordinal mapping!); a failed run
  persists a short `errorSummary` on the billing run (previously the error only lived in the
  ephemeral HTTP response) and can be restarted (cleanup of partial documents included).
  Preview runs end back at `NEW` (unchanged semantics), final runs at `DONE`;
  `DONE`/`CANCELLED` still reject new starts.
- Flyway `V1_15`: `billing_run.error_summary` column + unique index on
  `(tenant_id, clearing_period_type, clearing_period_identifier)` (closes the first-creation
  race of two parallel starts; fails visibly if pre-existing duplicate rows need manual cleanup).
- Mail deliverability: document mails now go out as **multipart/alternative** (a plain-text part
  derived from the rendered HTML — a lone `text/html` body is a spam signal), carry an
  `Auto-Submitted: auto-generated` header, and use a **Message-ID with the `eegfaktura.at` domain**
  instead of the pod hostname (`spring.mail.properties.mail.from`). The document mail subject now
  includes the EEG name; the default mail template declares `lang="de"`.
- Build: the code is compiled for Java 21 (`release` follows `java.version`; was 17), the version
  the image is built and runs with (Temurin 21) and CI tests with. Qodana's `projectJDK` is 21 as
  well. A local build now needs JDK 21.
- CI: `rolling-release.yml` runs the full test suite (`test.yml`) before it builds and pushes the
  image; a push to `master`, `preview/**`, `env/**` or a `v*` tag whose tests fail no longer
  produces an image or a deploy. Build and deploy take a few minutes longer. If a test fails only by chance
  (e.g. a Testcontainers start), „Re-run failed jobs“ on the Docker Image CI run builds and deploys after all.
- Tests: `android-json` (pulled in by `spring-boot-starter-test` via jsonassert) is excluded; it
  repackaged `org.json`, which is already a direct dependency, so the same classes were on the
  test classpath twice. Test-only, the image is unchanged.

### Fixed
- **PDF: blank line below the metering point header** (pilot feedback 20.10.2026). Jasper measured text with DejaVu
  Sans, the only font in the image, but the PDF is written in Helvetica, which is narrower: „Zählpunkt AT…“ (233 pt in
  DejaVu Sans Bold, cell 194 pt) got two lines reserved and printed in one. The image now installs
  `fonts-liberation` and fontconfig prefers Liberation Sans (Helvetica's glyph widths, 189 pt) for sans-serif, the
  font Jasper measures with. The PDF fonts stay Helvetica/Helvetica-Bold.
- Tests: `BillingIntegrationTests` read `billing_master_data.sql` with the platform charset, so
  umlauts in the test data broke six tests on JDK 17 / Windows (Cp1252). The SQL scripts are now
  read as UTF-8 (`@SqlConfig(encoding = "UTF-8")`).
- Tests: the test configuration no longer points `app.test.store-documents-path` at a developer's
  local directory (`/home/hla/temp`); it is empty by default (no documents written), and
  `APP_TEST_STOREDOCUMENTSPATH` still sets it (as in CI).

### Security
- Jackson raised to 2.21.7 (from 2.21.4, managed by Spring Boot 3.5.16): fixes CVE-2026-89425,
  CVE-2026-89407 (jackson-core), CVE-2026-91777, CVE-2026-91776, CVE-2026-68497 and several
  moderate ones (jackson-databind).
- PostgreSQL JDBC driver raised to 42.7.14 (from 42.7.11): fixes CVE-2026-54291 (silent
  channel-binding downgrade).

## [1.0.7] – 2026-10-18

### Added
- CI: PR checks and security scan. Every pull request runs unit tests and the full suite with
  Testcontainers (`pr-checks.yml`); `security-scan.yml` looks for leaked secrets in new commits,
  vulnerable dependencies and Dockerfile/Kubernetes misconfigurations. The dependency and
  misconfiguration scans only report for now and do not block; a leaked secret fails the run. Image
  build and deploy (`rolling-release.yml`) are unchanged.
- CI: every run keeps its scan and test results as artifacts for 30 days (`scan-*`,
  `test-results-<job>`, `known-errors-<job>`) for a CI report collector; the secret scan keeps
  outcomes and counts only.

### Removed
- Unused WebFlux starter (`spring-boot-starter-webflux`). With it netty and reactor-netty leave the
  image; known CVEs in these libraries no longer apply. The one leftover netty import
  (`StringUtil.isNullOrEmpty` in `BigDecimalTools`) is replaced by a plain null/empty check.

## [1.0.6] – 2026-10-17

### Security
- Embedded Tomcat raised to 10.1.60 (from 10.1.55, managed by Spring Boot 3.5.16) to fix known
  vulnerabilities in the web server that serves every request (CVE-2026-68525 incorrect
  authorization, fixed in 10.1.58; CVE-2026-68569 authentication bypass). Affects
  `tomcat-embed-core`, `-el` and `-websocket`.

## [1.0.5] – 2026-10-05

### Fixed
- **Super-admins could no longer load another community's billing settings.** Since the tenant
  check in `JwtRequestFilter` took effect (1.0.4), a token with the realm role `superuser` was
  refused for every community not in its own `tenant` claim — unlike backend and energystore,
  which let that role through. The filter now does the same; the `EEG_ADMIN` role and the
  per-record tenant checks still apply. A token without a `tenant` or `access_groups` claim
  is no longer rejected as a whole; those lists are simply empty.

## [1.0.4] – 2026-10-04

### Security
- **A billing configuration could be taken over by another community.**
  `PUT /api/billingConfigs/{id}` only checked the tenant in the request body, never the tenant
  of the stored record. An EEG admin who knew the id of another community's configuration could
  send it with their own tenant and so move it over; the other community then billed silently
  with the default texts and document-number settings. The stored record's tenant is now checked
  first, and an update never changes the tenant.
- **Any stored file was readable through one's own logo.** The file ids for logo, footer image
  and custom template were taken from the request body unchecked, and `GET …/logoImage` returns
  the referenced file without a tenant check. Setting the id of a known file — an invoice PDF of
  another community, for instance — as one's own logo made it downloadable. These ids are now set
  only by the upload and delete endpoints, never from the body.
  Both reported by a project member in a review of the billing code.
- Spring Boot 3.5.3 → 3.5.16, which brings patched Tomcat and Spring Security releases, and
  FreeMarker 2.3.34 → 2.3.35 (template path traversal, the only critical alert on this repo).
- The database login no longer falls back to `postgres`/`postgres` when
  `JDBC_DATABASE_USERNAME` or `JDBC_DATABASE_PASSWORD` is missing; the start fails instead. All
  deployments set both.

- **The tenant check never ran — in any direction.** `JwtRequestFilter` was meant to reject a
  request whose tenant is not in the caller's token. Three separate defects made it inert:
  the condition was inverted (`contains` instead of `!contains`); `Authority` overrode no
  `equals`/`hashCode`, so `contains` compared object identity and never matched anything; and
  the tenant was read from `TenantContext`, which a servlet filter at `@Order(1)` fills — while
  the Spring Security chain runs at order −100, i.e. before it. Thirty days of production logs
  contain the corresponding message exactly zero times.
  The filter now reads the `Tenant` header itself and checks it against the token's tenant
  list, which removes the ordering dependency entirely. `Authority` compares its tenant
  case-insensitively, as everywhere else in the suite.
  What remained in effect until now was `TenantContext.validateTenant()`, and that compares the
  tenant from the path against the one from the header — both supplied by the caller. It is
  only a boundary in combination with the filter check. A request without a tenant header no
  longer raises a `NullPointerException` (and with it a 500) but is rejected.

- The runtime image now starts from `eclipse-temurin:21-jre-jammy` instead of the full JDK
  image, and runs as a non-root user (UID/GID 1001). The builder stage still carries the JDK
  for `mvn package`, so the build is unchanged — the shipped image simply no longer contains a
  compiler toolchain it never uses. The UID is numeric because kubelet can only verify
  `runAsNonRoot` against a numeric `USER` directive; a named user yields
  `CreateContainerConfigError`. Prerequisite for the Pod-Security-Admission `restricted`
  profile. (#34)

### Fixed
- **A document date of "today" was rejected as post-dated during the night.** The container runs
  in UTC, so between midnight and 01:00 (02:00 in summer) Vienna time `LocalDate.now()` was still
  the previous day. The calendar day is now taken in `Europe/Vienna` — also for the default
  document date, which at the turn of the year decided the year and with it the number sequence.
- A participant fee or metering-point fee without a VAT rate stored the raw `null` and made the
  whole run fail with a `NullPointerException` in the VAT totals; it now counts as 0 %.
- `GET /api/billingConfigs/{id}/footerImage` required a multipart file parameter and could not be
  called as a plain GET; both image downloads now answer 404 instead of 500 when no image is set.

### Added
- OCI image labels (title, description, vendor, licenses) for registry and SBOM consumers. (#34)
- CI builds `env/**` branches and deploys the resulting image into the matching feature
  environment (ADR-0008): a push to `env/billing` pins `eegfaktura-billing` in namespace
  `env-billing` to that branch's `sha-…` image. Until now only `master`/`main`, tags and
  `preview/**` produced an image at all, so a feature branch had to be built and rolled out
  by hand — that is how the ZVT end-to-end test ran in July. The environment itself is still
  provisioned manually; this only deploys into an existing one.

## [1.0.3] – 2026-09-07

### Docs
- Add `docs/konzept-zeitvariable-tarife.md` — the ZVT (zeitvariabler Tarif) feature concept
  + tech design + acceptance criteria. billing is the lead component for this cross-component
  feature (backend/energystore/web); the concept lives here as the canonical spec.

## [1.0.2] – 2026-07-05

### Fixed
- Mail send no longer hands raw recipient strings to the mail parser ("Illegal address",
  observed in prod for addresses with leading/trailing whitespace): to/cc are normalized per
  `;`-separated part (outer whitespace incl. NBSP stripped) and validated against the shared
  suite-wide address rule before the MimeMessage is built; the normalized values are what
  actually gets sent. Invalid parts are reported instead of failing the whole message —
  no valid recipient at all remains an error.

### Changed
- Billing run send protocol: a failed send now names the member (participant number + name)
  next to the address — a blank/garbage address used to produce an unattributable
  "  FEHLER" entry. Rejected address parts on an otherwise delivered mail (e.g. an invalid
  issuer cc) are reported as a warning on the OK line, NOT as FEHLER — flagging a delivered
  invoice as failed would invite manual re-sends and duplicate invoices.
- CI: Preview-Deployments (ADR-0007) — Push auf `preview/**` baut+deployt on-demand in die Dev-Zone (sha-pinned, kein `:latest`), Auto-Reset bei Branch-Delete.


## [1.0.1] – 2026-06-30

### Changed
- Bump `jasperreports` 7.0.2 -> 7.0.4. (#24)
- CI: Snyk Code (SAST) workflow + SARIF upload to code scanning. (#25, #26)

## [1.0.0] – 2026-06-28

Part of the unified source-build cutover of the eegfaktura suite.

### Changed
- CI: push to the registry's development tier (ADR-0005). (#20)
- Multi-stage Docker build with a version glob in the runtime stage. (#18)
- Added README with service overview and tech stack. (#21)

## Earlier releases

Before the 1.0.0 cutover, billing was versioned independently (`v0.1.9`–`v0.1.23`,
2024-04 to 2025-06). Full list: [GitHub Releases](https://github.com/eegfaktura/eegfaktura-billing/releases).
Selected:

- **v0.1.23** (2025-06-28): JRXML template shows issuer/bank creditorId; among others
  creditorId, SEPA direct debit, tariff ID/version in invoices/XLSX export.
- **v0.1.22** (2025-04-16): additional mail headers (Reply-To, Return-Path).
- **v0.1.21** (2025-04-14) … **v0.1.9** (2024-04-04): see releases.
