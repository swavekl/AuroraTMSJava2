# Scheduling Screen Enhancements: Implementation Plan

**Status:** Planned; implementation has not started.  
**Requirements:** [Scheduling Improvements Specification](scheduling-improvements-spec.md)

## Goal

Deliver the Scheduling screen improvements in dependency order while preserving unrelated event assignments, match results, and existing scheduling behavior.

## Phase 1: Align event and round schedule configuration

The editor and schedule generation need a consistent source for the event's configured day and time.

- [ ] Audit event-level Day/Start Time readers and writers, including Generation Information and event round configuration.
- [ ] When a TD changes event-level Day or Start Time on Generation Information, synchronize the change to configured RR and SE rounds when saving.
- [ ] Make the first configured round the source for Day and Start Time displayed on Generation Information; keep legacy event-level fields synchronized during transition.
- [ ] Document and implement the migration path for removing duplicate event-level fields and fallback behavior after all consumers use round configuration.

## Phase 2: Adjust Event Schedule dialog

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

## Phase 3: Tournament-wide manual assignments and show courts

Implement a separate tournament-wide **Manual Assignments** dialog shown in [the mockup](manual-assignments-mockup.html), launched from the Scheduling screen. Support RR group locks and SE show-court assignments.

- [ ] Add a **Manual Assignments** action to the Scheduling toolbar.
- [ ] Add a direct **Assign Show Courts** action that selects an event, starting SE bracket stage (`roundOf`), and comma-separated table numbers. Generate the stage choices from the event's RR group count and SE bracket progression; apply the assignment from the selected stage through final placement matches.
- [ ] Show all saved tournament assignments in one searchable list with Event, Round/Division, Group, Day, Start Time, Tables, and Edit/Remove actions.
- [ ] Provide an **Add Assignment** flow for RR group assignments that selects event, RR round/division, group, day, start time, and table numbers. Use **Assign Show Courts** for the SE assignment, selecting event, starting `roundOf` stage, and comma-separated table numbers.
- [ ] Persist assignments in a dedicated server-side record keyed by tournament, event, assignment scope, and target; RR group records identify configured round/division/group, while SE assignments identify configured round ordinal/division and `roundOf` bracket stage. Store RR group day/time values. SE show-court assignments inherit day/time from their configured round. Store assigned table numbers separately from match cards and event round settings.
- [ ] Add client model/service and server API operations to load and save tournament-wide assignments.
- [ ] Apply each saved assignment as a hard table constraint in the same targeted scheduling pass used by **Fix**; reapply RR locks to the same group number after draws change.
- [ ] Apply saved manual assignments in both targeted **Fix** rescheduling and full **Clear and Generate** scheduling; an empty availability matrix must not allow automatic placements to take a manual lock's slot first.
- [ ] Before automatic RR placement, place each valid RR group lock: check its exact requested day/time and all tables atomically, write the assignment to its MatchCards, then mark those slots occupied. Make the automatic RR pass skip groups with manual locks so it does not try to place them twice.
- [ ] Keep the availability matrix's ownership semantics clear. The current boolean matrix is sufficient when manual groups are placed and marked in the prepass; if reservations are seeded separately from placement, change matrix slots to identify their owner and allow only the matching group to consume its reservation.
- [ ] Identify Show Courts events before ordinary placement. Schedule each such event's prerequisite rounds first, then place its covered SE matches as soon as preceding-round completion determines the start time. Mark every successful table/time interval occupied before any unrelated event is scheduled, so normal RR/SE searches cannot claim those overlapping slots. The selected show-court table pool remains a hard limit.
- [ ] Restrict SE match cards in the selected configured round/division whose `round` (`roundOf`) is at or below the selected bracket size through final placement matches to the assigned show-court tables, preserving configured start times and bracket progression.
- [ ] Validate the full occupied interval, table count, table range, and collisions against all other event assignments before applying any change. In targeted Fix, preserve existing non-target cards and return a conflicting Show Courts card unassigned instead of overwriting them.
- [ ] Keep locked groups at their requested day/time/tables. If blocked, return their cards without table assignments for the existing **Fix** popup; do not silently relocate the locked group or other events.
- [ ] Integrate constraints into `MatchSchedulingService.generateScheduleForMatchCards(tournamentId, day, matchCardIds)`: identify target events from the requested cards, load their saved assignments, pass the RR/SE constraints into the round scheduling methods, and continue reserving non-target event assignments in the availability matrix.
- [ ] In `scheduleRoundRobinMatches`, calculate the current group duration, then atomically check and reserve the lock's exact tables and start time. Use the number of locked tables to calculate the per-table duration. If any requested table is unavailable for the full interval, leave that group's cards without table assignments and continue scheduling; do not use the current RR shortage exception for a failed manual lock or fall back to automatic placement.
- [ ] In `scheduleSingleEliminationMatches`, constrain the selected SE round and subsequent SE rounds through final placement matches to the saved show-court table list. Keep configured round day/time, bracket progression, prior-round completion, and applicable changeover behavior; leave a card unassigned when no allowed table fits.
- [ ] Return the complete MatchCard collection for every affected day, including null/empty table assignments, so the existing UI can show unscheduled cards in **Fix**. Keep a persisted assignment when placement fails so the TD can inspect or edit the conflict.
- [ ] On assignment edits/removal, and when an RR lock changes day, invoke the same targeted scheduling flow for each affected old/new day with the selected event card IDs; preserve assignments for all non-target events.
- [ ] Clear an override explicitly to return that group to normal automatic scheduling.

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
| `DELETE` | `/api/tournament/{tournamentId}/manualassignment/{assignmentId}` | Remove one assignment and return the removed DTO (including event, configured round ordinal, division, RR group or SE `roundOf`, and affected day details) so the client can identify cards/days for targeted rescheduling. |

Validate the assignment scope against the referenced event: RR group targets must exist in an RR division and include valid day/time; SE targets must reference a configured SE ordinal/division and a valid `roundOf` stage present in its match cards. Validate that table numbers are unique and within the tournament table range. Ensure the assignment key is unique. Save the manual assignment independently; if its requested slot/courts conflict with another reservation, the scheduler must leave affected match cards unassigned so the existing **Fix** popup can surface the conflict.

After a `PUT` or `DELETE`, the client calls the existing targeted scheduling flow (`generateScheduleForMatchCards`) for match cards in the affected event and day(s). The delete response should include the removed assignment's event/round/day details so the client can reschedule it after removal. Do not add a second scheduling endpoint. The scheduler loads saved assignments for the affected event(s) and passes them into its round scheduling methods. It applies RR group locks at their requested tables/time, restricts SE cards from each assigned starting round onward to the designated show courts while retaining each round's configured timing and normal bracket progression, and schedules other groups/matches normally while reserving non-target events. If an RR hard lock cannot fit, leave its cards unassigned and continue the pass instead of throwing the current RR table-shortage exception; SE cards with no available allowed court also remain unassigned. Return the complete affected-day MatchCard list so the UI can display any cards still unassigned.

**Client components**

- Model: `TournamentManualScheduleAssignment` with `tableNumbers: number[]` and an assignment scope.
- Service: `TournamentManualScheduleAssignmentService` with list, batch-save, and delete methods.
- Load all tournament rows when opening **Manual Assignments**; filter/search the list, batch-save edits, and delete rows explicitly. After saving, invoke the existing targeted scheduling operation and refresh the affected day schedule/cache.

### Implementation task list

- [ ] Add the JPA entity, unique database key, repository, server service, and controller.
- [ ] Add the client model and HTTP service for tournament-wide list, batch upsert, and assignment-ID delete operations.
- [ ] Connect the separate dialog to load, search, edit, add, and delete persisted manual-assignment rows across events.
- [ ] Validate assignment scope, RR group membership or event SE match availability, day/time where applicable, and table numbers on the server.
- [ ] Apply RR group assignments in RR scheduling and apply each SE show-court assignment from its selected starting round through final placement matches.
- [ ] Return conflicting locked groups without table assignments and preserve the full-day response for the existing **Fix** popup.
- [ ] After persistence changes, invoke the existing targeted **Fix** scheduling path for the affected event and all impacted days; handle old and new days when an RR assignment day changes.

## Phase 4: Surgical RR group table reassignment after roster changes

Keep this operation separate from draw generation and from replacing a player in an already full group.

- [ ] Locate the Replace Player flows for singles and doubles and distinguish replacement from adding a new player/pair or missing doubles partner.
- [ ] Trigger targeted reassignment only when filling a vacant place or completing a doubles entry increases the group's match/table requirement.
- [ ] Recalculate required tables from current matches and RR division settings; release only the target group's old reservation while searching.
- [ ] Preserve target and non-target match-card identities, scores, and all unrelated assignments; update only the target group's required scheduling fields.
- [ ] Respect any persistent group lock. If the locked tables/time cannot fit the new group duration, leave the group's cards unassigned in the returned schedule so the existing **Fix** popup can surface them.

## Phase 5: Schedule Progress mode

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
