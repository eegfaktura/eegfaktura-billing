![eegfaktura Logo](https://github.com/eegfaktura/eegfaktura-billing/blob/master/eegfaktura-logo.PNG)

# eegfaktura-billing
> Do the actual billing

This service is part of the eegfaktura software. This software allows renewable energy communities (EEGs)
to do the billing. 

To setup full eegfaktura software see our eegfaktura-docker-compose project.

## Installing / Getting started

### Prerequisities
In order to run this container you'll need docker installed.

* Windows
* macOS
* Linux

## Built with

* Spring Boot 4.0.10
* Java 21
* Maven
* Flyway 11.14
* JasperReports 7.0.2
* springdoc-openapi 3.0.3
* Apache POI 5.4.1
* PostgreSQL

## Developing

```shell
git clone https://github.com/eegfaktura/eegfaktura-billing.git
mvn clean package
```

### Building

Usually this project can be run and executed in your IDE right away without
much configuration. If you need to build the service outside your IDE:

```shell
mvn clean package
```

### Testing

Always measure with `mvn clean`: `target/` keeps classes and reports of another branch otherwise.
`./mvnw clean verify` runs the tests and the coverage gate (JaCoCo, report in `target/site/jacoco`);
`./mvnw test` runs the tests without the gate. Needs JDK 21 and Docker; without a local JDK 21:

```bash
docker run --rm --network host -v /var/run/docker.sock:/var/run/docker.sock -v "$PWD":/src -w /src \
  -e TESTCONTAINERS_RYUK_DISABLED=true eclipse-temurin:21.0.11_10-jdk-jammy ./mvnw -B -ntp clean verify
```

Please note, that the current state of tests is not yet fine and is to be extended, cleaned-up a lot still.
The current tests ensure, that the most important billing use cases do work. It is definitely a good idea
to have a look on the generated billing documents (PDF) to see if this service is creating them correctly.

The generated documents are only written when "app.test.store-documents-path" is set (default: empty, nothing is
written); set it with the environment variable `APP_TEST_STOREDOCUMENTSPATH` (CI does) or in
src/test/resources/application.properties.

### Deploying / Publishing

You can deploy the container with docker or docker-compose as you wish.

A local setup with Keycloak, PostgreSQL and generated data is described in [massdatatest/README.md](massdatatest/README.md).

## Rest API
You can inspect and play with this services' API with the help of swagger. The API docs (/v3/api-docs) and the Swagger UI
are off by default and are switched on with `SPRINGDOC_ENABLED=true` (default on only in the 'dev' profile). They need a valid bearer
token with the EEG_ADMIN role in every profile, like every other endpoint:
http://youserver:8080/swagger-ui/index.html

## Features

This (tenant-aware) service is responsible to do the actual billing. It provides:
* billing configuration features
* billing features
* rendering billing documents (invoices, credit notes, billing information documents)
* sending billing documents to the recipients via mail
* exporting billing information (xls, zip)

## Configuration

The services configuration is located in /src/main/resources/application.properties
The container is accepting the following environment variables as configuration:

* `JDBC_DATABASE_URL` database URL
* `JDBC_DATABASE_USERNAME` database user
* `JDBC_DATABASE_PASSWORD` database password
* `MAIL_HOST` hostname of mailserver
* `MAIL_PORT` port of mailserver on host
* `MAIL_USER` user to access mailserver
* `MAIL_PASSWORD` password to access mailserver
* `MAIL_SMTP_AUTH` (default = true)
* `MAIL_SMTP_STARTTLS_ENABLE` (default = false)
* `MAIL_NO_REPLY_TO` e-mail address to use as sender for automated mails (default = no-reply@eegfaktura.at)
* `BILLING_MAIL_DOMAIN_CHECK` (default = true) before a mail run, billing asks the DNS (MX, else A/AAAA) whether the
  domain of each member address takes mail; an address whose domain surely does not (NXDOMAIN, nothing, Null-MX) is not
  mailed and shows in the send report. A DNS timeout or error never stops a mail. A self-test (MX of the domain of
  `MAIL_NO_REPLY_TO`) switches the check off for a run when the DNS cannot answer external names; an internal sender
  domain without MX therefore makes every run `UNAVAILABLE`. `false` for networks that do not allow outgoing DNS
  queries, and for test environments whose members use `example.com`/`.org`, `.local`, `.test` or `.invalid`
  (Null-MX/NXDOMAIN: those mails would not be handed to e.g. Mailpit)
* `BILLING_MAIL_DOMAIN_CHECK_BUDGET_SECONDS` (default = 30) time budget for the DNS questions of one mail run (a domain
  whose name server does not answer costs about 6 s). Once the summed lookup time has reached it, the remaining domains
  are not asked and count as accepting mail, answers already received stay valid, and the run is stored as `UNAVAILABLE`
  ("Domain-Prüfung nicht möglich" in the send report). `0` = no lookups; a run can exceed the budget by at most one
  lookup
* `JWT_ISSUER_URI` (required, no default) URL of the Keycloak realm that issues the tokens, e.g.
  `https://keycloak.example.org/realms/EEGFaktura`. It must equal the `iss` claim of the tokens exactly, and billing must be able
  to reach it: the signing keys are read from there (OIDC discovery) with the first token, and again after a key rotation
* `LOG_FORMAT` `json` (default: one JSON object per line on stdout, flat ECS field names) or `text`
  (`EcsTextFormatter`: the same fields, masked the same way, as one plain line `@timestamp LEVEL logger: message key=value …`
  with control characters escaped); any other value stops the start
* `LOG_LEVEL` `trace`, `debug`, `info` (default), `warn` (also accepted as `warning`) or `error`; any other value stops
  the start. The access
  lines (logger `org.vfeeg.eegfaktura.billing.access`) stay at `info` at every level. Per package: Spring's
  `LOGGING_LEVEL_<PACKAGE>` (e.g. `LOGGING_LEVEL_ORG_VFEEG=debug`)
* `SERVICE_VERSION` written as `service.version` into every log line; it identifies the build and is set by the image
  build (the commit SHA for a branch build, the version for a tag build), default `dev`. Prod and pilot run dev-tier
  images re-tagged by the gitops promote workflow (no rebuild), so their release version is the image tag (the
  deployment's `image:`; Dynatrace log records do not carry it), not `service.version`
* `DEPLOYMENT_ENVIRONMENT` written as `deployment.environment` into every JSON log line (`local`, `dev`, `pilot`,
  `prod`); unset, the field is left out
* `SPRINGDOC_ENABLED` `true` serves the API docs (/v3/api-docs) and the Swagger UI (default = false; true in the 'dev' profile). Set it to true only in development environments

## Contributing

When you publish something open source, one of the greatest motivations is that
anyone can just jump in and start contributing to your project.

These paragraphs are meant to welcome those kind souls to feel that they are
needed. You should state something like:

"If you'd like to contribute, please fork the repository and use a feature
branch. Pull requests are warmly welcome."

## Links

- Project homepage: https://github.com/eegfaktura
- Repositories
  -- Docker: https://github.com/eegfaktura/eegfaktura-billing-docker
  -- Sources: https://github.com/eegfaktura/eegfaktura-billing/
- In case of sensitive bugs like security vulnerabilities, please contact
    peterO@vfeeg.org directly instead of using issue tracker. We value your effort
    to improve the security and privacy of this project!

## Licensing

See LICENSE.md
