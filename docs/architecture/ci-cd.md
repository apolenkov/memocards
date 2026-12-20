# CI/CD

## Workflows

| Workflow | File | Runs on | What it does |
|----------|------|---------|--------------|
| Pull Request Validation | `pr.yml` | manual, with a pull request number | Dependency Review compares the selected PR’s base and head commits (fails on moderate findings, denies GPL-3.0 and AGPL-3.0 licenses). The Test Suite and Docker Compose job check the same PR head SHA as Dependency Review, regardless of the dispatch branch. The Compose job runs `docker compose config` for the base, dev, prod and infrastructure compose files with `env.sample`. The compose job also runs `scripts/check-image-tag.sh`, `scripts/check-image-trim.sh` and `scripts/check-ansible-age.sh`, see [Release flow](release-and-environments.md#release-flow) |
| Breaking Changes Check | `breaking-changes.yml` | manual, with a pull request number | Looks for `BREAKING CHANGE` or `!:` in the commit subjects of the pull request and comments on it when it finds one |
| CI | `ci.yml` | manual | The Test Suite |
| Main Branch Tests | `main.yml` | manual | The Test Suite |
| Test Suite | `test.yml` | called by `pr.yml`, `ci.yml` and `main.yml` | Three jobs: code quality, unit tests, integration tests |
| Security Audit | `security.yml` | manual | OSV-Scanner over the libraries the application ships (a Gradle lock file of the production runtime classpath) and `package-lock.json` (no key needed; a known vulnerability fails the run); a Trivy scan of the `latest` image, manual only |
| Cleanup PR Caches | `cleanup-caches.yml` | manual, with a pull request number | Deletes the caches of that pull request |

The jobs of the Test Suite:

1. **Code quality**: `./gradlew spotlessCheck codeQuality lintCss verifyJibFrontend` (Spotless, Checkstyle, PMD, SpotBugs, SonarLint, stylelint, and a check that the production frontend is inside the Jib classpath)
2. **Unit tests**: `./gradlew test -x integrationTest`, then `jacocoTestCoverageVerification jacocoAllClassesCoverageVerification`
3. **Integration tests**: `./gradlew integrationTest` on PostgreSQL started by Testcontainers

The actions in the workflows are pinned to commit SHAs.

## Build and deploy

The pipeline does not build, push or deploy the image.

- **Image:** `make jib` builds it locally and `make jib-push` pushes it to `ghcr.io/apolenkov/memocards` with Jib.
- **Server:** the Ansible playbook `infrastructure/ansible/playbooks/deploy.yml` pulls the image and recreates the containers. It is run by hand through `scripts/ansible-playbook.sh`, which decrypts the age-encrypted secrets and inventory for that run.

## Quality Gates

- Unit and integration tests must pass
- Coverage floors: `domain`, `model` and `service` ≥ 63% lines and all main classes ≥ 24% lines on unit tests; classes without tests count as zero (`jacocoTestCoverageVerification`, `jacocoAllClassesCoverageVerification`)
- Lint: zero errors (Spotless, Checkstyle, PMD, SpotBugs, SonarLint)
- Dependency scan: a known vulnerability in a library the application ships or in `package-lock.json` fails the Security Audit; the Trivy scan of the image runs only when started by hand, and its findings do not fail the run
- Not in the pipeline: image signing, an image scan on pull requests, automatic deploy
