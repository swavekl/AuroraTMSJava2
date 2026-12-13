# Scheduling Screen Enhancements: Implementation Plan

**Status:** In progress; event/round day and time synchronization is implemented. Manual Assignments persistence and management is now the priority implementation phase; the optional Schedule adjustment dialog follows it.
**Requirements:** [Scheduling Improvements Specification](scheduling-improvements-spec.md)

## Goal

Deliver the Scheduling screen improvements in dependency order while preserving unrelated event assignments, match results, and existing scheduling behavior.

## Phase 1: Align event and round schedule configuration

The editor and schedule generation need a consistent source for the event's configured day and time.

- [x] Audit event-level Day/Start Time readers and writers, including Generation Information and event round configuration.
- [x] When a TD changes event-level Day or Start Time on Generation Information, synchronize the changed field to configured RR and SE rounds when saving.
- [x] Make the first configured round the source for Day and Start Time displayed on Generation Information; keep legacy event-level fields synchronized during transition.
- [ ] Document and implement the migration path for removing duplicate event-level fields and fallback behavior after all consumers use round configuration.

Audit notes: Generation Information is edited in `TournamentEventConfigComponent` and saved through `TournamentEventConfigService`. Event day/time are also read by event lists, registration displays, event-entry conflict policy, and legacy server paths. `TournamentEventConfigAdapter` currently uses the later of event-level and round-level day/time; keeping the event fields synchronized with the first configured round preserves those consumers during migration. Round edits in the event editor now update the displayed event-level values from the lowest-ordinal configured round.

## Phase 2: Tournament-wide Manual Assignments and persistence

Implement the separate tournament-wide **Manual Assignments** dialog shown in [the mockup](manual-assignments-mockup.html) and its persistence layer before the optional event schedule adjustment dialog.

- [x] Add a **Manual Assignments** action to the Scheduling toolbar and connect its searchable tournament-wide list.
- [x] Add RR group assignment create/edit/remove and include SE Show Courts in the same Add Assignment form using the actual configured round ordinal, division index, and `roundOf` stage.
- [x] Add a dedicated server-side assignment entity, repository, service, and tournament-scoped GET/PUT/DELETE API.
- [x] Add client assignment model and HTTP service for list, batch upsert, and delete.
- [x] Validate assignment scope, group/stage existence, tournament/event ownership, and table numbers.
- [x] After a persistence change, run targeted scheduling for affected event cards and affected days.

Persistence/API details and the two-pass scheduler contract are recorded in the manual assignment section below.

## Phase 3: Adjust Event Schedule dialog

Build the Scheduling screen entry point and save flow using [the dialog mockup](scheduling-event-adjustment-mockup.html).

- [ ] Add an **Adjust Event Schedule** action to Scheduling and list only events relevant to the selected schedule day.
- [ ] Implement event selection and the **Round Schedule** tab with each configured round's day and start time, plus RR tables per group.
- [ ] Populate round start times in 30-minute increments from 8:00 AM through 10:00 PM; support tournament days such as Saturday and Sunday.
- [ ] Implement saving the selected event's round configuration and rerunning the same targeted scheduling operation used by **Fix** (`onFixUnscheduledEvents` → `generateScheduleForMatchCards`) for the selected event's affected match cards.
- [ ] Keep all non-target event assignments fixed and reserve them when scheduling the selected event.
- [ ] Handle round day changes by updating the event's cards on the old and new days, invoking the targeted scheduling flow for both affected days, and refreshing both schedule views.
- [ ] Define and communicate configuration save state when scheduling leaves some cards unassigned.
- [ ] Return the complete affected-day MatchCard collection, including cards with null/empty table assignments, so the existing Scheduling UI detects them and opens its **Fix** popup.
- [ ] Reuse the existing targeted **Fix** flow for these cards; extend the popup trigger so it also appears when all returned cards are unassigned. Do not add a separate unscheduled-card report or move other events automatically.

## Phase 4: Scheduler integration for manual assignments and show courts

Integrate the persisted tournament-wide assignments from Phase 2 into full and targeted scheduling. The management dialog is implemented in Phase 2.

- [x] Add a **Manual Assignments** action to the Scheduling toolbar.
- [x] Use one Add Assignment form with a Phase selector: RR enables Group; SE enables the starting bracket stage (`roundOf`). Stage choices come from actual match cards and cover that stage through final placement matches.
- [x] Show all saved tournament assignments in one searchable list with Event, Round/Division, Group, Day, Start Time, Tables, and Edit/Remove actions.
- [x] Provide RR group assignment and SE show-court create/edit/remove flows.
- [x] Persist assignments independently using configured round ordinal/division and separate SE `roundOf` values.
- [x] Add client model/service and server API operations to load and save tournament-wide assignments.
- [x] Apply each saved assignment as a hard constraint in targeted scheduling; RR locks remain tied to group number after draw changes.
- [x] Apply saved manual assignments in targeted **Fix** and full **Clear and Generate**; manual events run in pass 1.
- [x] Apply each valid RR group lock before automatic group placement, check all requested tables atomically, then mark occupied; skip locked cards even when placement fails.
- [x] Keep boolean availability ownership clear: pass 1 places manual groups and marks their slots before pass 2.
- [x] Schedule Show Courts events in pass 1 in configured round/bracket order; constrain covered SE cards to the saved table pool before pass 2 begins.
- [x] Restrict covered SE match cards in the selected configured round/division by actual `roundOf` through final placement matches.
- [ ] Validate the full occupied interval, table count, table range, and collisions against all other event assignments before applying any change. In targeted Fix, preserve existing non-target cards and return a conflicting Show Courts card unassigned instead of overwriting them.
- [x] Keep locked groups at their requested day/time/tables. If blocked, return their cards without table assignments for the existing **Fix** popup; do not silently relocate the locked group or other events.
- [x] Integrate constraints into `MatchSchedulingService.generateScheduleForMatchCards(tournamentId, day, matchCardIds)` while continuing to reserve non-target event assignments.
- [x] Calculate locked-group duration from current match count and locked table count; failed locks stay unassigned and do not abort or fall back to automatic placement.
- [x] Constrain covered SE rounds through final placement to the saved show-court table list and leave cards unassigned if no allowed court fits.
- [x] Return complete MatchCard collections for affected days, including null/empty assignments; keep a persisted assignment when placement fails so the TD can inspect or edit the conflict.
- [x] On assignment edits/removal or RR lock day changes, invoke targeted scheduling for each affected old/new day and preserve non-target event assignments.
- [x] Removing an override returns the affected cards to configured round day/time and normal automatic scheduling.

### Scheduler order: current behavior and target behavior

**Current behavior**

1. Full **Clear and Generate** creates an empty availability matrix and walks configured round ordinals, assigning RR and SE matches as each event/division is visited. Manual assignments are not loaded or prioritized.
2. Targeted **Fix** creates an empty matrix, reserves existing assignments for non-target events, then walks the target events' configured rounds and reschedules their cards. Target-event cards are rescheduled together.
3. The matrix stores only free/occupied state. An RR table shortage currently throws `MatchSchedulingException`; an SE match with no available table is returned unassigned.

**Target behavior with manual assignments**

1. Initialize the day's matrix and load its events, cards, and manual assignments. For targeted Fix, identify target events from the requested card IDs and reserve the existing assignments of all non-target events first.
2. Split events into two passes: pass 1 includes every event with any RR group lock or Show Courts assignment; pass 2 includes events with no manual assignments.
3. Create an in-memory `firstPassMatchCardIds` set. Before automatic placement, resolve each pass 1 RR lock by `(event, round, division, group)`. Calculate duration from current group matches and locked table count. Check the full interval on every exact table; if valid, assign the MatchCards and mark all slots occupied atomically. If invalid, leave the cards unassigned and reserve nothing. Add the lock's card IDs to the set whether placement succeeds or fails.
4. Process every match card in pass 1 events through configured rounds in bracket order. The RR loop checks the in-memory lock lookup and skips every locked group, even if its pre-placement failed. For Show Courts, process prerequisite rounds first, then place covered SE matches only on the selected table list as soon as preceding-round completion determines their start. Mark successful intervals occupied and add every card handled to `firstPassMatchCardIds`, including failed placements.
5. Complete all pass 1 events and their covered SE rounds before pass 2 starts. Pass 2 checks `firstPassMatchCardIds` and skips every card in the set, whether or not `assignedTables` is populated. Schedule only IDs outside the set, using the same matrix so pass 2 cannot claim slots occupied by pass 1 placements.
6. In targeted Fix, preserve existing non-target assignments in the matrix. If one conflicts with a pass 1 constraint, keep the existing card and return the constrained target card unassigned for Fix; do not overwrite or silently move the non-target assignment.
7. Return the complete affected day's MatchCard collection, including cards with null/empty table assignments.

The current boolean availability matrix supports this order because manual RR groups are assigned at the time they are marked occupied and then skipped. If code instead seeds reservations and assigns those groups later, make matrix slots owner-aware so only the matching group can use a reserved slot. The in-memory `firstPassMatchCardIds` set is the sole pass-to-pass check; it includes cards attempted in pass 1 even when they remain unassigned. Two passes prevent automatic events from taking slots before manual-assignment events; collisions among manual constraints or with preserved non-target reservations still need validation and must be returned as unscheduled cards.

### Proposed persistence and API shape

Use the project's existing Spring JPA entity/repository/service/controller pattern, with a client-side model and service. Keep these records separate from `MatchCard` so draw regeneration cannot discard them.

**Server components**

- Entity: `TournamentManualScheduleAssignment`, stored in `tournament_manual_schedule_assignment`.
- Repository: `TournamentManualScheduleAssignmentRepository extends JpaRepository<...>` with `findAllByTournamentFkOrderByEventFkAsc...`, `findAllByTournamentFkAndEventFk(...)`, and lookup/uniqueness support for `(tournamentFk, eventFk, assignmentScope, assignmentTargetKey)`. Encode RR round/division/group in the RR target key (for example `RR_GROUP:1:0:7`) so the same group number in another RR round remains a separate assignment; encode the configured SE ordinal, division, and bracket stage in its target key (for example `SE_EVENT_FROM:2:0:8`).
- Service: `TournamentManualScheduleAssignmentService` with operations equivalent to `listForTournament(tournamentId)`, `upsertAll(tournamentId, rows)`, `delete(tournamentId, assignmentId)`, and `findSchedulerConstraints(tournamentId, eventIds)`. It validates tournament/event ownership, round/scope fields, table numbers, and key uniqueness; converts persisted rows into RR group and SE round constraints for `MatchSchedulingService`.
- Controller: `TournamentManualScheduleAssignmentController`, scoped to the tournament-wide assignment collection. Expose the GET/PUT/DELETE operations below and restrict writes to tournament directors and admins. Keep it focused on persistence; after a write, the client invokes the existing targeted scheduling endpoint.

**Persisted fields**

```text
id                  generated primary key
tournamentFk        long
eventFk             long
roundOrdinalNumber  int      // configured event round ordinal: RR is usually 1; SE is usually 2
divisionIdx         int      // configured round division index; commonly 0 for SE
roundOf             int?     // SE bracket stage from MatchCard.round: 16, 8, 4, 2, etc.; null for RR
assignmentScope     enum     // RR_GROUP or SE_EVENT_FROM
assignmentTargetKey String   // e.g. RR_GROUP:1:0:7 or SE_EVENT_FROM:2:0:8
groupNum            int?     // RR group only
day                 int?     // RR group only; SE inherits its configured round day
startTime           double?  // RR group only; fractional hours such as 13.5
assignedTables      String   // comma-separated table numbers
```

For SE cards, `MatchCard.roundOrdinalNumber` identifies the configured event round (usually `2`), while `MatchCard.divisionIdx` identifies the configured division (usually `0`). `MatchCard.round` is the bracket-size value: `8` is quarterfinals, `4` semifinals, and `2` finals plus the optional 3rd/4th-place match. Persist these as separate fields; do not put the bracket size into `roundOrdinalNumber`.

Expose `assignedTables` as a numeric array in the HTTP contract for easier client editing:

```json
{
  "id": 501,
  "tournamentId": 930,
  "eventId": 42,
  "roundOrdinalNumber": 1,
  "divisionIdx": 0,
  "assignmentScope": "RR_GROUP",
  "assignmentTargetKey": "RR_GROUP:1:0:7",
  "groupNum": 7,
  "day": 1,
  "startTime": 13.5,
  "tableNumbers": [11, 12]
}
```

For an SE show-court row, keep `roundOrdinalNumber` as the configured SE event round ordinal (typically `2`), set `divisionIdx` to the configured division (typically `0`), and store the selected bracket stage in `roundOf`. For example, `roundOf: 8` means the quarterfinal round and the following `roundOf` values `4` and `2` mean semifinals and finals/3rd-4th place. Use `assignmentScope: "SE_EVENT_FROM"` and a target key that includes all three values, such as `SE_EVENT_FROM:2:0:8`. `groupNum`, `day`, and `startTime` are null. The assignment applies to SE match cards in that configured round/division whose `MatchCard.round` is at or below the selected `roundOf` value; each card uses the day/time of its configured event round while the scheduler assigns match times.

Example SE show-court row starting at quarterfinals (`roundOf: 8`):

```json
{
  "tournamentId": 930,
  "eventId": 42,
  "roundOrdinalNumber": 2,
  "divisionIdx": 0,
  "roundOf": 8,
  "assignmentScope": "SE_EVENT_FROM",
  "assignmentTargetKey": "SE_EVENT_FROM:2:0:8",
  "groupNum": null,
  "day": null,
  "startTime": null,
  "tableNumbers": [11, 12]
}
```

The server includes `id` in returned rows; omit it when creating a new row and send it when updating an existing row. Event names for the list are resolved from the tournament's already-loaded event configuration.

**Proposed endpoints**

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/api/tournament/{tournamentId}/manualassignments` | Return all saved RR group and SE show-court assignments for the tournament, across events. |
| `PUT` | `/api/tournament/{tournamentId}/manualassignments` | Accept a JSON array of assignment DTOs and return the saved rows with IDs. Upsert submitted rows; omitted rows remain saved until explicitly deleted. |
| `DELETE` | `/api/tournament/{tournamentId}/manualassignments/{assignmentId}` | Remove one assignment and return the removed DTO (including event, configured round ordinal, division, RR group or SE `roundOf`, and affected day details) so the client can identify cards/days for targeted rescheduling. |

Validate the assignment scope against the referenced event: RR group targets must exist in an RR division and include valid day/time; SE targets must reference a configured SE ordinal/division and a valid `roundOf` stage present in its match cards. Validate that table numbers are unique and within the tournament table range. Ensure the assignment key is unique. Save the manual assignment independently; if its requested slot/courts conflict with another reservation, the scheduler must leave affected match cards unassigned so the existing **Fix** popup can surface the conflict.

After a `PUT` or `DELETE`, the client calls the existing targeted scheduling flow (`generateScheduleForMatchCards`) for match cards in the affected event and day(s). The delete response should include the removed assignment's event/round/day details so the client can reschedule it after removal. Do not add a second scheduling endpoint. The scheduler loads saved assignments for the affected event(s) and passes them into its round scheduling methods. It applies RR group locks at their requested tables/time, restricts SE cards from each assigned starting round onward to the designated show courts while retaining each round's configured timing and normal bracket progression, and schedules other groups/matches normally while reserving non-target events. If an RR hard lock cannot fit, leave its cards unassigned and continue the pass instead of throwing the current RR table-shortage exception; SE cards with no available allowed court also remain unassigned. Return the complete affected-day MatchCard list so the UI can display any cards still unassigned.

**Client components**

- Model: `TournamentManualScheduleAssignment` with `tableNumbers: number[]` and an assignment scope.
- Service: `TournamentManualScheduleAssignmentService` with list, batch-save, and delete methods.
- Load all tournament rows when opening **Manual Assignments**; filter/search the list, batch-save edits, and delete rows explicitly. After saving, invoke the existing targeted scheduling operation and refresh the affected day schedule/cache.

### Implementation task list

- [x] Add the JPA entity, unique database key, repository, server service, and controller.
- [x] Add the client model and HTTP service for tournament-wide list, upsert, and assignment-ID delete operations.
- [x] Connect the separate dialog to load, search, edit, add, and delete persisted assignments across events.
- [x] Validate assignment scope, RR group membership or SE stage, day/time, and table numbers on the server.
- [x] Apply RR group assignments and SE show-court constraints through final placement.
- [x] Return conflicting locked groups without table assignments and preserve the full-day response for **Fix**.
- [x] After persistence changes, invoke targeted scheduling for affected events and old/new days when an RR assignment day changes.

## Phase 5: Surgical RR group table reassignment after roster changes

Keep this operation separate from draw generation and from replacing a player in an already full group.

- [ ] Locate the Replace Player flows for singles and doubles and distinguish replacement from adding a new player/pair or missing doubles partner.
- [ ] Trigger targeted reassignment only when filling a vacant place or completing a doubles entry increases the group's match/table requirement.
- [ ] Recalculate required tables from current matches and RR division settings; release only the target group's old reservation while searching.
- [ ] Preserve target and non-target match-card identities, scores, and all unrelated assignments; update only the target group's required scheduling fields.
- [ ] Respect any persistent group lock. If the locked tables/time cannot fit the new group duration, leave the group's cards unassigned in the returned schedule so the existing **Fix** popup can surface them.

## Phase 6: Schedule Progress mode

Implement the visual mode shown in [the Schedule Progress mockup](schedule-progress-mode-mockup.html).

- [ ] Add the compact Schedule Progress toggle to the toolbar beside the help icon.
- [ ] Show the current tournament-local time and outline the corresponding 30-minute slot in orange.
- [ ] Determine match/card completion client-side from already loaded match scores, default flags, match counts, and scoring configuration.
- [ ] Apply the agreed completed, behind, in-progress, and upcoming appearances; preserve normal event colors for upcoming cards.
- [ ] Fill in-progress multi-match RR cards horizontally by completed matches divided by total matches.
- [ ] Fill in-progress single-match cards horizontally by games played divided by configured maximum games; completed cards use the completed appearance.
- [ ] Add the lightweight **Match Status** popup with vertical statuses and the note that other event colors mean Upcoming; dismiss it after 10 seconds, on another help-button click, or Escape.
- [ ] Restore normal event colors and schedule interactions when progress mode is turned off.

## Existing scheduling rules to preserve

- [ ] Keep the 30-minute same-day changeover after a prior round with eight or more match cards. Do not add the delay to the configured start time; apply it only when calculating the effective earliest start.
- [ ] Keep Single Elimination table preference based on the prior RR round's tables where possible, while allowing the scheduler to select another available table for an earlier valid start.
- [ ] Keep shared table availability across all events and rounds scheduled on the same day.
- [ ] Never move other events without a separate, explicit TD decision.

## Completion checklist

- [ ] All specification acceptance criteria for the implemented phases are met.
- [ ] Scheduling configuration, persistent overrides, and match-card assignments remain consistent after a draw regeneration.
- [ ] Unassigned cards are returned in the full affected-day response and surfaced by the existing **Fix** popup; unrelated assignments and results remain intact.
- [ ] Update the specification with any implementation decisions that resolve its open questions.
