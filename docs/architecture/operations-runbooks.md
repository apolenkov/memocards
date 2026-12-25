# Operations Runbooks

On the server, change to the deployment directory containing the Compose files and `.env`. Use Bash and define
this helper in the same shell; it selects the production project, including the monitoring services:

```bash
memo_compose() {
  docker compose -p memocards-prod -f docker-compose.yml -f docker-compose.infrastructure.yml \
    -f docker-compose.prod.yml --profile prod "$@"
}
```

## High 5xx Error Rate
- Check Grafana panel: Error Rate.
- Inspect recent deploy; rollback if needed (run `deploy.yml` with the earlier tag, see [Rollback](release-and-environments.md#rollback)).
- Review app logs in Loki for stacktraces.

Commands:
- `memo_compose logs app --since=10m`
- `memo_compose ps`

## High Latency (p95)
- Check Prometheus panels (HTTP latency, DB time)
- Verify DB health and slow queries
- Check cache hit/miss metrics

Commands:
- `memo_compose logs app --since=10m | grep -i warn`
- `memo_compose logs postgres --since=10m`

## DB Connection Issues
- Verify Postgres health; container logs.
- Check pool exhaustion metrics.

Commands:
- `memo_compose logs postgres --since=10m`
- `memo_compose exec -T postgres psql -U memocards_user -d memocards -c "select 1"` (use the configured database and user names)

## Prometheus Down
- Check container status; validate config paths
- Verify scrape targets reachable

Commands:
- `memo_compose logs prometheus --since=10m`
- `curl -s http://localhost:9090/-/healthy`

## Loki Ingest Delay
- Check promtail connectivity and positions
- Validate Loki readiness

Commands:
- `memo_compose logs promtail --since=10m`
- `memo_compose logs loki --since=10m`

## Disk Space Low
- Check volumes for logs; rotate/trim.

Commands:
- `du -sh ./logs`
- `find ./logs -type f -mtime +7 -delete`

## Alert Ownership
- The repository owner. There is no on-call rotation, and Alertmanager has no notification channel set up, so
  look at the Alertmanager page and Grafana yourself (see `infrastructure/alertmanager/alertmanager.yml`).
