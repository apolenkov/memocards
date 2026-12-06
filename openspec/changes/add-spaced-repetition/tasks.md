## 1. Scheduler

- [ ] 1.1 Add the `Grade` type (know, hard), the `CardSchedule` value (box, due date, lapses, reviews, first and last review) and the interval table in one domain package.
- [ ] 1.2 Add `SpacedRepetitionScheduler`: a pure function from a state (or none) and a grade and a date to the next state.
- [ ] 1.3 Unit tests: every row of the transition table, the top box, a lapse from each box, a second know on the same day, a hard after a know on the same day, a know after a hard on the same day, and a seeded random walk of 10000 answers that never leaves boxes 0 to 7 and never gives a due date before the review date.

## 2. Storage

- [ ] 2.1 Migration V12: `card_schedules`, its index, and the backfill from `known_cards` (box 2, due today + 3 + card id modulo 5, no row for other cards).
- [ ] 2.2 `CardScheduleRepository` port, `CardScheduleSqlQueries` and a JDBC adapter: save by upsert, find by card ids, find due cards of a deck up to a date in the order of decision 3, count the cards first seen on a date.
- [ ] 2.3 Integration tests on PostgreSQL: the upsert keeps one row, the due query orders and filters, a deleted card or deck leaves no row, a foreign deck's rows are never returned.
- [ ] 2.4 Migration test: run V12 on data written before it, check the box, the due-date spread and that cards outside `known_cards` have no row.

## 3. Recording answers

- [ ] 3.1 Add the ids of the cards marked hard to `SessionStatsDto` and its builder, and fill them in the practice session.
- [ ] 3.2 Apply the scheduler in `StatsService.recordSession` in the same transaction as the counters; refuse ids that are not cards of the session's deck.
- [ ] 3.3 Service tests: know and hard answers move the schedule, a repeated session on the same day follows decision 2, a foreign card id is refused, the known flag and the deck progress percent behave as before.

## 4. Practice filter

- [ ] 4.1 Add the "due" filter option: due cards first, then new cards up to `app.practice.new-cards-per-day` (default 10) minus the cards first seen today.
- [ ] 4.2 Add the option and its texts to the practice settings in English, Russian and Spanish.
- [ ] 4.3 Tests for the selection: due before new, the daily limit, the limit counted per deck, an empty result when nothing is due.

## 5. Finish

- [ ] 5.1 `spotlessCheck codeQuality test integrationTest` pass and the model and service coverage gate holds.
- [ ] 5.2 Describe the feature and the filter in the README (English and Russian) in two sentences each.
- [ ] 5.3 Archive this change: move the spec of the capability to `openspec/specs/`.
