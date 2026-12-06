## ADDED Requirements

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

The system SHALL NOT promote a card in box 1 or higher, or change its due date, for a know answer given on the day the card was already reviewed; a hard answer SHALL always apply, and a know answer for a card in box 0 SHALL always apply.

#### Scenario: Know twice on one day

- **WHEN** a card is answered know twice on the same day
- **THEN** its box and due date are those of the first answer

#### Scenario: Hard after know on one day

- **WHEN** a card is answered know and later the same day hard
- **THEN** the card is in box 0 and is due that day

#### Scenario: Know after hard on one day

- **WHEN** a card is answered hard and later the same day know
- **THEN** the card is in box 1 and is due the next day

### Requirement: The due filter lists due cards first

The system SHALL offer a practice filter "due" that lists the cards of the deck that have a schedule with a due date up to today, ordered by due date, then by box (lower first), then by card id, followed by new cards.

#### Scenario: Due cards in order

- **WHEN** a deck has cards due on three different dates
- **THEN** the filter lists them from the oldest due date to the newest

#### Scenario: A card not yet due is not listed

- **WHEN** a card has a due date after today
- **THEN** the filter does not list it

### Requirement: New cards are limited per day

The system SHALL add to the due filter only as many new cards (cards of the deck without a schedule), in card id order, as the daily limit allows after the cards of that deck first answered today are subtracted; the limit is the property `app.practice.new-cards-per-day`, 10 by default. Due cards SHALL NOT count against the limit.

#### Scenario: The limit is reached

- **WHEN** ten new cards of a deck were answered today and the limit is ten
- **THEN** the filter lists no new card of that deck

#### Scenario: The limit is per deck

- **WHEN** the limit is reached in one deck
- **THEN** another deck of the same user still lists new cards

### Requirement: Answers are recorded with the session

The system SHALL apply the answers of a practice session to the schedule when the session is recorded, in the same transaction as the session counters, and SHALL refuse an answer for a card that does not belong to the deck of the session.

#### Scenario: Answers of a session

- **WHEN** a session is recorded with some cards known and some hard
- **THEN** each card has the schedule that its answer gives

#### Scenario: A foreign card

- **WHEN** a recorded session names a card of another deck
- **THEN** the session is refused and no schedule changes

### Requirement: Known cards are brought into the schedule

The system SHALL, when it is first upgraded to this feature, give every card in the known list a schedule in box 2 with a due date of 3 to 7 days after the upgrade day (3 plus card id modulo 5), and SHALL NOT create a schedule for any other card.

#### Scenario: Upgrade

- **WHEN** the database is migrated with some cards in the known list
- **THEN** those cards have box 2 and a due date between 3 and 7 days ahead, and cards outside the list have no schedule

### Requirement: The known flag keeps its meaning

The system SHALL keep setting the known flag on know and clearing it on hard, and SHALL keep the known and unknown filters and the deck progress percent computed from the flag only.

#### Scenario: Progress is unchanged

- **WHEN** a deck is practiced with the due filter
- **THEN** the deck progress percent equals the share of cards with the known flag, as before
