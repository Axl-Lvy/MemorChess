# Training & scheduling

Training works like Anki with a chess board. The app shows a position, and the player must play one of the moves to remember stored for it. A correct answer pushes the next review of that position further out. A wrong answer brings it back soon, within the same session. This page explains what one flashcard is, how its next review is computed, and how the app picks the next card.

## One card per position

A flashcard is a position, not a line and not a single move. The question is "what do you play here?", and any move to remember stored for the position is a correct answer.

- A card per line would review a shared position once in every line that passes through it. It would also re-drill a whole line when only one move is weak.
- A card per move would turn a position with two replies to remember into two separate questions.

A position is trainable when it has at least one live outgoing move to remember. The node row stores this as `hasMoveToRemember`, and every training query filters on it. A position with no move to remember stored never becomes a card. Saving a line marks the trained side's moves to remember and the opponent's replies to counter, so in practice the cards are the positions where the trained side is to move. See [Position graph](position-graph.md) for how moves are marked.

The card's review state lives on the node itself, in [`CardState`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/scheduling/CardState.kt): due date, first and last review, stability, difficulty, repetition and lapse counts, phase, and learning step. The algorithm owns `stability`, `difficulty`, `reps`, `lapses` and `step`. The training queries and the daily caps also read `dueDate`, `phase`, `firstReview` and `lastReview`. Because the state is on the node, a transposed position has one review history whatever line reached it.

## Card phases

[`CardPhase`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/scheduling/CardPhase.kt) follows the FSRS state machine.

```mermaid
stateDiagram-v2
    [*] --> NEW
    NEW --> LEARNING : first review
    NEW --> REVIEW : EASY, or steps off
    LEARNING --> LEARNING : next sub-day step
    LEARNING --> REVIEW : graduates
    REVIEW --> REVIEW : recalled, or forgotten with steps off
    REVIEW --> RELEARNING : forgotten
    RELEARNING --> RELEARNING : next sub-day step
    RELEARNING --> REVIEW : graduates again
```

`LEARNING` and `RELEARNING` cards are "in session". Their steps are minutes long, so they come back before the session ends. When learning steps are off, no card enters these two phases.

## Computing the next review

[`SchedulingAlgorithm`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/scheduling/SchedulingAlgorithm.kt) is a narrow interface with three functions:

- `initial(now)` gives the state of a new card.
- `schedule(previous, grade, now)` gives the next `CardState` after a review.
- `retrievability(card, now)` gives the probability that the player still remembers the card.

The training code depends only on this interface, so the memory model can change without touching session logic. The player cannot choose the algorithm. The app always uses [`Fsrs6SchedulingAlgorithm`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/scheduling/Fsrs6SchedulingAlgorithm.kt), a port of FSRS version 6 from ts-fsrs. FSRS models each card's memory with a stability (in days) and a difficulty, and picks the next interval so that the chance of recall at that time equals a target retention.

| Parameter | Default |
|---|---|
| Target retention | 0.9 |
| Maximum interval | 36500 days |
| Learning steps | 1 minute, 10 minutes |
| Relearning steps | 10 minutes |
| Learning steps enabled | Yes (setting `schedulingShortTermEnabled`) |
| Interval fuzz enabled | No (setting `schedulingFuzzEnabled`) |

When learning steps are off, every review goes straight to a day-based `REVIEW` interval. Fuzz spreads intervals a little at random, so that cards learned on the same day do not all come due on the same later day.

FSRS has four grades ([`ReviewGrade`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/scheduling/ReviewGrade.kt)), but training uses only two. [`SingleMoveTrainer`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/interactions/SingleMoveTrainer.kt) grades a correct first answer `GOOD`. A wrong move, a hint or a reveal grades the card `AGAIN`. A card is graded once per showing: after a failure, later attempts on the same showing do not grade it again.

## Picking the next card

[`TrainingScheduler`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/TrainingScheduler.kt) chooses the next card. It never loads the graph into memory. Each tier is one database query that returns one card. On Room, the queries filter on the node indexes. The learning tiers read in index order, but the review and new-card tiers still sort every due row by depth. On IndexedDB, the review and new-card queries read every due row of the phase and pick the minimum in Kotlin. Every new card counts as due, so this cost grows with the number of new cards.

`nextDue` tries four tiers in order:

1. A learning or relearning card that is due now. One last reviewed today ignores the daily caps. One last reviewed on an earlier day is served only while the total cap has room (see [Daily caps](#daily-caps)).
2. A review card due before the end of the day, overdue cards included, shallowest position first. Room has no tie-break between equal depths. IndexedDB takes the earliest `dueDate`, so the two backends can pick different cards.
3. A new card, shallowest position first, then oldest first.
4. A learning or relearning card that is due later, under the same cap rule as tier 1. This makes a card that was just failed come back in the same session.

After the player plays the answer, the board asks `nextAfter` first. It starts from the position after the player's move and looks at the opponent's replies from there. It takes the first eligible card among the positions those replies reach, in the order of the node's outgoing edges, with no ranking by depth or due date. This lets the session stay on the current line. A learning card counts as eligible even when it is not due yet, so a card failed minutes ago can come straight back on the line. `nextAfter` respects the caps: it returns nothing when the total cap is used up, so a card failed today then comes back through `nextDue` instead of on the line. It also returns nothing when that first eligible card is new and the new-card cap is used up, even if a later destination holds a review or learning card. When it returns nothing, the board falls back to `nextDue`.

```mermaid
flowchart TD
    answered["Card answered"] --> after(["nextAfter: caps allow and an<br/>eligible card on the current line?"])
    after -- yes --> s0["Show the card on the line"]
    after -- no --> t1(["1. Learning card due now, failed today<br/>or total cap left?"])
    t1 -- yes --> s1["Show it"]
    t1 -- no --> t2(["2. Total cap left and<br/>review card due today?"])
    t2 -- yes --> s2["Show the shallowest"]
    t2 -- no --> t3(["3. New and total caps left<br/>and new card available?"])
    t3 -- yes --> s3["Show the shallowest, oldest"]
    t3 -- no --> t4(["4. Learning card due later, failed today<br/>or total cap left?"])
    t4 -- yes --> s4["Show it"]
    t4 -- no --> done["Nothing left today"]
```

New cards come from the shallowest positions first because openings are learned from the first move outward. That is why `depth` must be correct. The node table has one composite index on `(hasMoveToRemember, phase, dueDate, depth, createdAt)` for the review and new-card tiers, and one on `(hasMoveToRemember, phase, dueDate)` for the learning tiers. See [Database schemas](database.md).

`pendingCount` and `dueCount`, which feed the counters on screen, repeat the cap arithmetic of `nextDue`. A change to the tiers or the caps must change both places. Both give the room in the total cap to carried-over learning cards first, then to reviews, then to new cards. `nextDue` differs for a carried-over card that is not due yet (tier 4): a review or new card takes the room before it. The counts cannot tell the two cases apart, so they can attribute the last slots to a different card than `nextDue` serves, but both stay within the total cap. `dueCount` leaves learning cards out of its total, but the room they take is already deducted.

### Daily caps

Two settings cap a day of training:

- `maxNewMovesPerDay` (default 10) limits how many positions get their first review. It counts cards whose `firstReview` falls on the day. `lastReview` cannot do this job, because learning steps review a card several times on one day.
- `maxTotalMovesPerDay` (default 100) limits all reviews, new and old together. It counts positions whose `lastReview` falls on the day, not reviews. A card reviewed three times in one day counts once. Reviewing it again the next day removes it from the earlier day's count.

A card in its learning steps (`LEARNING` or `RELEARNING`) follows one of two rules, by its `lastReview`:

- Last reviewed today: the card is already in `trainedToday`. It ignores both caps, as in Anki, so a card failed today comes back until the player answers it correctly.
- Last reviewed before today: the card was carried over, for example after training ahead and failing the cards, or after the player lowered `maxTotalMovesPerDay`. It is a new position for today. `nextDue` (tiers 1 and 4) serves it only while the total cap has room, and `pendingCount` counts it only up to that room. It becomes a card of today once reviewed, which uses one slot of the total cap. The new-card cap does not apply to it, since its `firstReview` is earlier.

The total cap therefore counts every different position trained in a day, carried-over learning cards included.

The player can also train ahead on a future day. The caps are computed for that future day's window, but a review stamps the real current time. The future day's counts therefore stay at zero, and training ahead has no effective cap. Every card reviewed ahead is carried over from the point of view of that future day, so the cards failed while training ahead are capped when their day comes. When a failed card leaves nothing to train while training ahead, the board goes back to one day ahead.

### Training one repertoire

Every query takes an optional repertoire id. With one, the queries only consider positions listed for that repertoire in the `NodeRepertoireTrainable` projection, which [`TrainableProjection`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/graph/TrainableProjection.kt) keeps in step with the tags. See [Trainable positions per repertoire](repertoires.md#trainable-positions-per-repertoire). The daily caps stay global across repertoires.

## Streaks

When a review is the position's first review of the day, `TrainingScheduler.grade` also records it in the streak tracker. It also records any review while the tracker has nothing for the day yet, so a position last reviewed on another device still counts towards the streak. The tracker stores one row per day through [`DailyActivityStore`](https://github.com/Axl-Lvy/MemorChess/blob/master/composeApp/src/commonMain/kotlin/proj/memorchess/axl/core/data/DailyActivityStore.kt). This data stays on the device and is not synced.

The day's first review also holds a `StreakMilestone` when the new streak length is 1, 2, or a Fibonacci number from 3 (3, 5, 8, 13, ...). The tracker emits it on the day's first correct answer: a grade other than `AGAIN`, or a correct retry of a failed card, which `SingleMoveTrainer` reports through `TrainingScheduler.recordCorrectAnswer`. A wrong move or a hint therefore never celebrates. The milestone is held in memory only, so an app restart drops it. The Training page shows a short pill for it, unless the "Celebrate streak milestones" setting is off or reduce motion is on.
