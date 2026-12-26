# CI/CD

## Workflows

| Workflow                | File           | Runs on                                                              | What it does                                                                                                                                                                                                                                                                                                                                                                                                                                             |
| ----------------------- | -------------- | -------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Pull Request Validation | `pr.yml`       | disabled on GitHub; once enabled, manual, with a pull request number | Dependency Review compares the selected PR’s base and head commits (fails on moderate findings, denies GPL-3.0 and AGPL-3.0 licenses). The Test Suite and Docker Compose job check the same PR head SHA as Dependency Review, regardless of the dispatch branch. The Compose job runs `npm run check`, `docker compose config` for the base, dev, prod and infrastructure compose files with `.env.example`, and the [delivery checks](#delivery-checks) |
| CI                      | `ci.yml`       | manual                                                               | The Test Suite                                                                                                                                                                                                                                                                                                                                                                                                                                           |
| Test Suite              | `test.yml`     | called by `pr.yml` and `ci.yml`                                      | Four jobs: code quality, unit tests, integration tests, browser test                                                                                                                                                                                                                                                                                                                                                                                     |
| Security Audit          | `security.yml` | once a week and manual                                               | OSV-Scanner over the libraries the application ships (a Gradle lock file of the production runtime classpath) and `package-lock.json` (no key needed; a known vulnerability fails the run); a Trivy scan of the `latest` image: a HIGH or CRITICAL finding fails the run                                                                                                                                                                                 |
| CodeQL                  | `codeql.yml`   | once a week and manual                                               | Looks for bugs and security flaws in the Java and TypeScript code; the findings are in the Security tab of the repository                                                                                                                                                                                                                                                                                                                                |

`pr.yml` is disabled on GitHub. The commands of the Test Suite and of the delivery checks below run on your computer;
Dependency Review runs only in this workflow. To run the workflow, enable it first: `gh workflow enable pr.yml`, then
`gh workflow run pr.yml -f pr=<number>`.

The jobs of the Test Suite:

1. **Code quality**: `./gradlew spotlessCheck codeQuality lintCss verifyJibFrontend` (Spotless, Checkstyle, PMD, SpotBugs, SonarLint, stylelint, and a check that the production frontend is inside the Jib classpath)
2. **Unit tests**: `./gradlew test`, then `jacocoTestCoverageVerification jacocoAllClassesCoverageVerification`
3. **Integration tests**: `./gradlew integrationTest` on PostgreSQL started by Testcontainers
4. **Browser test**: `./gradlew browserTest`, the learner flow in headless Chromium on the production frontend

Only the code quality and the browser jobs build the Vaadin frontend: compilation, tests and static analysis read the
classes and the resources without it. Gradle keeps the results of the tasks (build cache) and of the build scripts
(configuration cache), so a repeated run does only what the change needs.

The actions in the workflows are pinned to commit SHAs.

### Delivery checks

The Compose job of `pr.yml` runs nine npm commands from `scripts/checks/`. They use fakes or throwaway files and reach no server.
Eight of them, all except `check:image-tag`, are part of `npm run check`, so `make verify` runs them on your computer.
`check:image-tag` needs `docker compose`, which `npm run check` does not need: while the workflow is disabled, run it
on your computer with `npm run check:image-tag`.

| Command                                | What it proves                                                                        |
| -------------------------------------- | ------------------------------------------------------------------------------------- |
| `npm run check:ansible-age`            | the age-encrypted secrets and inventory reach the playbook and are removed afterwards |
| `npm run check:image-tag`              | the pinned image tag or digest reaches `docker compose`                               |
| `npm run check:jib-push`               | `make jib-push` refuses a working tree with changed tracked files                     |
| `npm run check:image-trim`             | a deploy removes only old local images                                                |
| `npm run check:container-wait`         | the waits of the deploy end correctly for every container state                       |
| `npm run check:rollback`               | a failed deploy restores the previous files and image                                 |
| `npm run check:deploy-flow`            | `deploy.yml` from start to end                                                        |
| `npm run check:monitoring-diagnostics` | the monitoring waits and `diagnostics.yml`                                            |
| `npm run check:command-shell-syntax`   | no Ansible command task contains shell syntax                                         |

Details: [Release flow](release-and-environments.md#release-flow).

## Build and deploy

The pipeline does not build, push or deploy the image.

- **Image:** `make jib` builds it locally and `make jib-push` pushes it to `ghcr.io/apolenkov/memocards` with Jib.
- **Server:** the Ansible playbook `infrastructure/ansible/playbooks/deploy.yml` pulls the image and recreates the containers. It is run by hand through `node scripts/deploy/ansible-playbook.ts`, which decrypts the age-encrypted secrets and inventory for that run.

## Quality Gates

- Unit, integration and browser tests must pass
- Coverage floors: `domain`, `model`, `practice` and `service` ≥ 83% lines, 74% branches and 87% methods, and all main classes ≥ 73% lines, 56% branches and 74% methods on unit tests; classes without tests count as zero (`jacocoTestCoverageVerification`, `jacocoAllClassesCoverageVerification`)
- Lint: zero errors (Spotless, PMD, SpotBugs, SonarLint); Checkstyle runs in warning mode (`severity=warning`) and does not fail the build
- Dependency scan: a known vulnerability in a library the application ships or in `package-lock.json` fails the Security Audit; a HIGH or CRITICAL finding of the Trivy image scan fails it too
- Not in the pipeline: image signing, an image scan on pull requests, automatic deploy
