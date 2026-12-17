# Grafana Dashboard Guide — SQL, JVM, кэши, ресурсы и логи

Начало (секции 1–4: статус, RED, SLO, USE): [grafana-dashboard-guide.md](./grafana-dashboard-guide.md).

## Секция 5: SQL / Database Metrics

### 5.1 SQL Query Execution Time
- **Ряды:** `Avg SQL Query Time`, `Max SQL Query Time`.
- **Цели:** `avg < 50 ms`, `max < 100 ms`.
- **Интерпретация:** рост `avg > 50 ms` указывает на деградацию планов запросов или нехватку индексов; `max > 100 ms` — на отдельные тяжёлые запросы или блокировки.

### 5.2 SQL Query Rate
- **Метрика:** `sum(rate(hikaricp_connections_usage_seconds_count[1m]))`
- **Назначение:** число выдач соединений из пула в секунду (интенсивность обращений к БД).
- **Интерпретация:** аномальный рост относительно HTTP Request Rate указывает на N+1 запросы или падение эффективности кэшей.

### 5.3 Connection Acquisition Time
- **Метрика:** `sum(rate(hikaricp_connections_acquire_seconds_sum[1m])) / sum(rate(hikaricp_connections_acquire_seconds_count[1m])) * 1000`
- **Назначение:** среднее время ожидания свободного соединения из пула (ms).
- **Красный флаг:** `> 10 ms` — пул перегружен; проверить долгие запросы и `hikaricp.maximum-pool-size`.

### 5.4 Connection Timeouts (5m)
- **Метрика:** `increase(hikaricp_connections_timeout_total[5m])`
- **Пороги:** `0` OK, `> 0` Critical.
- **Интерпретация:** число запросов, не дождавшихся соединения из пула за 5 минут. Любое ненулевое значение критично: проверять утечки соединений, зависшие транзакции и размер пула.

## Секция 6: JVM Metrics

### 6.1 JVM Heap Memory
- **Ряды:** `Heap Used`, `Heap Max`, `Heap Committed`.
- **Интерпретация:** динамика потребления памяти в байтах. Приближение `Used` к `Max` без сбросов на GC сигнализирует о риске OOM или утечке памяти.

### 6.2 JVM Threads
- **Ряды:** `Live Threads`, `Peak Threads`, `Daemon Threads`.
- **Интерпретация:** резкий рост `Live` указывает на зависшие вызовы или deadlock; постоянный рост `Peak` — на утечку потоков.

### 6.3 GC Pause Time
- **Метрика:** `sum(rate(jvm_gc_pause_seconds_sum[1m]))`
- **Назначение:** доля времени, затрачиваемая на паузы сборки мусора.
- **Интерпретация:** скачки GC коррелируют с ростом P99/Max HTTP latency и нехваткой heap.

## Секция 7: Cache Metrics

### 7.1 Cache Hit Rate (Spring Cache)
- **Метрика:** `(sum(rate(cache_gets_total{result="hit"}[5m])) / sum(rate(cache_gets_total[5m]))) * 100`
- **Цель:** `> 90%`.
- **Интерпретация:** ниже `80%` — кэш слабо разгружает БД; проверить TTL, размер кэша и частоту инвалидации.

### 7.2 Cache Operations Rate (Spring Cache)
- **Ряды:** `Gets (hit)`, `Gets (miss)`, `Puts`, `Evictions`.
- **Интерпретация:** постоянные `Evictions` означают, что записи вытесняются по лимиту размера раньше истечения TTL.

### 7.3 Cache Size
- **Метрика:** `cache_size` (объединяет ряды двух источников).
- **`cache_size{cache="users"}` и `cache_size{cache="usersByEmail"}`:** кэши пользователей на Caffeine (Spring Cache). Число записей читается на каждом сборе метрик; по умолчанию до 1000 записей, TTL 30 минут.
- **`cache_size{cache_type="pagination-count"}`:** метрика приложения для сессионного кэша счётчиков пагинации. Кэш у каждой сессии свой, но ряд один: он отражает размер кэша той сессии, где последним случилось одно из событий — сброс записей колоды, вытеснение старой записи или сброс по одному фильтру после смены статуса карточки. Новая запись без вытеснения значение не обновляет; пока ни одного из этих событий не было, ряда нет. С `maxSize` этот ряд сравним только по порядку величины.
- **Подписи панели:** запрос копирует `cache_type` в `cache` через `label_replace`, поэтому `legendFormat` строит подписи всех трёх рядов по одной метке `cache`.

### 7.4 Cache Hit Rate (Custom — `pagination-count`)
- **Метрика:** `(sum(rate(cache_access_total{result="hit"}[5m])) / sum(rate(cache_access_total[5m]))) * 100`
- **Цель:** `> 80%`.
- **Назначение:** доля попаданий сессионного кэша счётчиков пагинации.

## Секция 8: Container Metrics (cAdvisor)

### 8.1 Container CPU Usage
- **Метрика:** `rate(container_cpu_usage_seconds_total{name=~"memocards-app.*"}[1m]) * 100`
- **Цель:** `< 70%`. При `> 90%` контейнер упирается в CPU.

### 8.2 Container Memory Usage
- **Метрика:** `(container_memory_usage_bytes{name=~"memocards-app.*"} / container_spec_memory_limit_bytes{name=~"memocards-app.*"}) * 100`
- **Цель:** `< 80%`. При `> 90%` высокий риск `OOMKilled` со стороны Docker.

### 8.3 Container Network I/O
- **Ряды:** `Rx` (входящие байт/с), `Tx` (исходящие байт/с) контейнера приложения.

## Секция 9: OS Metrics (Node Exporter)

### 9.1 CPU Usage
- **Метрика:** `100 - (avg(irate(node_cpu_seconds_total{mode="idle"}[5m])) * 100)`
- **Цель:** `< 70%`; `> 90%` — нехватка CPU на уровне хоста.

### 9.2 Memory Usage
- **Метрика:** `(1 - (node_memory_MemAvailable_bytes / node_memory_MemTotal_bytes)) * 100`
- **Цель:** `< 80%`; `> 90%` — риск ухода в swap и общей деградации.

### 9.3 Disk Usage
- **Метрика:** `(1 - (node_filesystem_avail_bytes{mountpoint="/"} / node_filesystem_size_bytes{mountpoint="/"})) * 100`
- **Цель:** `< 85%`; `> 95%` — критический риск отказа записи БД и логов.

### 9.4 Network I/O
- **Ряды:** `Rx` / `Tx` (байт/с) по хосту в целом.

### 9.5 Disk I/O (IOPS)
- **Ряды:** `Reads` / `Writes` (операций/с). Всплески напрямую влияют на задержки PostgreSQL.

### 9.6 Load Average
- **Ряды:** `1min`, `5min`, `15min`.
- **Цель:** `< количества CPU-ядер`; устойчивое превышение означает очередь процессов на CPU/I/O.

## Секция 10: Application Logs (Loki)

- **10.1 ERROR:** `{container=~"memocards-app.*"} |= "ERROR"` — приоритетная панель при росте 5xx и падениях.
- **10.2 WARN:** `{container=~"memocards-app.*"} |= "WARN"` — деградация, таймауты, повторные попытки.
- **10.3 INFO:** `{container=~"memocards-app.*"} |= "INFO"` — события жизненного цикла и фоновые операции.
- **10.4 All:** `{container=~"memocards-app.*"}` — полный поток для сквозного разбора по `requestId` (MDC).
