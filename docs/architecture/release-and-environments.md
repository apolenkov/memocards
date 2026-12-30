# Local build and environments

## Environments

- `make demo`: local PostgreSQL plus the packaged application with the demo profile and compiled frontend.
- `make start` and `make dev`: local database and Java development server on loopback.
- `make jib` and `make docker`: local image build (`jibDockerBuild`) and development Compose app/database.
- `make demo-stop` and `make docker-stop`: stop local containers without removing the database volume.

Follow the [local setup](../../README.md#getting-started-run-locally) for prerequisites.
Local settings are listed in [.env.example](../../.env.example); keep local values out of Git.

## Build

The Gradle version comes from Git. `./gradlew build` builds the application; `make jib` builds
the image in the local Docker daemon. The local Compose app refuses to pull a missing app image; run `make jib` first. `verifyJibFrontend` checks the packaged frontend.
`make docker-clean` retains the three newest distinct local Memocards images and
removes only eligible older project tags, without forced deletion.

No server rollout or remote image publication is supported. The repository does not operate any
external server or remove previously deployed services, data or images.

For private vulnerability reporting, see [SECURITY.md](../../SECURITY.md).

## Feature flags

None. Behaviour that differs by environment is set with Spring profiles and environment variables
(see `.env.example`).
