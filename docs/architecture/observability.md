# Local observability

- Spring Boot Actuator exposes application health and metrics. The supported app binds to loopback;
  access rules are described in [security.md](security.md#actuator).
- The application writes logs locally. The demo output is also available in `logs/demo-console.log`.
- `make status`, `make logs` and `make docker-logs` help inspect the local app and PostgreSQL.
- No external monitoring, log shipping, alerting or dashboards are bundled.

See [local operations](operations-runbooks.md) for troubleshooting and [build.gradle.kts](../../build.gradle.kts)
for the application instrumentation dependencies.
