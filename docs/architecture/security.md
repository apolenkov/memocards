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
- Demo users (`user@example.com`, `admin@example.com`) exist only when `SEED_DEMO_DATA=true`. Their passwords
  come from `DEMO_USER_PASSWORD` and `DEMO_ADMIN_PASSWORD` and are set again on every start; the production
  env template takes them from Ansible Vault.

## Authorization

- Routes: every view has `@AnonymousAllowed` or `@RolesAllowed`. The admin news page needs `ROLE_ADMIN`.
- Ownership: `DeckAccessGuard` in the service layer checks the signed-in user before every use case
  that takes a deck or card id, including statistics and cache reads. A foreign deck looks missing to reads;
  writes fail with `AccessDeniedException` and an audit log entry. The UI cannot bypass it: the check sits
  under the views, not in them.
- `DeckOwnershipIntegrationTest` proves these rules on PostgreSQL.

## Password reset

- The reset token is sent only through the `PasswordResetNotifier` port. The requester never sees it.
- The database stores a SHA-256 hash of the token, so a leaked row is not a working link.
- Tokens expire after 24 hours and work once. A second request within 5 minutes is ignored.
- The form gives the same answer for any email, so it does not reveal which accounts exist.
- Delivery: in the `dev` profile the link is written to the log. No email channel is wired yet (see gaps).

## HTTP headers

Set in `SecurityConfig` and written before the request is handled, so Vaadin pages get them too:

- `Content-Security-Policy`: `default-src 'self'`, no plugins, no framing, `base-uri` and
  `form-action` limited to the app. Vaadin Flow needs `'unsafe-inline'` and `'unsafe-eval'` for scripts,
  so the policy does not stop inline script injection on its own; Vaadin escapes text in components.
- `X-Frame-Options: DENY`, `X-Content-Type-Options: nosniff`, HSTS for one year on HTTPS.

## Actuator

- `/actuator/health` and `/actuator/info` are public.
- `/actuator/prometheus` is open for the Prometheus scraper inside the Docker network; nginx returns 404
  for every `/actuator` path except health, so it is not reachable from outside.
- Every other actuator endpoint needs `ROLE_ADMIN` (`ActuatorSecurityIntegrationTest`).

## Data access

- All SQL goes through `JdbcTemplate` with bound parameters. Dynamic filters build the query from fixed
  fragments, never from user text.
- Schema changes go through Flyway migrations.

## Logging

- The audit log records logins, failed logins, password reset requests and destructive actions.
- Login events keep the login name: it is needed to investigate password guessing.
- Other log lines carry user ids, not emails, names or card text.
- Session ids are not logged; a short SHA-256 fingerprint links the start and end of a session.
- Repeated failed logins from one IP raise a `SECURITY ALERT` line in the security log.

## Secrets

- No secrets in the repository. The app reads them from environment variables; `env.sample` lists the names.

## Dependencies

- Dependabot opens monthly update pull requests for Gradle, npm, GitHub Actions and Docker Compose images.
- OWASP Dependency-Check and the Trivy image scan run from the Security Audit workflow on demand.

## Known gaps

- No email delivery for password reset links outside the `dev` profile.
- Failed logins are logged and alerted, not throttled or locked.
- No multi-factor authentication.
- The CSP allows inline scripts because Vaadin Flow requires it.

## Links

- [SecurityConfig.java](../../src/main/java/org/apolenkov/application/config/security/SecurityConfig.java)
- [DeckAccessGuard.java](../../src/main/java/org/apolenkov/application/service/security/DeckAccessGuard.java)
- [PasswordResetService.java](../../src/main/java/org/apolenkov/application/service/security/PasswordResetService.java)
- [SecurityAuditAspect.java](../../src/main/java/org/apolenkov/application/config/security/SecurityAuditAspect.java)
- Data retention: [data-lifecycle.md](./data-lifecycle.md)
