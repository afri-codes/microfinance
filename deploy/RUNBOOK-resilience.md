# Resilience runbook (BP-75)

Record every exercise in the app (`POST /api/ops/resilience-tests`): it checks the result against the tier's RTO/RPO
and runs the ledger integrity check after the test.

| Test | How | Pass |
| --- | --- | --- |
| Backup restore (quarterly) | Restore the latest `microfinance-*.dump.age` from `deploy/k8s/backup-cronjob.yaml` into a scratch database (`age -d -i key \| pg_restore -d scratch`), start the app against it, run `GET /api/audit/verify` and the EOD reconciliation for a sample tenant | Restored within the tier RTO; audit chain verifies; ledger balances |
| Per-tenant restore | From the scratch restore, export the tenant with the exit export (`POST /api/platform/tenants/{id}/exit/export` on the scratch instance) and load the rows needed | Rows and checksums match |
| Regional failover (twice a year) | Promote the standby database in the secondary region, point `DB_URL` there, scale the deployment in that region | Tier 1 RTO under 1 hour; no duplicate postings (idempotency keys) |
| Chaos in staging (monthly) | Kill a pod, cut payment-service, make PostgreSQL slow | Payouts retry and dead-letter; collections recover; alerts fire |
| Scenario exercise (yearly) | Cyber attack or provider outage table-top | Lessons logged in the app as incident actions |

Tier targets (BP-75): ledger, payments, identity RPO near zero, RTO under 1 hour; origination and collections RTO under
4 hours; reporting under 24 hours.
