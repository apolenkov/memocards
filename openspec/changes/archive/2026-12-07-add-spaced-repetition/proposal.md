## Why

A practice session takes the cards of a deck that are not marked known, by default in random order and no more than 10 of them. The only memory of the user's progress is a known or unknown flag per card, so a card marked known drops out of practice and nothing brings it back on its own, and when a card marked hard returns does not depend on whether it was seen a minute or a month ago. Learning flashcards is a scheduling problem: a card must return just before it would be forgotten. The application has no such logic.

## What Changes

- Add a scheduler: a pure domain service that takes the current state of a card and the answer (know or hard) and returns the next state with a due date. It uses a ladder of growing intervals (Leitner boxes).
- Remember the schedule of each card: a new table `card_schedules` (box, due date, lapses, reviews, day of the first answer, day of the last answer) and a migration that schedules the cards already marked as known.
- Record the answers of a practice session through the existing end-of-session path, so the schedule moves with the answers; answers for one card that arrive at the same time are applied one after another.
- Add a button "Practice due cards" on the deck screen that opens the practice screen in due mode: a session of the cards that are due today, oldest first and in that order, plus a limited number of new cards per day. It is a start path of its own, because today practice is built from the cards that are not known, shuffled and cut to a default size.
- Reset of a deck's progress also clears its schedule.
- The known and unknown flag, its filters and the deck progress percent keep their meaning: the schedule never changes the flag.

## Capabilities

### New Capabilities

- `spaced-repetition`: when a card is due, how an answer moves it, how many new cards a day are offered, and how the cards already known are brought into the schedule.

### Modified Capabilities

None. There is no accepted spec in this repository yet; this change adds the first one.

## Impact

- Database: one migration (the next free version after the open changes for email case and reset token time) adds `card_schedules` and fills it from `known_cards`. Additive; the previous release ignores the table, so a rollback of the application needs no database step.
- Code: a scheduler in the domain layer, a repository port and a JDBC adapter, the practice session record path (`StatsService.recordSession` and `SessionStatsDto`), the deck progress reset, a due session builder, the new button on the deck screen and the mode parameter of the practice screen, and their texts in three languages.
- Out of scope: ease factors of SM-2 (the practice screen has two answer buttons), time zones per user, a settings page for the daily limit, importing from other flashcard programs.
