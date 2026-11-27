# Deploying microfinance

1. **Database role.** `psql -v app_password=... -f deploy/db/create-app-role.sql`. The app must connect as `mf_app`:
   it owns the schema but is not a superuser, so row-level security applies to it.
2. **Secrets.** Create `microfinance-secrets` (DB_PASSWORD, JWT_SECRET, RABBIT_USERNAME, RABBIT_PASSWORD,
   REDIS_PASSWORD, GOOGLE_MAPS_API_KEY) from Vault or the cluster's secret store. Enable the Vault Transit key
   `mf-master` and the Kubernetes auth role `microfinance` (BP-52).
3. **Schema.** Flyway migrates on start-up (`src/main/resources/db/migration`). A database created earlier by
   Hibernate is adopted at version 1. Write every later entity change as a new `V<n>__*.sql`; `SchemaScriptTool`
   prints the schema the entities expect.
4. **Release.** CI (`.github/workflows/ci.yml`) builds, tests (including the whole-application context test), scans,
   writes the SBOM, and signs the image. Pin the signed digest in `deploy/k8s/microfinance.yaml` and apply it;
   the rolling update keeps at least one pod serving.
5. **Authorization rollout.** On an environment whose roles were set up while checks were off, start once with
   `AUTHZ_MODE=report`, fix every role the `[AUTHZ-REPORT]` log lines name, then return to `enforce`.
6. **Backups.** `deploy/k8s/backup-cronjob.yaml` writes a daily encrypted dump. Rehearse a restore every quarter and
   record it as a resilience test in the app (BP-75).
