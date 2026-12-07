## Context

The practice screen has two answers: know and hard. A session records counters per deck and day (`deck_daily_stats`) and the ids of the cards marked known (`known_cards`, one row per deck and card). Nothing records when a card was seen or when it should be seen again. A deck belongs to one user, and ownership is checked by `DeckAccessGuard`.

Today a practice session is built from the cards that are not marked known (`PracticeView.startDefaultPractice`), shuffled and cut to a default count of 10. A deck whose cards are all known shows a congratulation and no session. The practice screen has no start state: `PracticeView.setParameter` starts the default session at once, and for a deck of known cards it switches to the congratulation state, which hides the practice panels. The filters of the deck screen (`deck.filter.*`) belong to the card list, not to practice. So a due session cannot be one more filter entry, and a button inside the practice screen would be hidden exactly for the decks that need it. It needs a start path of its own, taken before the practice screen starts anything.

## Goals / Non-Goals

**Goals**

- One pure, deterministic scheduler that is easy to test exhaustively.
- The schedule survives restarts and moves with every recorded answer.
- No change for a user who never starts a due session, except that the schedule is kept in the background.

**Non-Goals**

- Adaptive ease (SM-2): it needs four grades; the screen has two. The scheduler takes a grade type, so adding grades later changes one class.
- A per-user time zone: the application has none; dates use the server zone, as every timestamp in the code does.
- A settings page for the limits: configuration properties are enough for now.
- Recording the answers of a session that the user leaves in the middle: today such a session records nothing (`PracticeView.handleBackToDeck`), and it stays so; the cards stay due.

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

A card was reviewed today when `last_reviewed_on` is today. If a card in box 1 or higher was reviewed today and the answer is know, the state does not change: a second know on the same day neither promotes the card nor moves its due date. A hard answer always applies, so a wrong second answer is never lost. A know answer for a card in box 0 always applies: that is how a card that was hard earlier today leaves learning, and it goes to box 1. This keeps a long session that shows a card twice from jumping boxes, and keeps a double submit harmless.

### 3. Due means due date up to today

A card is due when a schedule exists and `due_date <= today`. Due cards are ordered by due date, then by box (lower first), then by id, so that the oldest and the weakest come first and the order is stable. The deck of a card is always read from `cards`, so a card moved to another deck is due in its new deck.

### 4. A due session is a start path of its own

The deck screen (`DeckView`) gets a second button, "Practice due cards", next to "Practice", and a second item in the actions menu that stands in for the buttons on a narrow screen (`createDeckActionsMenu`; the button row is hidden below 768 px). Both open the practice route of the deck with the query parameter `mode=due` (`NavigationHelper.navigateToDuePractice`). `PracticeView.setParameter` reads the parameter and, with `mode=due`, starts the due session instead of the default one; with no parameter or any other value it starts the default session as today. So no ordinary session is begun and thrown away, and a deck whose cards are all known never enters the congratulation state on the way in. The deck list card keeps its single "Practice" button. The due session does not use the not-known filter, the shuffle or the default count:

- The session lists the due cards of the deck in the order of decision 3, at most `app.practice.max-due-per-session` of them (default 50); the rest stay due for the next session.
- Then it adds new cards in card id order. A new card is a card of the deck without a schedule row. The number of new cards is `app.practice.new-cards-per-day` (default 10) minus the cards of this deck that got their first answer today (`introduced_on = today`). Cards that are due do not count against the limit.
- The order is kept as listed: no shuffle, no cut to the default count.
- It works for a deck whose cards are all marked known. The "all cards known" congratulation, which also fires on a progress event of such a deck (`PracticeView` calls `showAllKnownDialogAndRedirect` from there), is skipped in a due session.
- With nothing due and no new card allowed, the practice screen in due mode shows a message in place of the practice panels, with a way back to the deck: it reuses the state of the congratulation panel (which hides the practice panels) with the text of this case, so a reload or a bookmark of `?mode=due` never shows an empty card with a dead "Show answer" button.

### 5. Data model

```
card_schedules
  card_id          BIGINT PRIMARY KEY  -> cards(id) ON DELETE CASCADE
  box              SMALLINT NOT NULL   CHECK (box BETWEEN 0 AND 7)
  due_date         DATE NOT NULL
  lapses           INT NOT NULL DEFAULT 0
  reviews          INT NOT NULL DEFAULT 0
  introduced_on    DATE NULL           day a new card got its first answer; null for cards taken over from known_cards
  last_reviewed_on DATE NULL           day of the last answer; null until the first answer
  INDEX (due_date)
```

There is no deck column: the deck of a card is read from `cards`, so a schedule cannot point at a stale deck. One row per card is enough because a deck, and so its cards, belongs to one user. All SQL is explicit in a `CardScheduleSqlQueries` class and a JDBC adapter, as for the other tables. A card without a row is a new card.

### 6. Relation to the known flag

The scheduler never changes the known flag. The flag keeps its rules: a know answer in a session sets it, as `StatsJdbcAdapter.appendSession` does today; a hard answer does not clear it, as today; the user marks and unmarks it on the deck screen. Filters and the deck progress percent read the flag only. The schedule is written next to it, not instead of it.

- A card marked known by hand has no schedule and is offered as a new card in a due session. A card unmarked by hand keeps its schedule.
- Resetting the progress of a deck also deletes the schedule rows of the cards of that deck, so the whole deck is new again.
- A card that lapses (hard) while marked known stays marked known: the progress percent does not drop, and the card comes back through the schedule, not through the "failed cards" round, which looks at cards that are not known.

The migration schedules every card of `known_cards` in box 2 with a due date of today plus 3 to 7 days (3 + card id modulo 5), so a user with many known cards does not see them all on one day. The deck of a card comes from `cards`; a card that has a row in `known_cards` for more than one deck (it was moved) gets one schedule (`ON CONFLICT (card_id) DO NOTHING`). Rows taken over this way have `reviews = 0`, `lapses = 0`, `introduced_on = NULL` and `last_reviewed_on = NULL`: nobody has answered them yet, and they do not use up the new-card limit of the upgrade day.

### 7. Where answers are recorded

`SessionStatsDto` already carries the ids of the cards marked known at the end of a session. It gets the ids of the cards marked hard as well, and `StatsService.recordSession` applies the scheduler to each card in one transaction. The ids are checked against the deck of the session, so a forged id of a foreign card is refused.

Two sessions can answer one card at the same time (two browser tabs). The steps of the transaction have a fixed order: the session counters as today (the upsert of `deck_daily_stats` already queues two sessions of one deck and day), then the placeholder inserts, then the read `FOR UPDATE`, then the updates. Both the inserts and the read go in ascending card id order, so two transactions that share new cards wait for each other in the same order and cannot deadlock. The queue of the counters does not cover two sessions of different days (one that crosses midnight) or of different decks (a moved card), so the card locks are still needed. For the same reason the insert of the known cards, which on master is `INSERT ... WHERE NOT EXISTS` and fails on the unique constraint when two such sessions mark one card, becomes `ON CONFLICT (deck_id, card_id) DO NOTHING` in ascending card id order; otherwise the second session would roll back with its schedule. The date of the session comes from the `Clock` bean with the server zone, so that a test can set it. The placeholder insert is the first step of the schedule part: it inserts a placeholder row (box 0, due today, no lapses or reviews, both dates empty) for each card of the session that has none, with `ON CONFLICT (card_id) DO NOTHING ... RETURNING card_id`. The ids it returns are the cards this transaction made new rows for; only for those the scheduler gets "no state" (know goes to box 1) and `introduced_on` is set to today. Then it reads the rows of all the session's cards `FOR UPDATE` in ascending card id order (a fixed order avoids deadlocks), computes the next state and updates the rows; the placeholder is never committed as it is. If another transaction inserted the row first, the insert waits for that transaction to end and returns nothing, and the row that is read afterwards is the committed state that the other transaction left, so the second answer is applied to it and no answer is lost. A card taken over from `known_cards` has a row without `introduced_on`, is not returned by the insert, and keeps `introduced_on` empty after its first answer, so it never uses up the new-card limit.

### 8. Rollout and rollback

The migration only adds; it takes the next free version number (V12 if the open changes for case-insensitive emails and for the issue time of reset tokens are merged first, and the order is checked when this change is implemented). The previous release does not read the table and does not fail on it, so redeploying it is a rollback that needs no database step; the rows stay and are used again by the next release (see the rollback gap in the risks). Cards deleted with their deck take their schedule with them (`ON DELETE CASCADE` through `cards`).

## Risks / Trade-offs

- **Two buttons lose information.** A card the user found easy and one that was only just remembered get the same step. The ladder is gentle at the start (1, 3, 7 days) to make up for it. Adding grades later is a change of the scheduler only.
- **Server date, not user date.** Near midnight a user in another zone may see a card a few hours early or late. Accepted; there is no user zone to use.
- **Backfill guesses.** A card in `known_cards` has no review history. Box 2 is a guess; it errs on the side of seeing the card again soon.
- **Rollback gap.** While the previous release runs it does not touch the schedule. Cards marked known then get no schedule row, because the backfill runs once, and are offered as new cards after the next release. A deck whose progress is reset then keeps its schedule rows, because the previous reset deletes only `known_cards` and `deck_daily_stats`; after the next release its cards come back by the old dates instead of being new. Accepted, because a rollback is rare and the cost is a few extra looks at cards; a cleanup step would need a marker for resets that the previous release does not write.
- **A lapsed known card stays known.** See decision 6. The alternative, clearing the flag on hard, would change the progress percent and the "failed cards" round for everyone; it can be a separate change.
- **Lost answers on early exit.** A session that is left in the middle records nothing, so its answers are lost and the cards stay due. This is how practice works today.
- **No browser tests.** The practice screen is not covered by browser tests; the behaviour is tested at the scheduler, repository and service level, and the screen change is limited to one button, the mode parameter, the session builder behind it and the texts; the acceptance step in the tasks is a run of the application.

## Migration Plan

1. Merge the migration and the code together; cards without a row are "new".
2. After deploy, every card of `known_cards` has a schedule that falls due within 7 days.
3. Rollback: redeploy the previous release; do not drop the table.
