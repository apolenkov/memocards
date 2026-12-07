# spaced-repetition Specification

## Purpose

Bring each card back just before it would be forgotten: a ladder of eight boxes with growing intervals, a schedule row per answered card, and a due session that offers the cards that are due and a limited number of new cards a day.

## Requirements

### Requirement: An answer moves a card along the ladder

The system SHALL keep for each answered card a box from 0 to 7 and a due date, and SHALL move them by the answer: know moves the card one box up (a card without a schedule goes to box 1; box 7 stays) and sets the due date to the review date plus the interval of the new box (1, 3, 7, 14, 30, 60 and 120 days for boxes 1 to 7); hard moves the card to box 0 and sets the due date to the review date.

#### Scenario: A new card answered know

- **WHEN** a card without a schedule is answered know on a given day
- **THEN** the card is in box 1 and is due the next day

#### Scenario: A card in the middle of the ladder answered know

- **WHEN** a card in box 3 is answered know on a given day
- **THEN** the card is in box 4 and is due 14 days later

#### Scenario: A card in the top box answered know

- **WHEN** a card in box 7 is answered know
- **THEN** the card stays in box 7 and is due 120 days later

#### Scenario: A card answered hard

- **WHEN** a card in any box is answered hard on a given day
- **THEN** the card is in box 0 and is due that day

#### Scenario: A lapse is counted

- **WHEN** a card in box 1 or higher is answered hard
- **THEN** its lapse count grows by one; a card in box 0 or without a schedule does not count a lapse

### Requirement: A card is promoted once a day

The system SHALL NOT promote a card in box 1 or higher, or change its due date, for a know answer given on the day the card was already reviewed (its last review date is that day); a hard answer SHALL always apply, and a know answer for a card in box 0 SHALL always apply.

#### Scenario: Know twice on one day

- **WHEN** a card is answered know twice on the same day
- **THEN** its box and due date are those of the first answer

#### Scenario: Hard after know on one day

- **WHEN** a card is answered know and later the same day hard
- **THEN** the card is in box 0 and is due that day

#### Scenario: Know after hard on one day

- **WHEN** a card is answered hard and later the same day know
- **THEN** the card is in box 1 and is due the next day

### Requirement: The deck screen offers the due session

The system SHALL offer, on the deck screen next to "Practice" (and in the actions menu that stands in for the buttons on a narrow screen), a button "Practice due cards" that opens the practice screen in due mode (the query parameter `mode=due`).

#### Scenario: A narrow screen

- **WHEN** the deck screen is shown on a screen narrower than the width at which the buttons are hidden
- **THEN** the actions menu has the item "Practice due cards" and it opens the due session

### Requirement: A due session lists due cards first

In due mode the session SHALL list the cards of the deck that have a schedule with a due date up to today, ordered by due date, then by box (lower first), then by card id, at most `app.practice.max-due-per-session` of them (50 by default), followed by new cards. The deck of a card SHALL be the deck in which the card is now.

#### Scenario: Due cards in order

- **WHEN** a deck has cards due on three different dates
- **THEN** the session lists them from the oldest due date to the newest

#### Scenario: A card not yet due is not listed

- **WHEN** a card has a due date after today
- **THEN** the session does not list it

#### Scenario: More cards are due than the cap

- **WHEN** 70 cards are due and the cap is 50
- **THEN** the session lists the 50 with the oldest due dates and the other 20 stay due

#### Scenario: A moved card

- **WHEN** a due card is moved to another deck of the same user
- **THEN** it is listed in the due session of the new deck and not of the old one

### Requirement: A due session is not the ordinary practice

The system SHALL start in due mode only the due session and no ordinary session, and SHALL start the ordinary session when the practice screen is opened without that mode or with another value. It SHALL keep the order of a due session as listed, SHALL NOT shuffle it or cut it to the default session size, and SHALL start it for a deck in which every card is marked known.

#### Scenario: A deck in which every card is known

- **WHEN** every card of a deck is marked known, some are due, and the user presses "Practice due cards" on the deck screen
- **THEN** the due session lists the due cards and the congratulation for a fully known deck is not shown on the way in or during the session

#### Scenario: A mixed deck

- **WHEN** the user opens the practice screen in due mode for a deck with known and unknown cards
- **THEN** only the due session starts; no ordinary session is started and dropped

#### Scenario: Opened without the mode

- **WHEN** the practice screen is opened with no mode, or with an unknown one
- **THEN** the ordinary session starts as before

#### Scenario: The order is kept

- **WHEN** a due session with more cards than the default session size starts
- **THEN** all its cards are shown in the listed order

### Requirement: Nothing to practice is said, not shown as an empty card

When nothing is due and no new card is allowed, the practice screen in due mode SHALL show a message and a way back to the deck in place of the practice panels, and SHALL start no session.

#### Scenario: Nothing to practice

- **WHEN** no card is due and no new card is allowed, including when the address of the due mode is reloaded
- **THEN** the practice screen shows a message and a way back to the deck, no practice panel is shown and no session starts

### Requirement: New cards are limited per day

The system SHALL add to the due session only as many new cards (cards of the deck without a schedule), in card id order, as the daily limit allows after the cards of that deck that got their first answer today are subtracted; the limit is the property `app.practice.new-cards-per-day`, 10 by default. Due cards SHALL NOT count against the limit, and cards taken over from the known list SHALL NOT count as answered today.

#### Scenario: The limit is reached

- **WHEN** ten new cards of a deck were answered today and the limit is ten
- **THEN** the session lists no new card of that deck

#### Scenario: The limit is per deck

- **WHEN** the limit is reached in one deck
- **THEN** another deck of the same user still lists new cards

#### Scenario: Due cards do not use up the limit

- **WHEN** a deck has 30 due cards and 40 new cards and the limit is ten
- **THEN** the session lists the due cards and ten new cards

#### Scenario: A new card's first answer counts

- **WHEN** a card without a schedule is answered for the first time
- **THEN** it counts as introduced on that day for the limit of its deck

#### Scenario: The first answer of a taken-over card does not count

- **WHEN** a card taken over from the known list is answered know for the first time
- **THEN** it moves from box 2 to box 3 and the count of cards introduced that day does not change

### Requirement: Answers are recorded with the session

The system SHALL apply the answers of a practice session to the schedule when the session is recorded, in the same transaction as the session counters, and SHALL refuse an answer for a card that does not belong to the deck of the session. A session that the user leaves before it ends SHALL record nothing, as today.

#### Scenario: Answers of a session

- **WHEN** a session is recorded with some cards known and some hard
- **THEN** each card has the schedule that its answer gives

#### Scenario: A foreign card

- **WHEN** a recorded session names a card of another deck
- **THEN** the session is refused and no schedule changes

#### Scenario: A session left early

- **WHEN** the user leaves a session in the middle
- **THEN** no answer of that session is recorded and its cards keep their schedule

### Requirement: Answers for one card are applied one after another

The system SHALL apply answers that reach the same card at the same time one after another, each to the state that the previous one left, so that no answer is lost.

#### Scenario: Two sessions answer one card

- **WHEN** two sessions record an answer for the same card at the same moment, one know and one hard
- **THEN** both answers are applied in some order and the card is in the state that this order gives

### Requirement: Known cards are brought into the schedule

The system SHALL, when it is first upgraded to this feature, give every card in the known list a schedule in box 2 with a due date of 3 to 7 days after the upgrade day (3 plus card id modulo 5), with no recorded review, and SHALL NOT create a schedule for any other card. The deck of a card SHALL be read from the card, and a card that appears in the known list for more than one deck SHALL get one schedule.

#### Scenario: Upgrade

- **WHEN** the database is migrated with some cards in the known list
- **THEN** those cards have box 2 and a due date between 3 and 7 days ahead, and cards outside the list have no schedule

#### Scenario: A card in the known list of two decks

- **WHEN** a card that was moved between decks has known-list rows for both decks
- **THEN** it has exactly one schedule

### Requirement: The known flag keeps its meaning

The system SHALL keep setting the known flag on know, SHALL NOT clear it on hard, and SHALL keep the known and unknown filters and the deck progress percent computed from the flag only; the schedule SHALL NOT change the flag.

#### Scenario: Progress is unchanged

- **WHEN** a deck is practiced with a due session
- **THEN** the deck progress percent equals the share of cards with the known flag, as before

#### Scenario: Hard on a known card

- **WHEN** a card marked known is answered hard in a due session
- **THEN** it is in box 0, due today, and still marked known

### Requirement: The flag and the schedule are separate for manual changes

The system SHALL NOT create a schedule when the user marks a card known by hand, and SHALL NOT delete one when the user unmarks it. Resetting the progress of a deck SHALL delete the schedule of every card of the deck.

#### Scenario: A card marked by hand

- **WHEN** a card without a schedule is marked known on the deck screen
- **THEN** it still has no schedule and a due session offers it as a new card

#### Scenario: Reset of progress

- **WHEN** the progress of a deck is reset
- **THEN** no card of the deck has a schedule and all its cards are new
