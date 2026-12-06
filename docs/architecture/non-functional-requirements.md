# Non-functional requirements

These are design targets for a small deployment on one VM. They have not been load-tested;
the numbers that come from configuration are marked with their source.

## Performance

- Target p95 latency: `/decks` page under 400 ms, card save under 200 ms.
- Watched by the `HighResponseTime` alert: p95 above 500 ms for 10 minutes, `/actuator` requests left out
  ([alerts.yml](../../infrastructure/prometheus/alerts.yml)). Vaadin sends most UI requests to one endpoint,
  so the alert covers the UI as a whole, not a single page.
- The card list of a deck is paged: 50 cards per page (`PAGINATION_PAGE_SIZE`).
- Slow SQL is logged above 100 ms (`SLOW_QUERY_THRESHOLD`).

## Availability and recovery

- One application instance and one PostgreSQL instance. No failover.
- Database backup: daily at 02:00 by cron. `cleanup-backups.sh` keeps daily copies for 7 days and removes
  any backup older than `backup_retention_days` (30).
- So the recovery point is up to 24 hours of data. Restore steps: [data-lifecycle.md](./data-lifecycle.md).

## Scalability

- Vertical first. Vaadin keeps UI state in the server session, so a second instance needs sticky
  sessions at the proxy; this is not configured.
- Caffeine caches are per instance.

## Capacity

- `docker-compose.yml` limits the application container to 1500 MB (`APP_MEMORY_LIMIT`) and PostgreSQL to
  512 MB (`POSTGRES_MEMORY_LIMIT`).
- Monitoring containers have their own limits in `docker-compose.infrastructure.yml`.

## Security

- See [security.md](./security.md).
