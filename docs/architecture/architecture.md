# Memocards - Architecture Documentation

## System Overview

Memocards is a flashcard learning application built with Clean Architecture principles, leveraging Spring Boot 4.2, Vaadin 25.3, and PostgreSQL 16.

---

## C4 Model Diagrams

### Level 1: System Context

```mermaid
graph TB
    User[👤 User] 
    Admin[👨‍💼 Admin]
    Browser[🌐 Web Browser]
    
    subgraph "Memocards Application"
        App[Memocards<br/>Spring Boot + Vaadin]
        DB[(🗄️ PostgreSQL)]
    end
    
    User -->|Create/Study Cards| Browser
    Admin -->|Manage Content| Browser
    Browser -->|HTTPS| App
    App -->|JDBC| DB
    
    style App fill:#4285f4,stroke:#357ae8,stroke-width:2px
    style DB fill:#336791,stroke:#245a7c,stroke-width:2px
```

**Actors:**
- **Users**: Create decks, study cards, track progress
- **Admins**: Manage news, moderate content
- **Web Browser**: any current browser; the interface is rendered by the server, so there is no offline mode

**External Systems:**
- **PostgreSQL 16**: Database (local container)

---

### Level 2: Container Diagram

```mermaid
graph TB
    subgraph "Browser"
        UI[Vaadin 25.3<br/>Server-Side UI<br/>@Push<br/>@SessionScope Cache]
    end
    
    subgraph "Application Container"
        subgraph "Views Layer"
            DeckView[Deck Views]
            PracticeView[Practice View]
            StatsView[Stats View]
            AuthView[Auth Views]
        end
        
        subgraph "Service Layer"
            CardService[Card Service<br/>@Transactional]
            DeckService[Deck Service<br/>@Transactional]
            StatsService[Stats Service<br/>Caching]
        end
        
        subgraph "Infrastructure Layer"
            JDBC[JDBC Adapters<br/>+ RowMappers]
            Cache[Caffeine user cache<br/>session-scoped caches]
            Events[Spring Events<br/>Cache Invalidation]
        end
    end
    
    subgraph "Database"
        PG[(PostgreSQL 16<br/>HikariCP Pool)]
    end
    
    UI -->|HTTP loopback| DeckView
    
    DeckView --> DeckService
    DeckService --> JDBC
    JDBC --> PG
    
    DeckService --> Events
    Events --> Cache
    Cache --> StatsService
    
    style CardService fill:#4caf50,stroke:#388e3c,stroke-width:2px
    style Cache fill:#ff9800,stroke:#f57c00,stroke-width:2px
    style PG fill:#336791,stroke:#245a7c,stroke-width:2px
```

**Technologies:**
- **UI**: Vaadin 25.3 with server push
- **Business Logic**: Spring Boot services with @Transactional
- **Data Access**: JdbcTemplate with explicit SQL ([ADR-0003](../adr/adr-0003-vaadin-25-and-jdbctemplate.md))
- **Cache**: Caffeine for users; custom session-scoped caches (`@VaadinSessionScope`, `@SessionScope`) for decks, known cards and counts
- **Events**: Spring Events for decoupled cache invalidation

---

### Level 3: Component Diagram

```mermaid
graph TB
    Browser[Local browser]
    
    subgraph "Views Layer"
        DeckPages[Deck Pages<br/>DecksView<br/>DeckView<br/>DeckCreateView]
        PracticePages[Practice Pages<br/>PracticeView<br/>PracticeSettingsView]
        StatsPages[Stats Pages<br/>StatsView]
        AdminPages[Admin Pages<br/>AdminNewsView]
    end
    
    subgraph "Domain Layer"
        Ports[Ports<br/>CardRepository<br/>DeckRepository<br/>StatsRepository<br/>NewsRepository<br/>PasswordResetNotifier]
        Events[Domain Events<br/>ProgressChangedEvent<br/>DeckModifiedEvent]
        Models[Domain Models<br/>Card, Deck, User<br/>News, PracticeDirection]
    end
    
    subgraph "Service Layer"
        CardUseCase[CardUseCaseService<br/>+ Validation<br/>+ Event Publishing]
        DeckUseCase[DeckUseCaseService<br/>+ CRUD Operations]
        StatsUseCase[StatsService<br/>+ Caching Strategy]
        NewsUseCase[NewsService<br/>+ Content Management]
        AuthUseCase[AuthService<br/>PasswordResetService]
        PracticeService[PracticeSessionService<br/>+ Practice flow]
        Guard[DeckAccessGuard<br/>+ Ownership checks]
    end
    
    subgraph "Infrastructure (Internal)"
        Adapters[JDBC Adapters<br/>CardJdbcAdapter<br/>DeckJdbcAdapter<br/>StatsJdbcAdapter<br/>NewsJdbcAdapter<br/>UserJdbcAdapter]
        CacheLayer[Cache Layer<br/>KnownCardsCache<br/>UserDecksCache<br/>PaginationCountCache]
    end
    
    subgraph "Database"
        PG[(PostgreSQL 16)]
    end
    
    Browser --> DeckPages
    Browser --> PracticePages
    Browser --> StatsPages
    Browser --> AdminPages
    
    DeckPages --> CardUseCase
    PracticePages --> PracticeService
    PracticeService --> CardUseCase
    StatsPages --> StatsUseCase
    AdminPages --> NewsUseCase
    
    CardUseCase --> Ports
    DeckUseCase --> Ports
    StatsUseCase --> Ports
    NewsUseCase --> Ports
    CardUseCase --> Guard
    DeckUseCase --> Guard
    StatsUseCase --> Guard
    
    Ports --> Adapters
    Adapters --> PG
    
    CardUseCase --> Events
    Events --> CacheLayer
    CacheLayer --> StatsUseCase
    
    style CardUseCase fill:#4caf50,stroke:#388e3c,stroke-width:2px
    style Events fill:#ff9800,stroke:#f57c00,stroke-width:2px
    style CacheLayer fill:#ff9800,stroke:#f57c00,stroke-width:2px
    style PG fill:#336791,stroke:#245a7c,stroke-width:2px
```

**Key Components:**
- **UseCase Services**: Business logic, validation, transaction boundaries
- **JDBC Adapters**: Data access with explicit SQL control
- **Cache Layer**: Event-driven invalidation, multi-scope (UI/Session)
- **Local runtime**: Spring Boot on loopback with a PostgreSQL container

---

## Database Schema (ER Diagram)

The schema comes from the Flyway migrations in `src/main/resources/db/migration`.

```mermaid
erDiagram
    users ||--o{ user_roles : "has"
    users ||--o{ decks : "owns"
    users ||--o| user_settings : "configures"
    users ||--o{ password_reset_tokens : "requests"
    decks ||--o{ cards : "contains"
    decks ||--o{ deck_daily_stats : "tracks"
    decks ||--o{ known_cards : "marks"
    cards ||--o{ known_cards : "is known in"
    cards ||--o| card_schedules : "is scheduled by"

    users {
        bigserial id PK
        varchar email UK
        varchar password_hash
        varchar name
        timestamp created_at
    }

    user_roles {
        bigint user_id PK,FK
        varchar role PK
    }

    user_settings {
        bigserial id PK
        bigint user_id FK,UK
        varchar preferred_locale_code
    }

    password_reset_tokens {
        bigserial id PK
        varchar token UK "SHA-256 hash of the emailed token"
        bigint user_id FK
        timestamp expires_at
        timestamp created_at
        boolean used
    }

    decks {
        bigserial id PK
        bigint user_id FK
        varchar title
        varchar description
        timestamp created_at
        timestamp updated_at
    }

    cards {
        bigserial id PK
        bigint deck_id FK
        varchar front_text
        varchar back_text
        varchar example
        varchar image_url
        timestamp created_at
        timestamp updated_at
    }

    known_cards {
        bigserial id PK
        bigint deck_id FK
        bigint card_id FK
    }

    card_schedules {
        bigint card_id PK,FK
        smallint box "0..7"
        date due_date
        int lapses
        int reviews
        date introduced_on
        date last_reviewed_on
    }

    deck_daily_stats {
        bigint deck_id PK,FK
        date date PK
        int sessions
        int viewed
        int correct
        int hard
        bigint total_duration_ms
        bigint total_delay_ms
        bigint version
    }

    news {
        bigserial id PK
        varchar title
        text content
        varchar author
        timestamp created_at
        timestamp updated_at
    }
```

**Key Relationships:**
- `users` to `decks` (1:N): a user owns many decks; deleting the user deletes the decks
- `decks` to `cards` (1:N): a deck contains many cards
- `known_cards` marks a card as learned in a deck (unique per deck and card); the statistics queries read it
- `deck_daily_stats` keeps one row per deck and day
- `card_schedules` keeps the review schedule, at most one row per card; the deck of a card is read from `cards`
- `news` stands alone; only administrators write it
- The practice defaults (cards per session, order, direction) are not stored: they live in the browser session

---

## Cache Invalidation Flow

```mermaid
sequenceDiagram
    participant User
    participant UI as Practice view
    participant Service as StatsService
    participant DB as PostgreSQL
    participant Events as Spring events
    participant Cache as KnownCardsCache and PaginationCountCache

    User->>UI: Finish a practice session
    UI->>Service: recordSession(sessionData)
    Service->>Service: check the deck belongs to the user<br/>and every known and hard card is in that deck
    Service->>DB: INSERT/UPDATE deck_daily_stats, INSERT known_cards,<br/>INSERT/UPDATE card_schedules (one transaction)
    Service->>Events: publish ProgressChangedEvent(deckId)
    Service->>DB: commit
    Events->>Cache: onProgressChanged(event), after the commit
    Cache->>Cache: drop the entries of this deck
    UI->>UI: refresh the visible page (UI.access, server push)
```

**How it works:**
1. **Invalidation after the commit.** Every event drops the cached entries of its deck; nothing is skipped
   or delayed. The listeners are `@TransactionalEventListener` methods with the phase `AFTER_COMMIT`, so a page
   that loads the count after the invalidation reads the committed number. Without a running transaction
   they run at once. A read that began before the commit and stores its result after the invalidation can
   still cache the old number until the next event or the TTL. The card save and delete paths are the
   exception: `CardUseCaseService` calls `PaginationCountCache.invalidate` itself, inside its transaction and
   before the commit.
2. **Smart invalidation.** A progress change leaves the `ALL` filter count alone and drops only the
   `KNOWN_ONLY` and `UNKNOWN_ONLY` counts. Deleting a deck drops all of its counts.
3. **Server push.** The deck page refreshes through `UI.access()`; a pending flag merges repeated refreshes into one.
4. **TTL as a fallback.** Entries also expire (`app.cache.*.ttl-ms`).

**Known limits.** Both caches are scoped to a user session, and listeners run in the publishing thread
after the transaction commits. An event reaches the caches of the session that caused it, not those of
other open sessions of the same user. A rolled-back transaction that published an event drops nothing, because the cached
data is still true; the card save and delete paths, which invalidate directly, drop the count of the deck even
when the transaction rolls back after the write, and the next page load counts again. Events stay inside one JVM, so several instances would need a shared invalidation
channel; there is none.

---

## Authentication Flow

```mermaid
sequenceDiagram
    participant User
    participant UI as LoginView
    participant Security as Spring Security
    participant DB as PostgreSQL
    participant Session as Vaadin Session
    
    User->>UI: Enter credentials
    UI->>Security: authenticate(email, password)
    
    Security->>DB: SELECT * FROM users WHERE email=?
    DB-->>Security: User data
    
    Security->>Security: BCryptPasswordEncoder.matches()
    
    alt Valid credentials
        Security->>Session: Change the session id and save the security context
        Security-->>UI: Redirect to /decks
        Note over Session: The Vaadin state stays in the session,<br/>the old session id stops working
    else Invalid credentials
        Security-->>UI: One generic error message
    end
```

**Security Features:**
- BCrypt password hashing
- Spring Security session management
- MDC logging with requestId and userRef (a fingerprint of the login, not the email)
- Audit trail for auth events

---

## Local runtime

```mermaid
graph LR
    Browser[Local browser] -->|HTTP loopback| App[Memocards]
    App -->|JDBC| PostgreSQL[(PostgreSQL 16)]
```

`make demo` builds the application with its production frontend bundle and starts PostgreSQL locally.
`make dev` runs the development profile against the local database. For a containerized local app,
`make jib` builds the local image and `make docker` starts the app and database with the development
Compose override. See [local setup](../../README.md#getting-started-run-locally).

No server rollout or remote image publication is supported.

---

## Technology Stack Summary

| Layer | Technology | Purpose |
|-------|-----------|---------|
| **UI** | Vaadin 25.3 | Server-side rendering |
| **Business Logic** | Spring Boot 4.2 | Dependency injection, transactions, virtual threads |
| **Data Access** | JdbcTemplate | Explicit SQL control |
| **Database** | PostgreSQL 16 | Relational database |
| **Cache** | Caffeine + custom session caches | User cache; per-session deck, known-card and count caches |
| **Events** | Spring Events | Decoupled invalidation |
| **Security** | Spring Security | Authentication, authorization |
| **Observability** | Actuator and local application logs | Health, metrics, logs |
| **Local runtime** | Java and Docker Compose | Local app and PostgreSQL |
| **CI** | GitHub Actions | Tests by hand, security checks once a week |

---

## Interface rules

- Mobile first. Breakpoints: 768px (primary), 480px (small phones) and 1024px (desktop).
- Touch targets of at least 44 x 44px with 8px between them.
- Colors come from Lumo tokens; stylelint rejects others.
- UI text goes through `getTranslation(...)`, in English, Spanish and Russian.
- WCAG 2.1 AA is the target, not an audited result; there are no automated accessibility tests.
- There is no PWA: no web manifest, no service worker and no offline page.

---

## Terms

- **Deck**: a collection of flashcards.
- **Card**: one item to learn, with a front and a back.
- **Practice session**: one run through cards of a deck, with progress.
- **Known card**: a card that the user marked as learned.

---

## Files

### Documentation Index

- Architecture Overview (this file)
- Non-functional Requirements: [non-functional-requirements.md](./non-functional-requirements.md)
- Observability: [observability.md](./observability.md)
- Security & Privacy: [security.md](./security.md)
- Private vulnerability reporting: [SECURITY.md](../../SECURITY.md)
- Data Lifecycle: [data-lifecycle.md](./data-lifecycle.md)
- Release & Environments: [release-and-environments.md](./release-and-environments.md)
- CI/CD: [ci-cd.md](./ci-cd.md)
- Testing Strategy: [testing-strategy.md](./testing-strategy.md)
- Operations Runbooks: [operations-runbooks.md](./operations-runbooks.md)
- ADRs: [adr/](../adr/)
- Recorded decisions with their sources: [author-decisions.md](./author-decisions.md)
- Settings and their defaults: [application.yml](../../src/main/resources/application.yml) and [.env.example](../../.env.example)

Other:
- Project overview: [README.md](../../README.md)
- Contributor guide: [CONTRIBUTING.md](../CONTRIBUTING.md)
