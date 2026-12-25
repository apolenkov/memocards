# Security and privacy

This page describes what the code does today. Gaps are listed at the end.

## Threat model

The main risks for a multi-user flashcard app (OWASP Top 10):

- A01 Broken access control: one user reading or changing another user's decks.
- A07 Identification and authentication failures: account takeover through login or password reset.
- A03 Injection: SQL built from user input.

## Authentication and sessions

- Spring Security with the Vaadin login view and a server-side HTTP session.
- Passwords are hashed with BCrypt (`SecurityConfig.passwordEncoder`).
- Session cookie: `HttpOnly`, `SameSite=Lax`. `Secure` is set by `SESSION_COOKIE_SECURE=true`,
  which the production env template sets because production runs behind HTTPS.
- Logout invalidates the session and deletes the session cookie.
- Signing in changes the HTTP session id (`changeSessionId`), so an id known before sign-in is useless after it
  (session fixation). The Vaadin UI state stays in the session; the demo run shows that `/decks` still works after
  sign-in. `AuthServiceSessionIntegrationTest` checks the new id and the saved security context.
- The login page shows one message for every failure; the reason goes to the audit log.
- Demo users (`user@example.com`, `admin@example.com`) are created only when `SEED_DEMO_DATA=true`. It is off by
  default; `.env.example` and `make demo` turn it on. The passwords come from `DEMO_USER_PASSWORD` and
  `DEMO_ADMIN_PASSWORD`, startup fails when they are missing, and they are set again on every start. Turning the
  flag off later does not delete users that already exist. The production env template still turns seeding on, as
  set for the public demo stand, which is off now, and takes the passwords from the deployment secrets: a deploy
  with this template creates the demo users again.

## Authorization

- Routes: every view has `@AnonymousAllowed` or `@RolesAllowed`. The admin news page needs `ROLE_ADMIN`.
- Ownership: `DeckAccessGuard` in the service layer checks the signed-in user before every use case
  that takes a deck or card id, including statistics and cache reads. A foreign deck looks missing to reads;
  writes fail with `AccessDeniedException` and an audit log entry. The UI cannot bypass it: the check sits
  under the views, not in them.
- A practice session can mark only cards of its own deck as known: `StatsService.recordSession` checks every card id
  in the session against the deck. `DeckOwnershipIntegrationTest` covers a card of another user and a card of
  another deck of the same user.
- News: `NewsService` itself requires `ROLE_ADMIN` to create, change or delete (`AdminAccessGuard`), so the
  check does not depend on the view.
- `DeckOwnershipIntegrationTest` proves the deck rules on PostgreSQL.

## Password reset

- The reset token is sent only through the `PasswordResetNotifier` port. The requester never sees it.
- The database stores a SHA-256 hash of the token, so a leaked row is not a working link.
- Tokens expire after 24 hours and work once. The service consumes the token with one `UPDATE ... WHERE used = false
  AND expires_at > now` before it changes the password, so of two requests with the same token only one succeeds
  (`PasswordResetIntegrationTest` runs them in parallel). A second request within 5 minutes is ignored.
- The new password is hashed as typed, the same as at registration and sign-in.
- The reset page never puts the token into an error: the error handler logs a fixed label instead, and the
  route that the error handler and the error page log is masked (`RouteConstants.maskForLog`). The reset
  link itself is a path, so the access logs of nginx and Traefik record it; keep those logs private.
- The page shows the same message for any email.
- Delivery: in the `dev` profile and in `make demo` the link is written to the log. Other profiles have no
  email channel yet (see gaps).

## HTTP headers

Set in `SecurityConfig` and written before the request is handled, so Vaadin pages get them too:

- `Content-Security-Policy`: `default-src 'self'`, no plugins, no framing, `base-uri` and
  `form-action` limited to the app. Vaadin Flow needs `'unsafe-inline'` and `'unsafe-eval'` for scripts,
  so the policy does not stop inline script injection on its own; Vaadin escapes text in components.
- `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, and HSTS for one year when the request is HTTPS.
- In production a request goes through nginx (TLS), then Traefik, then the app. Traefik keeps the `X-Forwarded-*` headers that
  nginx sets (`forwardedHeaders.trustedIPs`), so the app sees the client address and https. nginx sends HSTS
  (two years, preload), `X-Frame-Options`, `nosniff` and `Referrer-Policy`, and hides the copies set by the app
  and by Traefik's `secure-headers` middleware, so each header goes out once. The CSP and
  `X-XSS-Protection: 0` come from the app.

## Actuator

- `/actuator/health` and `/actuator/info` need no login. Health details are shown to admins only.
- `/actuator/prometheus` is open for the Prometheus scraper inside the Docker network.
- From outside, nginx returns 404 for every `/actuator` path except health.
- Every other actuator endpoint needs `ROLE_ADMIN` (`ActuatorSecurityIntegrationTest`).

## Data access

- All SQL goes through `JdbcTemplate` with bound parameters. Dynamic filters build the query from fixed
  fragments, never from user text.
- Schema changes go through Flyway migrations.

## Logging

- The audit log records sign-ins, failed sign-ins, logouts and session ends, password reset requests, and deck and
  news changes (news lines carry the author and ids, not the title).
  It goes to `audit.log` only, which lives in `/app/logs` in the container, mounted from `APP_LOGS_PATH` on the
  host (default `./logs`). Files are rotated daily and kept for 365 days or 5 GB. Promtail reads container
  output, so audit lines are not in Loki or Grafana, and nothing copies the file off the host.
- Sign-in, failed sign-in, logout and session events in the audit log keep the login name, and so does the
  brute-force alert: it is needed to investigate password guessing.
- Other lines the application writes, at every level, carry numeric ids instead of emails, deck titles, card text
  or search text. The one exception is the reset link line in `dev` and `make demo`, which names the account it
  is for. Stack traces from the PostgreSQL driver are logged as they come and can quote a value, for example
  the email in a unique-constraint error. Values that come from the address of the error page are cut and have
  control characters replaced (`LogText`), so a caller cannot forge a log line.
- `requestId` links the lines of one request. A client-supplied `X-Request-ID` is used only when it is a short
  token of letters, digits and dashes; otherwise the app generates one.
- The MDC field `userRef` is a 12-character SHA-256 fingerprint of the login, and session ids are logged the
  same way. It is a pseudonym, not anonymisation: whoever has the list of logins can compute it. It keeps
  emails out of log storage and lets you follow one user's requests.
- Five failed sign-ins from one client address within 15 minutes (a fixed window that starts at the first
  failure) raise one `SECURITY ALERT` line per window. The login page and a direct `POST /login` both count:
  `FailedLoginMonitor` listens to Spring Security's authentication failure events. The address comes from the servlet container, which reads `X-Forwarded-For`
  only from trusted internal proxies; Traefik passes on the address that nginx saw.

## Secrets

- No plaintext secrets in the repository. The deployment secrets belong in
  `infrastructure/ansible/secrets.yml.age`, encrypted with age; the private identity stays outside the repository. The file
  is added with the [one-time migration](../../infrastructure/ansible/README.md#one-time-migration-from-the-lost-ansible-vault). The app reads the values
  from environment variables; `.env.example` lists the names.

## Dependencies

- Dependabot opens update pull requests on the 1st and the 15th of each month for Gradle, npm, GitHub Actions and Docker Compose images.
- The Security Audit workflow runs OSV-Scanner over the libraries the application ships (a Gradle lock file of the production runtime classpath) and `package-lock.json`, and Trivy over the `latest` image. It starts once a week and by hand; a known vulnerability in a library or a HIGH or CRITICAL finding in the image fails the run.
- The CodeQL workflow looks for bugs and security flaws in the Java and TypeScript code once a week.

## Known gaps

- The graduation release `v0.9.1` has several security flaws that are fixed on `master`; the two most serious: the reset token was shown to the
  requester, and a deck could be read or changed by id without an ownership check.
- No email delivery for password reset links outside the `dev` profile and `make demo`.
- An address that used up its failed sign-ins (five in 15 minutes by default) is refused until the window ends. The
  count is kept in memory per instance, accounts are not locked, and parallel requests can pass the limit by a few.
- Password reset requests are limited per account (one per 5 minutes), not per client address.
- Resetting a password does not end the user's other sessions.
- No multi-factor authentication.
- The CSP allows inline scripts because Vaadin Flow requires it.

## Links

- [SecurityConfig.java](../../src/main/java/org/apolenkov/application/config/security/SecurityConfig.java)
- [DeckAccessGuard.java](../../src/main/java/org/apolenkov/application/service/security/DeckAccessGuard.java)
- [PasswordResetService.java](../../src/main/java/org/apolenkov/application/service/security/PasswordResetService.java)
- [FailedLoginMonitor.java](../../src/main/java/org/apolenkov/application/config/security/FailedLoginMonitor.java)
- Data retention: [data-lifecycle.md](./data-lifecycle.md)
