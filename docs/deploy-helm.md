# Memocards Helm draft

Use separate releases and namespaces (`memocards-test` and `memocards-prod`),
RBAC, TLS hosts, external PostgreSQL databases and roles. Only the owner has
production access. Keep production configuration and credentials outside Git
and agent access. Restrict each role and database firewall to its environment.

Each namespace needs an existing Secret named `memocards-test-db` or
`memocards-prod-db` respectively with `DB_URL` (PostgreSQL JDBC URL with
verified TLS), `DB_USER` and `DB_PASSWORD`. Allow schema migrations and
arrange for pg_trgm. Both environments use the Spring prod profile and secure
cookies. For HTTPS through the default ingress controller, set `ingress.enabled`,
`ingress.host` and `ingress.tlsSecretName`. Both overlays restrict inbound
traffic to the configured controller namespace on a policy-aware CNI.
Manage egress separately.

## Offline review

From the repository root, set DIGEST to the candidate sha256 reference
(digest only). The default test tag illustrates a source revision and
has no verified registry artifact. A digest takes precedence.

```sh
chart=deploy/helm/memocards
for env in test prod.example; do
  helm lint "$chart" -f "$chart/values-$env.yaml" --set-string image.digest="${DIGEST:?}"
  helm template memocards "$chart" -f "$chart/values-$env.yaml" --set-string image.digest="$DIGEST"
done
```

## Test recovery and owner promotion

1. Pause test writes. Record representative row counts and Flyway history.
   Take a custom-format pg_dump and restore with pg_restore --exit-on-error
   into an empty, isolated test database. Compare counts and history.
2. Point test at the restored copy. Start the candidate by digest. Spring
   runs Flyway from `src/main/resources/db/migration` on startup. Check
   checksum validation, successful history through V12, card schedules,
   /actuator/health and a review round trip. Restart and verify no migrations
   repeat. Rehearse restoring the backup again with the prior image.
3. Only the owner may promote the same tested digest using a private override
   of values-prod.example.yaml after verifying a fresh production backup.
   The single replica stops before replacement, so plan downtime. V3 drops
   repeat_count. An image rollback cannot recover dropped data. If necessary,
   stop writes and restore the matching database and image together.
