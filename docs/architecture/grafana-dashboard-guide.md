# Grafana Dashboard Guide — панели приложения, RED, SLO и USE

Справочник по панелям дашборда `dashboard-memocards.json`. Общая схема сбора метрик и логов — в [observability.md](./observability.md), порядок действий при инцидентах — в [operations-runbooks.md](./operations-runbooks.md).

## Секция 1: Application Status

### 1.1 Application Status (Gauge)
- **Метрика:** `up{application="memocards"}`
- **Пороги:** `1` (зелёный) — инстанс отвечает Prometheus; `0` (красный) — приложение недоступно или не отвечает на `/actuator/prometheus`.
- **Интерпретация:** базовая проверка доступности при деплое и инцидентах.

### 1.2 Application Uptime (Stat)
- **Метрика:** `process_uptime_seconds`
- **Назначение:** время непрерывной работы процесса после последнего старта (`дни:часы:минуты:секунды`).
- **Интерпретация:** резкий сброс значения к нулю указывает на перезапуск контейнера (деплой, OOMKilled или падение).

## Секция 2: RED — HTTP Metrics

### 2.1 HTTP Request Rate (Requests/sec)
- **Метрика:** `sum(rate(http_server_requests_seconds_count[1m])) by (method, uri)`
- **Назначение:** интенсивность HTTP-трафика в разрезе метода и URI.
- **Интерпретация:** показывает профиль нагрузки по эндпоинтам и резкие всплески трафика (аномальная активность клиентов, зацикливание запросов).

### 2.2 HTTP Error Rate (% Failed Requests)
- **Метрика:** `(sum(rate(http_server_requests_seconds_count{status=~"5.."}[1m])) / sum(rate(http_server_requests_seconds_count[1m]))) * 100`
- **Пороги:** `0–1%` OK, `1–5%` Warning, `>5%` Critical.
- **Интерпретация:** доля серверных ошибок 5xx. Рост выше 1% требует разбора логов и недавних изменений; выше 5% — критическая деградация.

### 2.3 HTTP Response Time (Avg / P50 / P95 / P99 / Max)
- **Назначение:** распределение задержки ответов в миллисекундах.
- **Цель SLO:** `P95 ≤ 400 ms`.
- **Интерпретация:**
  - `P95 > 400 ms` — системное замедление обработки запросов, проверять код и SQL-панели.
  - `P99 >> P95` — единичные тяжёлые выбросы, искать конкретные URI и записи в логах.
  - Высокий `Max` при нормальном `P95` — узкое место на отдельном запросе или паузе GC.

## Секция 3: SLO Compliance

### 3.1 Latency SLO (`/decks`) — P95 ≤ 400 ms
- **Метрика:** `histogram_quantile(0.95, sum(rate(http_server_requests_seconds_bucket{uri="/decks"}[1m])) by (le)) * 1000`
- **Пороги:** `≤ 400 ms` OK, `400–500 ms` Warning, `> 500 ms` Critical.
- **Интерпретация:** целевая задержка ключевого маршрута `/decks`.

### 3.2 Error Rate SLO — 5xx ≤ 0.5%
- **Метрика:** `(sum(rate(http_server_requests_seconds_count{status=~"5.."}[5m])) / sum(rate(http_server_requests_seconds_count[5m]))) * 100`
- **Пороги:** `≤ 0.5%` OK, `0.5–1%` Warning, `> 1%` Critical.
- **Интерпретация:** доля ошибок 5xx в 5-минутном окне для контроля бюджета ошибок.

### 3.3 Database SLO — P95 Query ≤ 50 ms
- **Метрика:** `histogram_quantile(0.95, sum(rate(hikaricp_connections_usage_seconds_bucket[1m])) by (le)) * 1000`
- **Пороги:** `≤ 50 ms` OK, `50–100 ms` Warning, `> 100 ms` Critical.
- **Интерпретация:** 95-й процентиль времени удержания соединения HikariCP (выполнение SQL-запросов). Превышение указывает на медленные запросы или отсутствие индексов.

### 3.4 Availability SLO — Uptime ≥ 99.9%
- **Метрика:** `avg(up{application="memocards"}) * 100`
- **Пороги:** `≥ 99.9%` OK, `99–99.9%` Warning, `< 99%` Critical.
- **Интерпретация:** доля времени доступности приложения (99.9% соответствует ~43 минутам простоя в месяц).

## Секция 4: USE — Resource Metrics

### 4.1 HikariCP Pool Usage
- **Метрика:** `(hikaricp_connections_active / hikaricp_connections_max) * 100`
- **Пороги:** `0–70%` OK, `70–90%` Warning, `> 90%` Critical.
- **Интерпретация:** загрузка пула соединений PostgreSQL. При `> 70%` оценить `hikaricp.maximum-pool-size`; при `> 90%` проверить утечки соединений и долгие транзакции.

### 4.2 HikariCP Connections
- **Ряды:** `Active` (выполняют запросы), `Idle` (свободные), `Max` (предел пула), `Pending` (ожидают соединение).
- **Красные флаги:** `Pending > 0` означает насыщение пула и рост задержек; `Active ≈ Max` — пул упёрся в предел.

### 4.3 JVM Heap Usage
- **Метрика:** `(sum(jvm_memory_used_bytes{area="heap"}) / sum(jvm_memory_max_bytes{area="heap"})) * 100`
- **Пороги:** `0–70%` OK, `70–80%` Warning, `> 80%` Critical.
- **Интерпретация:** загрузка кучи JVM. При `> 80%` растёт частота сборок мусора и риск `OutOfMemoryError`; монотонный рост без отката после GC указывает на утечку памяти.

---

Продолжение — секции 5–10 (SQL, JVM, кэши, контейнеры, ОС и логи Loki): [grafana-dashboard-guide-resources.md](./grafana-dashboard-guide-resources.md).
