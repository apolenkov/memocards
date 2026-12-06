## Context

The practice screen has two answers: know and hard. A session records counters per deck and day (`deck_daily_stats`) and the ids of the cards marked known (`known_cards`, one row per deck and card). Nothing records when a card was seen or when it should be seen again. A deck belongs to one user, and ownership is checked by `DeckAccessGuard`.

## Goals / Non-Goals

**Goals**

- One pure, deterministic scheduler that is easy to test exhaustively.
- The schedule survives restarts and moves with every recorded answer.
- No change for a user who never picks the new filter, except that the schedule is kept in the background.

**Non-Goals**

- Adaptive ease (SM-2): it needs four grades; the screen has two. The scheduler takes a grade type, so adding grades later changes one class.
- A per-user time zone: the application has none; dates use the server zone, as every timestamp in the code does.
- A settings page for the daily limit: a configuration property is enough for now.

## Decisions

### 1. A ladder of boxes with fixed intervals

State of a card: a box from 0 to 7. Box 0 means "learning": due today. Boxes 1 to 7 wait 1, 3, 7, 14, 30, 60 and 120 days.

| Answer | Next box | Due date |
|---|---|---|
| know, card has no schedule | 1 | today + 1 day |
| know, in box b < 7 | b + 1 | today + interval of the new box |
| know, in box 7 | 7 | today + 120 days |
| hard, any state | 0 | today |

A hard answer from box 1 or higher counts as a lapse. The intervals are constants in one place and can be changed without a migration.

Alternative considered: SM-2 with an ease factor per card. Rejected for now: with two buttons the ease would only ever move one way, which is a ladder with extra state. Alternative considered: only a "next review" date computed from the box at read time. Rejected: a date column is what the due query filters and indexes on.

### 2. A card is promoted once a day

If a card in box 1 or higher was already reviewed today and the answer is know, the state does not change: a second know on the same day neither promotes the card nor moves its due date. A hard answer always applies, so a wrong second answer is never lost. A know answer for a card in box 0 always applies: that is how a card that was hard earlier today leaves learning, and it goes to box 1. This keeps a long session that shows a card twice from jumping boxes, and keeps a double submit harmless.

### 3. Due means due date up to today

A card is due when a schedule exists and `due_date <= today`. Due cards are ordered by due date, then by box (lower first), then by id, so that the oldest and the weakest come first and the order is stable.

### 4. New cards are limited per day

A new card is a card of the deck without a schedule row. A session of the "due" filter adds new cards in id order after the due ones, up to `app.practice.new-cards-per-day` (default 10) minus the cards of this deck that were first seen today (`first_reviewed_on = today`). Cards that are due do not count against the limit.

### 5. Data model

```
card_schedules
  card_id          BIGINT PRIMARY KEY  -> cards(id) ON DELETE CASCADE
  deck_id          BIGINT NOT NULL     -> decks(id) ON DELETE CASCADE
  box              SMALLINT NOT NULL   CHECK (box BETWEEN 0 AND 7)
  due_date         DATE NOT NULL
  lapses           INT NOT NULL DEFAULT 0
  reviews          INT NOT NULL DEFAULT 0
  first_reviewed_on DATE NOT NULL
  last_reviewed_on  DATE NOT NULL
  INDEX (deck_id, due_date)
```

One row per card is enough because a deck, and so its cards, belongs to one user. All SQL is explicit in a `CardScheduleSqlQueries` class and a JDBC adapter, as for the other tables. A save is one `INSERT ... ON CONFLICT (card_id) DO UPDATE`, so two answers for one card at once cannot create two rows.

### 6. Relation to the known flag

The flag keeps its rules: know sets it, hard clears it, filters and the deck progress percent read it. The schedule is written next to it, not instead of it. The migration schedules every card of `known_cards` in box 2 with a due date of today plus 3 to 7 days (3 + card id modulo 5), so a user with many known cards does not see them all on one day.

### 7. Where answers are recorded

`SessionStatsDto` already carries the ids of the cards marked known at the end of a session. It gets the ids of the cards marked hard as well, and `StatsService.recordSession` applies the scheduler to each card in one transaction. The ids are checked against the deck of the session, so a forged id of a foreign card is refused.

### 8. Rollout and rollback

Migration V12 only adds. The previous release does not read the table, so redeploying it is a complete rollback; the rows stay and are used again by the next release. Cards deleted with their deck take their schedule with them (`ON DELETE CASCADE`).

## Risks / Trade-offs

- **Two buttons lose information.** A card the user found easy and one that was only just remembered get the same step. The ladder is gentle at the start (1, 3, 7 days) to make up for it. Adding grades later is a change of the scheduler only.
- **Server date, not user date.** Near midnight a user in another zone may see a card a few hours early or late. Accepted; there is no user zone to use.
- **Backfill guesses.** A card in `known_cards` has no review history. Box 2 is a guess; it errs on the side of seeing the card again soon.
- **No browser tests.** The practice screen is not covered by browser tests; the behaviour is tested at the scheduler, repository and service level, and the screen change is limited to one more filter entry and its texts.

## Migration Plan

1. Merge the migration and the code together; the table is empty of rows for non-known cards, which are "new".
2. After deploy, `known_cards` rows have a schedule within 7 days.
3. Rollback: redeploy the previous release; do not drop the table.
