# CI/CD

## Workflows

| Workflow | File | Runs on | What it does |
|----------|------|---------|--------------|
| Pull Request Validation | `pr.yml` | pull request to `master` | Dependency Review (fails on moderate findings, denies GPL-3.0 and AGPL-3.0 licenses), the Test Suite, and `docker compose config` for the base, dev, prod and infrastructure compose files with `env.sample`. The compose job also runs `scripts/check-image-tag.sh` and `scripts/check-image-trim.sh`, see [Release flow](release-and-environments.md#release-flow) |
| Breaking Changes Check | `breaking-changes.yml` | pull request to `master` | Looks for `BREAKING CHANGE` or `!:` in the commit subjects of the pull request and comments on it when it finds one |
| CI | `ci.yml` | push to `master`, manual | The Test Suite |
| Main Branch Tests | `main.yml` | tag `v*.*.*`, manual | The Test Suite |
| Test Suite | `test.yml` | called by the workflows above | Three jobs: code quality, unit tests, integration tests |
| Security Audit | `security.yml` | manual | OWASP Dependency-Check, a vulnerability summary and a Trivy scan of the `latest` image; findings do not fail the run |
| Cleanup PR Caches | `cleanup-caches.yml` | pull request closed | Deletes the caches of that pull request |

The jobs of the Test Suite:

1. **Code quality**: `./gradlew spotlessCheck codeQuality lintCss verifyJibFrontend` (Spotless, Checkstyle, PMD, SpotBugs, SonarLint, stylelint, and a check that the production frontend is inside the Jib classpath)
2. **Unit tests**: `./gradlew test -x integrationTest`, then `jacocoTestCoverageVerification`
3. **Integration tests**: `./gradlew integrationTest` on PostgreSQL started by Testcontainers

The actions in the workflows are pinned to commit SHAs.

## Build and deploy

The pipeline does not build, push or deploy the image.

- **Image:** `make jib` builds it locally and `make jib-push` pushes it to `ghcr.io/apolenkov/memocards` with Jib.
- **Server:** the Ansible playbook `infrastructure/ansible/playbooks/deploy.yml` pulls the image and recreates the containers. It is run by hand.

## Quality Gates

- Unit and integration tests must pass
- Coverage floor: domain, model and service packages ≥ 50% lines on unit tests (`jacocoTestCoverageVerification`)
- Lint: zero errors (Spotless, Checkstyle, PMD, SpotBugs, SonarLint)
- Not a gate yet: the OWASP Dependency-Check and Trivy scans run only when started by hand, and their findings do not fail the run
- Not in the pipeline: image signing, an image scan on pull requests, automatic deploy
