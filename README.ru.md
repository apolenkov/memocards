# Memocards

[English version](README.md)

![Анимированная схема, не запись экрана: четыре кадра — выученные слова остаются в памяти; карточка со словом и кнопкой «Show answer»; перевод и ответы «Know» и «Hard»; знакомые слова возвращаются реже — через 1, 3 и 7 дней](docs/gif/overview.gif)

Веб-приложение для изучения слов по карточкам: колоды, карточки, режим тренировки, статистика,
админка новостей, интерфейс на трех языках (ru, en, es). Каждой карточке с ответом назначается
дата показа, и сессия «Практиковать к повторению» начинается с карточек, срок которых пришел.
Для тех, кто хочет учить слова и запускать инструмент сам, а не регистрироваться в готовом сервисе.

![Тренировка в Memocards: учебная колода, слово, перевод и итоги сессии](https://github.com/apolenkov/memocards/releases/download/demo-media/demo.gif)

[![CI](https://github.com/apolenkov/memocards/actions/workflows/ci.yml/badge.svg)](https://github.com/apolenkov/memocards/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue)](LICENSE)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 4.2](https://img.shields.io/badge/Spring%20Boot-4.2-6DB33F)

Интервальное повторение назначает каждой карточке с ответом дату следующего показа: после «Знаю» она возвращается через 1, 3, 7, 14, 30, 60 и 120 дней по очереди, после «Сложно» в тот же день.
На экране колоды кнопка «Практиковать к повторению» рядом с «Практика» (на узком экране пункт меню действий) запускает сессию из карточек, срок которых пришел, и до 10 новых карточек на колоду за серверный день.

В отличие от готовых программ с карточками, Memocards скромнее: публичного демо-стенда,
мобильного приложения и работы без сети нет, колоды нельзя импортировать и экспортировать,
а интервалы повторения — фиксированные ступени, перечисленные выше.

## Стек

- Java 21, Spring Boot 4.2, Spring Security, `JdbcTemplate` с явным SQL
- Vaadin 25.3 (серверный UI)
- PostgreSQL 16, миграции Flyway
- Caffeine для кэша пользователей; небольшие кэши в сессии для колод, выученных карточек и счетчиков, инвалидация через Spring Events
- JUnit 6, Mockito, Testcontainers; Checkstyle, SpotBugs, PMD, SonarLint, Spotless
- Локальный Docker-образ собирается через Jib; приложение и PostgreSQL запускаются через Docker Compose.

## Архитектура

Порты и адаптеры. Сервисы зависят от интерфейсов репозиториев в `domain/port`, JDBC-адаптеры их реализуют.
Домен не полностью свободен от фреймворка: порт карточек принимает `Pageable` из Spring, а доменные события
наследуют `ApplicationEvent` ([ADR-0003](docs/adr/adr-0003-vaadin-25-and-jdbctemplate.md)).

```text
views/ (Vaadin UI)
   │
   ▼
service/ (сценарии, @Transactional, проверка доступа)
   │
   ▼
domain/port/ (интерфейсы репозиториев)  ◄── domain/, model/ (сущности, события)
   ▲
   │ реализует
infrastructure/repository/jdbc/ (JDBC-адаптеры, SQL)
   │
   ▼
PostgreSQL (схема в db/migration, Flyway)
```

С чего начать чтение:

- [DeckAccessGuard](src/main/java/org/apolenkov/application/service/security/DeckAccessGuard.java): кто может
  видеть и менять колоду; [DeckOwnershipIntegrationTest](src/test/java/org/apolenkov/application/service/security/DeckOwnershipIntegrationTest.java) проверяет это на PostgreSQL.
- [CardQueryBuilder](src/main/java/org/apolenkov/application/infrastructure/repository/jdbc/sql/CardQueryBuilder.java):
  поиск и фильтры из готовых кусков SQL с параметрами.
- [PasswordResetService](src/main/java/org/apolenkov/application/service/security/PasswordResetService.java):
  одноразовые токены в виде хеша, порт отправки, пауза между запросами.
- [PracticeSessionService](src/main/java/org/apolenkov/application/service/practice/PracticeSessionService.java):
  логика тренировки отдельно от экранов Vaadin.

Документы:

- [architecture.md](docs/architecture/architecture.md): диаграммы C4 (контекст, контейнеры,
  компоненты), схема БД, потоки аутентификации и инвалидации кэша, локальный запуск
- [ADR](docs/adr/README.md): архитектурные решения
- [how-it-was-built.ru.md](docs/how-it-was-built.ru.md): pull request, правила ревью, участие агентов, решения
- [author-decisions.md](docs/architecture/author-decisions.md): решения, которые записаны в репозитории, и источник
  каждого (страница на английском)
- [security.md](docs/architecture/security.md),
  [testing-strategy.md](docs/architecture/testing-strategy.md),
  [observability.md](docs/architecture/observability.md),
  [ci-cd.md](docs/architecture/ci-cd.md),
  [non-functional-requirements.md](docs/architecture/non-functional-requirements.md)
- [CONTRIBUTING.md](docs/CONTRIBUTING.md): как устроена разработка
- [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md): правила общения и участия
- [CHANGELOG.md](CHANGELOG.md): история изменений

## Локальный запуск

Демо-стенд выключен. Нужны JDK 21 (Temurin или `brew install openjdk@21`) и Docker с Docker Compose.
Установите Git, make, curl, lsof и Node.js (версия в `.nvmrc`, вместе с npm). Проверки — команды npm из `package.json`, сценарии выкладки запускают через `node`.

### Демо одной командой

```bash
git clone https://github.com/apolenkov/memocards.git
cd memocards
make demo         # PostgreSQL в Docker и приложение с демо-данными на http://localhost:8080
make demo-stop    # остановить контейнеры, том с данными остается
```

`make demo` создает `.env` из `.env.example`, если его нет, поднимает базу, собирает
jar с production-сборкой интерфейса и печатает адрес и демо-логины, когда приложение готово.
В новой базе колода English Basics содержит английские слова с испанским переводом, Travel и IT — с русским.
Оба локальных запуска Java слушают только 127.0.0.1; ожидание базы ограничено 90 секундами.
Первый запуск занимает несколько минут: Gradle скачивает зависимости и собирает фронтенд.
Если порт 8080 занят, запустите `SERVER_PORT=8081 make demo`.
Приложение останавливается по Ctrl+C.

### Запуск для разработки

```bash
git clone https://github.com/apolenkov/memocards.git
cd memocards
cp .env.example .env      # значения по умолчанию годятся для локальной машины

make dev                # запуск PostgreSQL, затем ./gradlew bootRun с профилем dev
```

Приложение откроется на http://localhost:8080. При `SEED_DEMO_DATA=true` (так в `.env.example`)
создаются два пользователя: `user@example.com` / `user` и `admin@example.com` / `admin`.

Приложение и база в контейнерах (`docker-compose.yml` + `docker-compose.dev.yml`):

```bash
make jib                # собрать образ локально через Jib
make docker             # поднять app + postgres, приложение на 127.0.0.1:8080
make docker-stop
```

Сначала соберите образ приложения через `make jib`: Compose не скачивает отсутствующий образ приложения из реестра.

## Тесты и проверки

```bash
./gradlew test              # модульные тесты и порог покрытия
./gradlew integrationTest   # интеграционные, нужен Docker (Testcontainers)
./gradlew installBrowser    # один раз установить закреплённый Chromium без окна
./gradlew browserTest       # путь ученика и сохранённый результат, нужен Docker
./gradlew check             # тесты и статический анализ
make verify                 # проверки перед слиянием; нужны также Docker и зависимости npm
```

Полный список локальных проверок — в [Pull requests](docs/CONTRIBUTING.md#pull-requests).

## Известные ограничения

- Почты нет. В `make dev` и `make demo` ссылка для сброса пароля попадает во временный локальный файл
  с правами владельца (0600). В логе указан только путь (для демо это `logs/demo-console.log`). Откройте файл
  от имени пользователя приложения, перейдите по относительной ссылке
  в работающем приложении и удалите файл после использования. В остальных профилях ссылка не доставляется.
- После пяти неудачных входов за 15 минут с одного адреса (IPv4 или сеть IPv6 /64) приложение пишет тревогу
  в лог и до конца этих 15 минут отклоняет входы с него, даже с верным паролем. Счётчик хранится в памяти,
  перезапуск его обнуляет.
- Покрытие тестами неровное: пороги модульных тестов действуют отдельно для ядра и всех основных классов,
  непокрытые классы считаются нулём. Актуальные пороги в [build.gradle.kts](build.gradle.kts),
  измеренное покрытие в [стратегии тестирования](docs/architecture/testing-strategy.md#coverage-gate).
  Серверные тесты Vaadin проверяют действия с колодами и карточками, ход тренировки и навигацию.
  Один браузерный сценарий охватывает вход, тренировку по сроку и сохранённый результат;
  остальные сценарии интерфейса требуют ручной проверки.
- Content-Security-Policy разрешает встроенные скрипты и `eval`: без них Vaadin Flow не работает.
- Демо-пользователи создаются, только если `SEED_DEMO_DATA=true` (по умолчанию выключено, в `.env.example`
  включено). Локально пароли `admin` и `user`. Не открывайте локальное demo для внешней сети.
- Сброс пароля не завершает другие сессии пользователя.
- Настройки тренировки (число карточек, порядок, направление) хранятся в сессии браузера и после выхода
  возвращаются к значениям по умолчанию.
- Один экземпляр приложения. Vaadin хранит состояние интерфейса в серверной сессии, поэтому для второго
  экземпляра нужны липкие сессии, а они не настроены.

## История и релизы

Выпускной проект курса OTUS "Java Developer. Professional", 2025. В [выпускной версии v0.9.1](https://github.com/apolenkov/memocards/tree/v0.9.1)
использованы Spring Boot 3.5.5 и Vaadin 24.9.2; `master` работает на стеке, указанном выше.
[Релизы](https://github.com/apolenkov/memocards/releases) идут от `v0.1.0` до `v0.10.0`. Версия сборки берется из
вывода `git describe`. Как сделан проект и кто участвует: [как сделан проект](docs/how-it-was-built.ru.md).

В выпускной версии несколько уязвимостей. Их нашло ревью в декабре 2026, исправлены в
[#15](https://github.com/apolenkov/memocards/pull/15). Две самые тяжелые: страница сброса пароля показывала токен тому, кто ввел
email, так что можно было захватить любой аккаунт. Колоду можно было открыть по номеру без проверки, что она
принадлежит пользователю. `v0.9.1` не разворачивайте.

О новых уязвимостях сообщайте приватно по инструкции в [SECURITY.md](SECURITY.md).

## Лицензия

MIT, см. [LICENSE](LICENSE).
