# Local operations runbook

## Application or database does not start

- Run `make status` to check the local application and database.
- `make logs` shows PostgreSQL logs; `make docker-logs` shows the local containerized app logs.
- For the Java development server or demo, read the terminal output and the local application logs.
- Check that JDK, Node.js, Docker and Docker Compose meet the prerequisites in the
  [README](../../README.md#getting-started-run-locally).
- Stop the local demo with Ctrl+C and `make demo-stop`, or stop the Compose app with
  `make docker-stop`. These commands preserve the local database volume.

## Local disk space

`make docker-images` lists Memocards images, and `make docker-clean` removes eligible old project
tags while retaining the newest three distinct images. Do not run cleanup concurrently with a build.
`make erase` deliberately removes local database data; it is not a routine cleanup command.
See [data lifecycle](data-lifecycle.md) before any data removal.

This repository does not support operating a remote server.
