# Security Policy

## Supported versions

This is an educational project. Security reports are accepted for the current default branch; no separate release support window is published.

## Report a vulnerability

Open a private GitHub security advisory:

https://github.com/apolenkov/memocards/security/advisories/new

We acknowledge a report within 7 days.

Do not disclose vulnerabilities in a public issue. Include the affected component, reproduction steps, impact, and a suggested fix when available.

## Security boundaries

Memocards is a Java and Spring Boot application. Security-sensitive areas include authentication and sessions, route and service authorization, database access, environment-based configuration, and deployment files. Do not include real credentials or personal data in reports.

## Release checks

Before a release, review changes to authentication, authorization, persistence, secrets handling, and deployment configuration. Use the repository's current build and CI checks for the reviewed commit.

For non-security contributions, follow [CONTRIBUTING.md](docs/CONTRIBUTING.md).
