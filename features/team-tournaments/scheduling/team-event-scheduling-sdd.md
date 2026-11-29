# Team Event Scheduling and Duration Estimates: SDD

## Status

Proposed. This document defines how team-vs-team matchups should be estimated and scheduled using the team division's
match format, table count, and the USATT tournament director guidance. It specifies server-side Java duration and
scheduling changes, plus the Manage Tables event/card discovery integration needed for multi-day rounds.

Related individual-event configuration mockups:

- [Individual division settings, including optional bracket-round schedule overrides](individual-division-settings-mockup.html)
- [Individual round settings, including the multi-day schedule window](individual-round-settings-mockup.html)

## Sources and scope

Use the local USATT 2016 Tournament Guide excerpts:

- [Chapter 6: Draw Procedures and Elimination Events](../usatt_2016_tournament_guide_chapter_6.md)
- [Chapter 7: Round Robin Competition](../usatt_2016_tournament_guide_chapter_7.md)
- [Chapter 8: Team Competition](../usatt_2016_tournament_guide_chapter_8.md)

Chapters 6 and 7 give general match and event planning guidance. Chapter 8 supplies the direct team-match time and table
allowances. This spec covers estimating a single team A vs team B matchup for an event schedule; it does not define draw
generation or scoring behavior.

## Guide-derived scheduling rules

### Match and event planning

- Chapter 6 says matches in double-elimination events should be best of 5 games.
- Chapter 7 says round-robin matches are normally best of 5 games at 11 points, and that tournament directors should
  plan around available time and tables. It recommends extra tables for larger groups to help groups finish around the
  same time.
- Chapter 8 says a 2-player team should be permitted at least one alternate, and recommends limiting a day to no more
  than 6 team matches per team, or 5 team matches for a 3-player all-singles team.

### Team-match time and table allowances

Chapter 8, section 10, gives these planning allowances:

| Team format | Minimum table guidance | Guide duration allowance |
|---|---|---:|
| 2-player teams, or 3-player teams playing singles and doubles | At least one table per two teams (one table per team matchup) | 1 hour 45 minutes |
| 3-player teams playing all singles | At least one table per two teams; preferably 3 tables per 4 teams | 2 to 2.5 hours |
| Other team sizes | Refer to the guide's chart on page 7-13; allow extra time when a player has successive matches | Chart-based |

Treat 105 minutes as the minimum planning allowance for the first category. For 3-player all-singles formats, do not
schedule less than 120 minutes; 150 minutes is the guide's upper planning allowance. These values are conservative
event-planning guidance, not exact elapsed times for every result path or table assignment.

The guide also requires 5 minutes' rest when a player must play successive matches in the 2-player and Olympic formats.
Its team-match examples follow prescribed individual-match sequences. Chapter 20 says to start the next match if a
table is open and the current match could decide the team result; a match that can no longer affect the result may be
stopped. The estimator must therefore account for ordered match starts and overlapping play, rather than assuming every
slot is strictly serial or that every slot can run concurrently.

## Existing Java duration calculator

`MatchSchedulingService.calculateAllMatchesDuration` currently maps a single game-count value to one estimated
individual-match duration, then multiplies by the match count:

| Individual match length | 11 points per game | Other points-per-game values |
|---|---:|---:|
| Best of 3 | 20 min | 25 min |
| Best of 5 | 25 min | 30 min |
| Best of 7 | 40 min | 40 min |

The round-robin scheduler divides the aggregate minutes by the number of assigned tables, floors that division, and
rounds up to the next 30-minute scheduling slot. See
[MatchSchedulingService.java](../../../server/src/main/java/com/auroratms/match/MatchSchedulingService.java#L384).

This works as a rough group-level estimate when the group shares one game length. It does not directly model a team
match, where each ordered slot can have its own length and entrants, a team match can use multiple tables, and some
slots can depend on earlier results or selections. The current default branch also silently assigns 20 minutes to an
unsupported game count; team scheduling must not use that fallback for an unsupported slot length.

## Team matchup duration estimation

### Inputs

The Java estimator must receive:

- The division's ordered team-match slots, including each slot's singles/doubles type, individual `bestOfGames`, and
  participants or participant-choice rules.
- Team wins required and completion policy, such as stop on decision or complete all scheduled slots.
- `tablesPerTeamMatchup` from the division. Its current default is 2; the director may configure another positive
  count.
- Points per game for the individual matches.
- Rest requirements between successive matches by the same player. The USATT 2-player and Olympic presets require a
  5-minute rest; other formats use a configured rest requirement or zero when no requirement is specified.
- Any known match results when recalculating an in-progress matchup.

### Individual-slot work estimate

Calculate each slot independently using the existing Java duration assumptions for its game length and points per
game. Sum those estimates to get **table-minutes**, not elapsed matchup time:

```text
slotMinutes[i] = individualMatchDuration(slot.bestOfGames, pointsPerGame)
tableMinutes = sum(slotMinutes for slots included in the estimate)
```

Reject unsupported `bestOfGames` values or provide an explicit configured estimate; do not silently fall back to 20
minutes. The current team format specification allows per-slot best of 3, 5, 7, or 9, so best of 9 needs an explicit
Java estimate before it can be scheduled reliably.

### Elapsed-time estimate

Do not calculate team elapsed duration by simply dividing `tableMinutes` by `tablesPerTeamMatchup`. Instead, build a
small Java scheduling simulation for the matchup:

1. Keep match slots in their prescribed start order. Start the next eligible slot when a configured matchup table is
   available, its lineup/selection dependencies are resolved, and its participants are free.
2. Do not schedule the same player in overlapping matches. Enforce the configured rest interval after a player's
   match completes; apply the USATT 5-minute interval to the 2-player and Olympic presets.
3. Allow matches to overlap on different tables when sequence rules and player availability permit. Captain selections
   and non-doubles-player selectors become available only when their referenced results or selections are known.
4. For a new scheduled matchup without results, reserve time for the full sequence. The actual number of matches
   needed to decide a `STOP_ON_DECISION` format is unknown before play. During play, recalculate from known results and
   exclude matches that can no longer affect the team result, according to the completion policy.
5. Compare the simulated elapsed time with the applicable USATT minimum, then round the larger value up to the
   scheduler's 30-minute slot boundary for the table reservation.

The estimator returns the simulated elapsed duration. It also classifies the format using the guide's categories and
applies the minimum planning allowance. The USATT allowance is the minimum estimated matchup duration; round the
result up to the next 30-minute interval only when reserving time on the scheduling grid:

```text
plannedDuration = roundUpTo30Minutes(max(simulatedDuration, guideMinimumAllowance))
```

Use 105 minutes for formats with singles and doubles, and 120 minutes for 3-player all-singles formats. These are
estimated matchup durations before grid rounding. On the 30-minute scheduling grid, a 105-minute estimate reserves
120 minutes; a 120-minute estimate also reserves 120 minutes. The estimate may report the all-singles guide range of
120-150 minutes to tournament operators as planning guidance. For other team sizes without an available chart value,
show the calculated estimate and require an explicit director override or allowance rather than inventing a guide
minimum.

## Reference calculations with the current estimator

The team format defaults every individual slot to best of 5. At 11 points per game, the current Java calculator
estimates 25 minutes per slot. With two tables and the existing 30-minute rounding, a simple aggregate/divide estimate
would be:

| Preset | Slots | Raw table-minutes | Aggregate divided by 2 tables, then rounded | USATT allowance |
|---|---:|---:|---:|---:|
| 2-player, 4 singles + 1 doubles | 5 | 125 | 90 min | 105 min |
| 3-player World Team, all singles | 5 | 125 | 90 min | 120-150 min |
| 3-player Olympic, 4 singles + 1 doubles | 5 | 125 | 90 min | 105 min |
| 3-player, 6 singles + 1 doubles | 7 | 175 | 90 min | 105 min |
| 3-player Swaythling, all singles | 9 | 225 | 120 min | 120-150 min |

These are comparison values for the current aggregate calculator, not accepted team elapsed estimates. They demonstrate
why dividing by table count is insufficient: it gives only 90 minutes for formats for which the guide says to allow at
least 105 or 120 minutes. The full-sequence simulation and guide minimum must both contribute to the initial reservation.

## Personalized player schedule lookup

Team matchup cards must be discoverable for every player on either team, including roster members who are not selected
for an individual match. `PlayerScheduleService` already loads the player's `TournamentEventEntry` records. For a team
event entry, use its nonzero `teamFk` to find the player's team; do not rely on the team's draw item `playerId`, which
may represent only the team fee payer.

Create one matchup `MatchCard` per team-vs-team fixture and store both participating team IDs on it. For each team
event entry, find matchup cards in that event where either participant ID matches the entry's `teamFk`:

```text
matchCard.teamOneFk == eventEntry.teamFk
    OR matchCard.teamTwoFk == eventEntry.teamFk
```

Add each matching card once to that player's schedule, deduplicating by match-card ID, then sort all individual-event
and team-event schedule items by day and start time as today. This makes the same team matchup appear in every team
member's personalized schedule regardless of whether the lineup has been selected or that member appears in a child
`Match` row. Use the card's scheduled day, start time, and assigned tables for the schedule item; expose its duration
if the schedule view needs to show the full reservation interval. The card's two team IDs also let the matchup detail
handler load both rosters for status display.

This discovery path requires each registered team member to have a team event entry carrying the correct `teamFk`.
Continue using individual draw items and individual match participants for individual-event schedule lookup.

## Multi-day round scheduling eligibility

A team round's `day` and inclusive `endDay` define the days on which its unscheduled matchup cards are eligible to be
assigned. New rounds initialize `endDay` to `day`, so they are single-day until the director extends the range. The
configuration editor displays weekday names derived from the tournament dates; Java scheduling compares and persists
the existing 1-based tournament-day ordinals. Moving the tournament dates therefore does not require changing the
round's configured range.

### Event and matchup discovery for a selected day

The selected Manage Tables day is a **scheduling day**, not an event-level filter. To build that day's event and card
lists, the server must:

1. Load all event configurations for the tournament, then filter them for the selected day. Include an individual event
   when `TournamentEvent.day == selectedDay`.
2. For each team event, inspect its configured rounds. A round is eligible when
   `round.day <= selectedDay <= effectiveEndDay`; when `endDay` is absent in an older configuration,
   `effectiveEndDay = round.day`.
3. Find cards belonging to each eligible round by event ID, round ordinal, and division. Include the team event in the
   selected day's event list only if it has a matchup card already assigned to that day, or an unassigned matchup card
   in an eligible round. This lets a Saturday-starting event appear on Sunday's Manage Tables screen before any of its
   cards have been scheduled for Sunday, while omitting it when it has no cards to manage that day.
4. Present already-scheduled cards only on their actual `MatchCard.day`. Present unscheduled cards from eligible rounds
   as candidates for assignment on the selected day, even if the card's initial/default `day` still equals the round's
   start day. Do not silently reassign a card already scheduled on another day; moving it requires an explicit
   reschedule that releases its previous table reservation before assigning the new day.
5. When scheduling or regenerating the selected day, reserve tables using cards actually assigned to that day, and
   assign only the selected eligible cards to it. Persist the selected day on each assigned card along with its start
   time and tables.
6. When clearing a day's schedule, clear only cards whose actual assigned day is the selected day. Do not clear every
   card for an event merely because some round of that event is eligible on the selected day.

`endDay` is an eligibility boundary, not an instruction to duplicate or automatically assign every matchup on every day
in the range. Keep the current numeric day model: `MatchCard.day` is the actual scheduling assignment, while the
event's day remains its default or opening day. Use the selected day's table availability and operating hours when
reserving time. Keep individual-event discovery and scheduling behavior unchanged.

A team Round Robin remains one competition round across all eligible days; its division and group configuration do not
change when the schedule crosses from one day to another. Generate one team matchup card per team-vs-team fixture, then
assign each card individually by setting its existing `day`, `startTime`, and `assignedTables`. Some cards may be
assigned to Day 1 and the rest to Day 2 without creating a second round or phase.

Treat each day's table allocation independently. When scheduling Day 2, reserve tables using only cards whose actual
`MatchCard.day` is Day 2, then assign the selected Day 2 cards. Rescheduling or clearing Day 2 must not change Day 1
assignments. An explicit move of a card from one day to another must release its previous reservation and update that
card's day and schedule as one operation.

The scheduling algorithm must also preserve team availability across all assigned cards. It must prevent overlapping
matchups for the same team, and, when the event's daily team-match limit is configured, enforce it across the selected
day's cards (for example, at most five team matchups per team on Saturday). These checks apply when automatically
assigning cards to multiple days as well as when editing or regenerating one day's schedule.

The current `TournamentEventEntityService.listDaysEvents` filters strictly on `TournamentEvent.day == selectedDay` and
has a TODO for rounds held on later days. `MatchSchedulingService.generateScheduleForDay`,
`generateScheduleForMatchCards`, and `clearScheduleForDay` depend on that event list, so changing only the match-card
query is insufficient. The event discovery and schedule mutation paths must all use the round day range and actual
match-card assignment day as described above. `MatchCardService.findAllForTournamentAndDay` already filters persisted
cards by their `day`; retain that behavior for cards assigned to a day and add a separate eligibility lookup for
unscheduled cards from rounds spanning the selected day.

There is also a client-side event filter in Manage Tables. `TableUsageContainerComponent` loads all event
configurations, but `TableUsageComponent.ngOnChanges` currently builds its event selector with
`event.day === tournamentDay`. Replace that filter with the same rule as the server: include an individual event when
its event day matches; include a team event when it has a scheduled card for the selected day or an unassigned card in
a round whose inclusive `day`–`endDay` range contains that day. The match-card feed must also include those eligible
unassigned team cards; otherwise the event may appear in the selector while its matchup list remains empty. Keep the
eligibility predicate consistent across the client selector, server event discovery, and server matchup lookup to
avoid different event lists on the same day.

## Java implementation requirements

- Add a team-specific scheduling path in `MatchSchedulingService`. During day scheduling, identify team divisions and
  delegate their matchup cards to a dedicated `TeamMatchSchedulingService`; leave individual event scheduling on its
  existing path.
- Discover team matchup cards from each round's inclusive `day`–`endDay` window before assignment, independent of the
  event-level start day. Include events with either cards already assigned to the selected day or unassigned cards
  eligible within that round's range. On assignment, persist the selected day on each card and preserve it during later
  schedule reads, edits, and regeneration.
- Update day clearing and regeneration to operate only on cards assigned to the selected day; do not clear or reserve
  cards assigned to another day just because their event has a round spanning the selected day.
- Keep one competition round and its division/group configuration across the day range; assign each team matchup card
  independently using its existing numeric day, start-time, and table fields.
- Check team-level time conflicts against all assigned matchup cards and enforce any configured daily team-match cap
  across the cards assigned to that day.
- Add `TeamMatchSchedulingService` to read a division's team format and `tablesPerTeamMatchup`, estimate matchup
  duration, round the table reservation up to the 30-minute grid, find the required available tables, and assign those
  tables to each matchup card.
- Expose team division scheduling settings through `TournamentEventConfigAdapter`, or introduce a dedicated team
  configuration adapter if that keeps team settings separate from individual event group settings. The scheduler must
  read the division-level table count, not substitute `numTablesPerGroup`.
- Reuse `MatchCard`'s existing assigned table list, start time, and duration for the initial implementation. Change
  `MatchCardService` only if its generated team matchup cards do not provide one card per team matchup and the
  corresponding round/division context. No `TableAvailabilityMatrix` change is expected; it already reserves table
  time in 30-minute intervals.
- Extend `PlayerScheduleService` to use each team event entry's `teamFk` to find matchup cards where either stored
  team participant ID matches. Add each matchup once to every member's schedule, including members who are not in a
  resolved individual `Match`; preserve the existing draw-based lookup for individual events.
- Enhance the server-side Java duration calculator to accept heterogeneous team-match slots. Preserve existing
  individual-event behavior and duration assumptions unless a separate change approves revising them.
- Add an explicit best-of-9 slot duration or a clear validation/override path before team formats can contain best of
  9 matches.
- Add the team-slot schedule simulation, participant conflict checks, table limit, result-dependent eligibility,
  rest intervals, and completion-policy handling described above.
- Apply the USATT planning minimum for supported format categories and expose both the simulated duration and the
  minimum that governed the final scheduled allowance for diagnostics.
- Use the division-level `tablesPerTeamMatchup` setting when scheduling each team matchup; do not use individual-event
  tables-per-group as a substitute.
- Add Java unit tests for the duration mapping, heterogeneous slot totals, concurrent slots with disjoint players,
  repeated-player rest, early team decisions, 30-minute rounding, and USATT minimum allowances. Do not add a separate
  TypeScript duration calculator for this feature.

## Out of scope

- Changing individual-event duration estimates or round-robin group scheduling.
- Generating team draws, results, or scoring behavior.
- Implementing client-side duration estimation or table allocation; duration calculation and table reservation rules
  remain Java-side. Manage Tables must consume the event and eligible-card lists using the multi-day rules above.
