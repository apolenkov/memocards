# How this project was built

Who did what, so you can ask the right questions. Numbers come from `git log` on `master`.
Русская версия: [how-it-was-built.ru.md](how-it-was-built.ru.md).

## 2025: the course project

- I wrote Memocards from August to November 2025 as the graduation project of the OTUS course
  "Java Developer. Professional": 527 commits, 34 release tags from `v0.1.0` (27 October) to `v0.9.1` (8 November).
- I recorded the architecture decisions in ADR-0001 (Vaadin and JDBC) and ADR-0002 (Nginx and Traefik), October 2025.
- I worked in the Cursor editor with project rules for its AI assistant (the `.cursor/rules` folder, added in August 2025).

## November and December 2026: the public version

- 15 commits between 18 November and 4 December 2026: upgrade to Vaadin 25 and Spring Boot 4, CI hardening,
  a one-command demo.
- 6 of them were written with coding agents (Claude Code, Codex). Their commit messages name the agent in a
  `Co-Authored-By` line.
- Pull request #15 (December 2026) is a review pass done by coding agents: deck access checks, password reset,
  a coverage gate, docs that match the code. I set the goals, and I accept or reject each change.

## How to tell the parts apart

- A commit written with an agent has a `Co-Authored-By` line that names it.
- Commits from 2025 have no such lines.
