## 1. Scheduler

- [ ] 1.1 Add the `Grade` type (know, hard), the `CardSchedule` value (box, due date, lapses, reviews, introduced on, last reviewed on) and the interval table in one domain package.
- [ ] 1.2 Add `SpacedRepetitionScheduler`: a pure function from a state (or none), a grade and a date to the next state.
- [ ] 1.3 Unit tests: every row of the transition table, the top box, a lapse from each box, a second know on the same day, a hard after a know on the same day, a know after a hard on the same day, a card taken over from `known_cards` (no last review) and a seeded random walk of 10000 answers that never leaves boxes 0 to 7 and never gives a due date before the review date.

## 2. Storage

- [ ] 2.1 Migration with the next free version number: `card_schedules` (no deck column), its index on the due date, and the backfill from `known_cards` joined to `cards` (box 2, due today + 3 + card id modulo 5, `reviews`, `lapses`, `introduced_on` and `last_reviewed_on` empty, `ON CONFLICT (card_id) DO NOTHING`, no row for other cards). Check the merge order of the open migrations before choosing the number.
- [ ] 2.2 `CardScheduleRepository` port, `CardScheduleSqlQueries` and a JDBC adapter: insert placeholder rows for cards without one and return the ids that were inserted (`ON CONFLICT DO NOTHING ... RETURNING`), read rows by card ids `FOR UPDATE` in card id order, update, find the due cards of a deck up to a date in the order of decision 3 (deck read from `cards`), count the cards of a deck introduced on a date, delete the rows of a deck.
- [ ] 2.3 Integration tests on PostgreSQL: one row per card, the due query orders and filters, a deleted card or deck leaves no row, a foreign deck's rows are never returned, a card moved to another deck is due in the new deck only.
- [ ] 2.4 Migration test: run the migration on data written before it, including a card with `known_cards` rows for two decks; check the box, the due-date spread, the empty review fields, one row per card and that cards outside `known_cards` have no row.

## 3. Recording answers

- [ ] 3.1 Add the ids of the cards marked hard to `SessionStatsDto` and its builder, and fill them in the practice session.
- [ ] 3.2 Apply the scheduler in `StatsService.recordSession` in the same transaction as the counters, with the locking and the order of steps of decision 7 (counters, placeholder inserts and the `FOR UPDATE` read, the last two in ascending card id order): a card whose placeholder this transaction inserted gets "no state" and `introduced_on = today`, any other card keeps its row state and its `introduced_on`; refuse ids that are not cards of the session's deck. Leave the known flag as it is: know sets it, hard does not clear it.
- [ ] 3.3 Service tests: know and hard answers move the schedule, a repeated session on the same day follows decision 2, a foreign card id is refused and changes nothing, the known flag and the deck progress percent behave as before, a hard answer on a known card leaves it known, a new card's first answer goes to box 1 and counts as introduced today, the first answer of a card taken over from `known_cards` goes from box 2 to box 3 and leaves `introduced_on` empty.
- [ ] 3.4 A concurrency test on PostgreSQL: two sessions answer the same cards at once (one know, one hard), in opposite orders of card ids, with the clock of one set to another day so that the counter rows do not queue them; both answers apply, one after the other, nobody deadlocks, and the final state is one of the two orders. Without the `FOR UPDATE` read the test must fail (check once by removing it).
- [ ] 3.5 Delete the schedule rows of a deck when its progress is reset (`resetDeckProgress`), in the same transaction; test that the cards are new again.

## 4. Due session

- [ ] 4.1 A session builder for the due session: due cards in order, capped by `app.practice.max-due-per-session` (default 50), then new cards up to `app.practice.new-cards-per-day` (default 10) minus the cards introduced today, in the listed order without shuffle or cut.
- [ ] 4.2 Add the "Practice due cards" button to the deck screen next to "Practice" and the same item to the actions menu used on a narrow screen, `NavigationHelper.navigateToDuePractice` and the `mode=due` query parameter read in `PracticeView.setParameter`: with it the due session starts and the default session does not; without it, or with another value, practice starts as today. When there is nothing to practice, show the message and a way back to the deck in the state of the congratulation panel instead of the practice panels; skip the "all cards known" congratulation inside a due session.
- [ ] 4.3 Add the texts of the action and the message in English, Russian and Spanish.
- [ ] 4.4 Tests: a small pure method that chooses the mode from the query parameter (`due`, nothing, another value); the builder: due before new, the order is kept, the cap, the daily limit, the limit counted per deck, due cards do not use up the limit, a deck with all cards known still offers due cards, nothing due gives no session. The screen itself has no browser test, so the acceptance step is a run of the application: a deck of known cards with some due opens the due session from the deck screen without the congratulation, a mixed deck starts no ordinary session first, a deck with nothing due shows the message and no practice panels (also after a reload of the address), and on a narrow screen the session starts from the actions menu.

## 5. Finish

- [ ] 5.1 `spotlessCheck codeQuality test integrationTest` pass and the model and service coverage gate holds.
- [ ] 5.2 Describe the feature and the action in the README (English and Russian) in two sentences each.
- [ ] 5.3 Archive this change: move the spec of the capability to `openspec/specs/`.
