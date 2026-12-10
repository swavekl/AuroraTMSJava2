# Scheduling Improvements Specification

**Status:** requirements captured; lightweight scheduling editor is deferred.  
**Date:** 2026-12-09

## Purpose

Document the Scheduling screen's current behavior, the scheduling rules established during recent bug work, and the proposed event-level editing workflow. This is a reference for future implementation; it does not authorize automatic changes to other events' schedules.

## Scheduling concepts and configuration

- A tournament has a configured number of physical tables.
- A tournament event contains ordered rounds. Each round has a tournament day, a start time, and a type: round robin (RR) or single elimination (SE).
- Each round contains one or more divisions. RR divisions configure players per group, players advancing, and tables per group. SE match cards use one table each.
- Table assignments are stored on match cards as comma-separated table numbers. A card can use one or more tables. Its start time and duration describe the occupied interval.
- The scheduler represents table availability in 30-minute slots, from 8:00 AM through 11:00 PM.
- `TournamentEventConfigAdapter` currently resolves round day and start time as the later of the event-level and round-level values. Round-level settings can therefore move a phase later, while the event-level values remain lower bounds.

## Event-level and round-level day/time synchronization

The event's Generation Information tab has event-level Day and Start Time fields. Each round also has its own Day and Start Time. This creates two representations of scheduling information, and they can become inconsistent. Tournament directors generally think of the event's start, while round configuration supports later phases with a distinct schedule.

### Required synchronization check

- When a tournament director changes Event Day or Event Start Time on the Generation Information tab, synchronize the changed value to the configured RR and SE round objects when saving the event.
- A deliberate edit of event-level day/time is the director's request to synchronize both phases. The director can then adjust a later round separately in round configuration.
- This synchronization must prevent a stale event-level value from silently overriding or disagreeing with the first round.

### Long-term source of truth

- When rounds are configured, the first round (lowest ordinal number) should be the source for the event-level Day and Start Time displayed on Generation Information.
- During the transition, keep the legacy event-level fields synchronized with the first round so older code paths remain consistent.
- Once all readers and writers use the first round as the source, remove the duplicate event-level Day and Start Time fields and their fallback behavior.

This is a configuration synchronization rule. It does not calculate SE start time from RR table count or duration. Same-day RR completion and the 30-minute changeover remain scheduling constraints applied when generating the schedule.

## Current schedule generation

### Round robin

1. The scheduler estimates the RR match duration from the number of matches, games per match, and points per game.
2. It estimates the number of tables for a group from the configured tables per group and the actual match count. Smaller groups can use fewer tables than the configured maximum.
3. It divides the estimated duration across the assigned tables and rounds each per-table duration up to a 30-minute boundary.
4. It reserves tables in the shared availability matrix. If theoretical demand fits the tournament's total table count, the scheduler requires the configured round start time. If demand exceeds table count, it can place a group later when a table becomes available.

### Single elimination

- The round's configured start time is the requested start. On the same day, if the prior round has assigned cards, the scheduler also considers the prior round's latest actual finish. For eight or more prior match cards it adds a 30-minute changeover to that finish. The effective earliest start is the later of the configured start and prior finish plus changeover.
- A prior round on a different day does not move the configured SE start time based on the prior day's clock time.
- The scheduler starts its table search from the lowest table number used by the previous round, preferring that range when availability is equal. It may use another table when that gives an earlier available start.
- Matches within a bracket stage share a start time where possible. Later stages are sequenced after the prior stage's duration, then checked against table availability.

### Shared availability and day handling

- All event rounds scheduled on a day share one availability matrix, preventing overlapping assignments on the same physical table.
- Schedule generation selects events with rounds configured for the requested day and schedules only those rounds.
- Assignments retain each round's configured day. Clearing a day clears assignments for cards on that day.
- Regenerating a day can change assignments for that day; event round day/time configuration is persisted separately from match-card assignments.

## Current safety rules

- Gridster's `maxRows` is set from the tournament table count so pushes cannot extend beyond the available table rows.
- Manual schedule updates are validated server-side before any cards in the request are saved. Every assigned table must be within `1..numberOfTables`; malformed values are rejected with HTTP 400.
- Table availability search begins at a preferred table and wraps through lower-numbered tables. This avoids delaying a match when a lower-numbered table is free sooner.

## Round start defaults

The existing setup paths do not calculate the SE start time from whether RR groups use one or two tables:

- Event creation from defaults sets RR to 9:00 AM and SE to 12:00 PM. RR divisions default to one table per group.
- The quick RR-to-SE preset in the rounds editor creates both rounds using the shared 9:00 AM round default. It does not currently set a later SE time.
- Editing RR's start time or tables per group does not update the configured SE start time. The scheduler applies the same-day completion/changeover rule during generation, but does not rewrite the saved SE configuration.

## Deferred enhancement: lightweight event scheduling editor

### User workflow

1. Add an **Adjust event** action to the Scheduling screen.
2. Let the user select an event relevant to the displayed schedule day.
3. Show a compact editor for that event's rounds: round day, round start time, and tables per group for each RR division.
4. Save the event's round configuration and surgically regenerate that event's match cards.
5. Keep other events' match-card assignments fixed. Do not reschedule the whole day as a side effect.
6. If a round moves to another day, update the event's cards on the affected old and new days without changing unrelated events. The UI should make the affected days clear.
7. If the event cannot be scheduled while other events remain fixed, show the scheduling failure and leave other events untouched. Moving other events requires a separate explicit user decision.

### Persistence and scheduling

- Persist changes through the existing tournament event configuration service.
- Use the existing targeted scheduling path (`generateScheduleForMatchCards`) to reschedule the selected event while reserving non-target events' assignments.
- A table-count increase can shorten an RR phase or require more simultaneous tables. It must not trigger automatic movement of other events.
- Keep the configured SE day and time independent of RR table-count edits. Same-day prior-round completion and the 30-minute changeover remain runtime scheduling constraints.
- Avoid a partial-success state where new configuration is saved but the event's old assignments remain without telling the user. The save/reschedule failure behavior must be defined as part of implementation.

## Acceptance criteria for the deferred editor

- The user can view and edit round day/time and RR tables per group without leaving Scheduling.
- Saving updates the event configuration and targets only the selected event for schedule regeneration.
- Unrelated event assignments remain unchanged.
- A failed targeted regeneration is reported clearly; it does not silently move other events or leave the user believing the new settings were scheduled.
- Moving a round between days updates its match-card day and refreshes the affected schedule views.
- SE start configuration is not recalculated from RR table count. Same-day actual completion and the 30-minute changeover are still enforced during scheduling.
- Editing Event Day/Start Time on Generation Information synchronizes those values to the RR and SE rounds.
- When rounds exist, Generation Information reads Day/Start Time from the first round; legacy event-level fields stay synchronized until they can be removed.

## Open implementation decisions

- Define whether configuration save and targeted scheduling should be one server operation or a two-step client flow with rollback/retry behavior.
- Define how to identify target match-card IDs when round days change and how to refresh both affected day caches.
- Decide whether the editor supports only existing round settings or also allows adding/removing rounds and divisions. The initial proposal is limited to scheduling fields.
- Define how an unschedulable event reports which constraints caused failure. Other events must remain fixed unless the user separately approves moving them.
- Audit all event-level Day/Start Time readers and writers before making the first round canonical or removing the event-level fields.

## Deferred enhancement: surgical RR group table reassignment

### Problem

The automatic RR scheduler assigns tables based on the group's current number of matches. A group with a vacant place may use one table even when its division is configured for two tables per group. Adding a new player or doubles pair to that vacant place can make the group full and increase its table requirement to two. For doubles, adding the missing partner to a single-player entry can also add the team to the playing group and increase the group's match and table requirements.

This is different from replacing an existing player in an already full group. Replacement keeps the group size and match count the same, so it does not require table reassignment. Regenerating the full event schedule could disturb unrelated group assignments or existing results.

### Intended behavior

- Provide a targeted operation to reassign tables for one selected RR group when a new player or doubles pair fills a vacant group place, or a missing partner completes a doubles entry, and this increases the group's table requirement.
- Do not trigger table reassignment when replacing an existing player in a full group; the group's size and table requirement have not changed.
- Recalculate the selected group's required table count from its current match list and RR division settings. For a full four-player/four-pair group configured for two tables, assign two tables.
- Preserve table assignments, start times, durations, match-card identities, and scores for every other group and event card.
- Preserve the selected group's match cards and all entered results. Change only scheduling fields needed for the selected group: assigned table numbers, start time, and per-table duration.
- Reserve all other scheduled match cards, including cards with entered scores, while finding table availability for the selected group. The selected group's old reservation must be released before finding its replacement assignment.
- Prefer the group's current start time and tables where available. If an additional table is unavailable then, find the next valid slot according to the tournament's scheduling rules without moving other cards.
- If the group cannot be assigned the required tables, report the reason and leave its current table assignment unchanged. Do not partially reserve a table or alter other cards.

### Entry point and integration

- Make this operation available from the Scheduling screen for an RR group, or trigger it after a new player/pair fills a vacant group place or a missing doubles partner is added.
- The existing-player replacement flow must not invoke this operation for a full group.
- Do not invoke full event/day schedule generation for this operation.
- Persist and return only the updated scheduling fields for the selected group's card or cards. Match results and match-card relationships must remain intact.

### Acceptance criteria

- A group assigned one table while it has a vacant place can be reassigned to two tables after a player or doubles pair fills that place, when its division is configured for two tables per group.
- A doubles group can be reassigned when adding the missing partner completes an entry and increases the group's match/table requirement.
- Replacing an existing player in a full group does not change its table assignment or trigger table reassignment.
- Every non-target group's table, time, duration, and score data remain unchanged.
- Existing scores on any match cards remain unchanged.
- Table availability checks account for all non-target cards and avoid table/time overlaps.
- If no valid assignment exists, the operation fails cleanly and keeps the prior assignment intact.
- Repeating the operation with unchanged group membership does not create duplicate table reservations or modify results.

## Deferred enhancement: Schedule Progress view

### Purpose

Provide tournament directors with a bird's-eye view of whether play is keeping pace with the schedule now. The view should make delayed matches, especially single elimination matches, easy to spot without changing the schedule.

### User workflow

1. Add **Schedule Progress** as a compact on/off toggle on the Scheduling toolbar, using the Angular Material toggle appearance shown in the reference.
2. While enabled, show the actual current time to the minute on the toolbar, using the tournament's local time zone.
3. Highlight the 30-minute timeline column containing the current time with an orange warning-color border. For example, at 2:35 PM, outline the 2:30–3:00 PM column.
4. Recolor match cards by progress state and place the state legend on the toolbar. Returning to the regular schedule view restores event-specific colors and normal scheduling interactions.

### Progress states and display

- **Completed:** all matches in the card are complete by the current time. Use a common white or near-white fill so completed cards are visually quiet and easy to scan.
- **Behind:** the card's scheduled finish is at or before the current time and one or more matches remain incomplete. Use a light orange fill with an orange border to highlight the delay.
- **In progress / due now:** the current time falls within the scheduled interval and the card is not complete. Use a light green fill with a thicker green border so an on-time match is distinct from a delayed one.
- **Upcoming:** the card is scheduled to start after the current time. Keep its normal event color and do not mark it as behind; upcoming cards need no separate legend entry.
- For an in-progress multi-match RR card, fill the match-card rectangle horizontally in proportion to its completed-match percentage, calculated as completed matches divided by total matches using the same measure as Manage Tables. For example, if 3 of 5 matches are complete, fill 60% of the rectangle from left to right.
- For an in-progress single-match card, fill the rectangle based on games played divided by the configured maximum number of games. For example, a best-of-five match with a 2–0 game score has a 40% fill. Determine played games from the entered game scores and cap the fill at 100%. Match completion itself still comes from the match result/default status; a completed match uses the completed-card appearance.
- Mark a multi-match card fully complete only after all matches in that card are complete. Make overdue SE cards especially easy to identify.

Match-card completion can be determined client-side from the match scores and default flags already included in the loaded match cards. Use the card's match count and scoring configuration to determine when all matches on a card are complete; no separate completion-status request is needed. Progress is a schedule-time comparison, not an operation that edits match results or assignments.

### Summary and interaction

- Keep the toolbar compact: show the live time and a `?` control that opens a lightweight popup titled **Match Status**. List completed, behind, and in-progress cards vertically; explain that cards in their normal event colors are upcoming. Do not add a separate status banner or checkpoint dropdown.
- Selecting a behind card may show its event, round/group, table, scheduled finish, and completion status.
- Do not alter match-card assignments, event configuration, scores, or results in this mode.

### Acceptance criteria

- The toggle enables and disables Schedule Progress mode.
- The toolbar displays the current time to the minute and the corresponding 30-minute slot is highlighted.
- Cards completed by the current time use a shared white/near-white fill.
- Cards not complete by their scheduled finish use a light orange fill and orange border.
- In-progress cards use a light green fill and thicker green border.
- The current 30-minute time slot is outlined in orange.
- Future cards are not marked behind; cards whose scheduled interval includes the current time but have not passed their finish are shown as in progress/due.
- In-progress multi-match RR cards use a horizontal fill proportional to completed matches divided by total matches.
- In-progress single-match cards use a horizontal fill proportional to games played divided by the maximum number of games.
- Completed cards use the completed appearance regardless of the calculated fill.
- The view makes overdue SE cards apparent without changing any schedule or result data.
- Toggling back to the normal schedule restores its event colors and regular behavior.

## Relevant implementation locations

- `features/scheduling-improvements/scheduling-event-adjustment-mockup.html`
- `features/scheduling-improvements/schedule-progress-mode-mockup.html`
- `client/src/app/scheduling/manage/schedule-manage.component.ts`
- `client/src/app/scheduling/manage/schedule-manage-container.component.ts`
- `client/src/app/tournament/tournament-config/event-rounds-divisions-config/event-rounds-divisions-config.component.ts`
- `client/src/app/tournament/tournament-config/tournament-event.model.ts`
- `client/src/app/tournament/tournament-config/tournament-event-config.service.ts`
- Replace Player workflow and the match-card update service (to be located when implementing this enhancement)
- `server/src/main/java/com/auroratms/match/MatchSchedulingService.java`
- `server/src/main/java/com/auroratms/match/TableAvailabilityMatrix.java`
- `server/src/main/java/com/auroratms/event/TournamentEventConfigAdapter.java`
