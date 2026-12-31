# Mass data test

A local setup to try billing with a lot of data: billing itself, PostgreSQL, pgAdmin and a Keycloak that issues the
tokens. For development only: the passwords are in the files, and nothing here is hardened.

## Start

Run the commands in this folder, unless noted otherwise.

1. Generate the data, in the root folder of the repository (JDK 21; about 1 GB of CSV files, 1000 communities):

   ```shell
   ./mvnw test-compile exec:java "-Dexec.classpathScope=test" "-Dexec.mainClass=org.vfeeg.eegfaktura.tools.MassDataGenerator"
   ```

   Move the `billing_*.csv` files it writes there into this folder. The image of the database contains them, so do this
   before the first start; after generating new files, build it again (`docker compose build eegfaktura-postgresql`).

2. Start everything. Billing creates its tables (schema `billingj`) when it starts:

   ```shell
   docker compose up -d --build
   ```

3. Once billing answers on http://localhost:8070, import the data (into empty tables, so only once):

   ```shell
   docker compose cp import_mass_data.sql eegfaktura-postgresql:/
   docker compose exec eegfaktura-postgresql psql -U postgres -v ON_ERROR_STOP=1 -f /import_mass_data.sql
   ```

`docker compose down -v` removes the containers and the data.

## Services

| Service | Address | Login |
|---|---|---|
| billing | http://localhost:8070 | bearer token, see below |
| Keycloak | http://localhost:8180 | realm `EEGFaktura`, user `admin` / `S3cret`; no login for the admin console |
| pgAdmin | http://localhost:8010 | `admin@foobar.com` / `S3cret`; database host `eegfaktura-postgresql` |
| PostgreSQL | localhost:5432 | `postgres` / `S3cret`, database `postgres` |

## Calling the API

Every request needs a bearer token and the header `Tenant`. The user `admin` is an `EEG_ADMIN` of the community
`RC100892`; any other tenant answers 403. `api_test_curl.sh` holds the command that gets a token (valid for one hour)
and sample requests. They are templates to copy from, not a script to run as a whole.

## Keycloak

The realm is imported from `keycloak/EEGFaktura-realm.json` when the container is created. To add a user or a tenant
(attribute `tenant` of the user), change the file and create the container again:

```shell
docker compose up -d --force-recreate eegfaktura-keycloak
```

It then has new signing keys: get a new token, billing needs no restart.

The issuer of every token is `http://eegfaktura-keycloak:8080/realms/EEGFaktura` (`KC_HOSTNAME`), also when it was
requested through `localhost:8180`. It has to equal billing's `JWT_ISSUER_URI`, and billing must reach it from its
container, where `localhost` would be billing itself.
