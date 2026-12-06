# Observability

## Metrics
- Source: Spring Boot Actuator `/actuator/prometheus` (scrape 15s).
- Key metrics: HTTP server latency, error rates, DB connection pool, cache hit/miss.
- Dashboards: Grafana → Memocards (see below).

## Logging
- Stack: Promtail → Loki → Grafana.
- Format: structured, MDC includes requestId and userId.
- Retention: 30 days (`retention_period` in [loki.yml](../../infrastructure/loki/loki.yml)).

## Tracing
- Not set up. Log lines of one request share its `requestId` (MDC).

## Alerting
- Prometheus rules in [alerts.yml](../../infrastructure/prometheus/alerts.yml), for example:
  - `HighErrorRate`: more than 1% of requests return 5xx over 5 minutes
  - `HighResponseTime`: p95 latency above 500 ms for 10 minutes
  - connection pool, JVM heap, CPU, memory and disk usage, and health of Loki, Promtail, Prometheus and Grafana
- Runbooks: see [operations-runbooks.md](./operations-runbooks.md).

## Grafana dashboards
- Dashboard JSON: [dashboard-memocards.json](../../infrastructure/grafana/dashboards/dashboard-memocards.json),
  provisioned by the monitoring stack (`docker-compose.infrastructure.yml`), served under `/grafana`.
- Panel guide: [grafana-dashboard-guide.md](./grafana-dashboard-guide.md).

## Links
- Cache metrics collector: [CacheMetricsCollector.java](../../src/main/java/org/apolenkov/application/service/stats/metrics/CacheMetricsCollector.java)
- Cache metrics logger: [CacheMetricsLogger.java](../../src/main/java/org/apolenkov/application/config/monitoring/CacheMetricsLogger.java)
- Actuator/Prometheus: [build.gradle.kts](../../build.gradle.kts)
