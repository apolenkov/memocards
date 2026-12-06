## Why

Practice shows every card of a deck in every session. The only memory of the user's progress is a known or unknown flag per card, so a card marked known is simply hidden and never comes back, and a card marked hard comes back in the next session whether it was seen a minute or a month ago. Learning flashcards is a scheduling problem: a card must return just before it would be forgotten. The application has no such logic, and the domain model is a set of getters over four tables.

## What Changes

- Add a scheduler: a pure domain service that takes the current state of a card and the answer (know or hard) and returns the next state with a due date. It uses a ladder of growing intervals (Leitner boxes).
- Remember the schedule of each card: a new table `card_schedules` (box, due date, lapses, reviews, first and last review) and a migration that schedules the cards already marked as known.
- Record the answers of a practice session through the existing end-of-session path, so the schedule moves with the answers.
- Add a practice filter "due": the cards that are due today, oldest first, plus a limited number of new cards per day.
- The known and unknown flag, its filters and the deck progress percent keep their meaning.

## Capabilities

### New Capabilities

- `spaced-repetition`: when a card is due, how an answer moves it, how many new cards a day are offered, and how the cards already known are brought into the schedule.

### Modified Capabilities

None. There is no accepted spec in this repository yet; this change adds the first one.

## Impact

- Database: migration V12 adds `card_schedules` and fills it from `known_cards`. Additive; the previous release ignores the table, so a rollback of the application needs no database step.
- Code: a scheduler in the domain layer, a repository port and a JDBC adapter, the practice session record path (`StatsService.recordSession` and `SessionStatsDto`), the practice filter and its texts in three languages.
- Out of scope: ease factors of SM-2 (the practice screen has two answer buttons), time zones per user, a settings page for the daily limit, importing from other flashcard programs.
