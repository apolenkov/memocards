# Observability

## Metrics
- Source: Spring Boot Actuator `/actuator/prometheus` (scrape 15s).
- Key metrics: HTTP server latency (histogram buckets on, for p95), error rates, DB connection pool, cache hit/miss.
- Vaadin sends most UI traffic to one endpoint, so latency is measured for the UI as a whole, not per page.
- Dashboards: Grafana → Memocards (see below).

## Logging
- Stack: Promtail → Loki → Grafana.
- Format: plain text by pattern (`logback-spring.xml`); MDC adds `requestId` and `userRef`, a 12-character
  SHA-256 fingerprint of the login, so the email is not in the log line.
- Retention: 30 days (`retention_period` in [loki.yml](../../infrastructure/loki/loki.yml)).

## Tracing
- Not set up. Log lines of one request share its `requestId` (MDC).

## Alerting
- Prometheus rules in [alerts.yml](../../infrastructure/prometheus/alerts.yml), for example:
  - `HighErrorRate`: more than 1% of requests return 5xx over 5 minutes
  - `HighResponseTime`: p95 latency above 500 ms for 10 minutes, without `/actuator` requests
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
