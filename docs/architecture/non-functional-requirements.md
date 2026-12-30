# Non-functional requirements

These are design targets for the local application. They have not been load-tested;
the numbers that come from configuration are marked with their source.

## Performance

- Target p95 latency: `/decks` page under 400 ms, card save under 200 ms.
- The card list of a deck is paged: 50 cards per page (`PAGINATION_PAGE_SIZE`).
- Slow SQL is logged above 100 ms (`SLOW_QUERY_THRESHOLD`).

## Availability and recovery

- One application instance and one PostgreSQL instance. No failover.
- Local data persists in the PostgreSQL volume between ordinary stops. There is no automated backup service; see [data lifecycle](./data-lifecycle.md).

## Scalability

- Vertical first. Vaadin keeps UI state in the server session, so a second instance needs sticky
  sessions; scaling is not supported by the local setup.
- Caffeine caches are per instance.

## Capacity

- `docker-compose.yml` limits the application container to 1500 MB (`APP_MEMORY_LIMIT`) and PostgreSQL to
  512 MB (`POSTGRES_MEMORY_LIMIT`).

## Security

- See [security.md](./security.md).
- Private vulnerability reporting: [SECURITY.md](../../SECURITY.md).
