# Local checks and GitHub workflows

The repository supports local launch and local image builds only. There is no server deployment or remote image publication.

## Workflows

| Workflow | Start | What it checks |
|----------|-------|----------------|
| CI | manual | Test Suite |
| Pull request validation | manual, with a pull request number | The selected PR base/head dependency review, Test Suite on that same head, and local Compose validation |
| Test Suite | reusable | Java code quality, unit tests and PostgreSQL integration tests |
| Security Audit | weekly or manual | Dependencies in the Gradle production runtime classpath and npm lock file, and a Trivy scan of the current locally built image archive |
| CodeQL | weekly or manual | Java and TypeScript code |

Workflow definitions do not start on push or pull request. When running the manual PR workflow, give the
pull request number so that all its checks use the same commit. No workflow builds or publishes a remote
image or deploys an application. The Security Audit builds an image in the runner and scans its local archive without registry publication. All actions remain pinned to commit SHAs.

## Local checks

- `npm ci` installs the pinned TypeScript check dependencies.
- `npm run check` runs the shared standard, type, lint, formatting, spelling, layer, name, unused code,
  duplication, CSS, YAML and script-test checks.
- `./gradlew test` runs Java unit tests and the coverage gates.
- `./gradlew integrationTest` runs integration tests with PostgreSQL in Testcontainers.
- `./gradlew check` runs unit tests and static analysis, including the packaged frontend verification.
- `make verify` runs the Java checks, mutation tests, integration tests, the Chromium test
  `LearnerFlowBrowserTest` (Gradle `browserTest`) and npm checks.
- The manual PR workflow validates the base and development Compose files with
  `docker compose config` and runs Dependency Review against the selected PR revisions.

See [Contributing](../CONTRIBUTING.md) for the prerequisites and
[Local build and environments](release-and-environments.md) for the local run commands.

## Quality gates

- Java unit and integration tests must pass.
- Coverage floors for the business core and all main classes are defined in [build.gradle.kts](../../build.gradle.kts);
  see [testing strategy](testing-strategy.md#coverage-gate). Untested classes count as zero.
- Lint: zero errors (Spotless, PMD, SpotBugs, SonarLint); Checkstyle warning mode is unchanged.
- The Security Audit fails on a known vulnerability in shipped libraries or npm dependencies, or a HIGH or CRITICAL finding in the local image scan.
- Private vulnerability reporting: [SECURITY.md](../../SECURITY.md).
- The native repository tests must meet their successful-test floor with no failures, skips, cancellations or todo tests.
