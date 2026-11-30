# Team Events: Overall SDD

## Purpose

This document is the integration plan for the team-event feature set. It connects the detailed specifications, establishes
shared terms and data contracts, and defines an implementation order so that each slice has the information required by
the next one. The linked feature SDDs remain authoritative for their detailed requirements and screen behavior.

This is a design document. It records the agreed target behavior; it does not imply that any feature described here has
already been implemented.

## Feature specifications and artifacts

| Area | Specification | Supporting artifacts |
|---|---|---|
| Rounds and divisions configuration | [Team event configuration SDD](event-roudns-divisions-configuration/team-event-configuration-sdd.md) | [Implementation plan](event-roudns-divisions-configuration/team-event-implementation-plan.md), [task list](event-roudns-divisions-configuration/team-event-tasks.md), [Team event eligibility settings mockup](event-roudns-divisions-configuration/team-event-eligibility-settings-mockup.html), other configuration mockups in the same folder |
| Team registration | [Team registration SDD](team-registration/team-registration-sdd.md) | [Implementation plan](team-registration/team-registration-implementation-plan.md), [invitation mockup](team-registration/team-invitation-response-mockup.html) |
| Rating eligibility and notifications | [Ratings eligibility rechecks and notifications SDD](../ratings-eligibility-notifications/ratings-eligibility-notifications-sdd.md) | Shared rules for Team Builder validation and post-rating-update checks for team, individual, and doubles entries |
| Draws | [Team draws screen specification](draws/team-draws-screen-spec.md) | [Neighboring Seeds preliminary mockup](draws/team-next-neighbor-preliminary-draws-screen-mockup.html), [division-crossover preliminary mockup](draws/team-crossover-preliminary-draws-screen-mockup.html) |
| Scheduling | [Team event scheduling SDD](scheduling/team-event-scheduling-sdd.md) | [Individual division settings mockup](scheduling/individual-division-settings-mockup.html), [individual round settings mockup](scheduling/individual-round-settings-mockup.html); USATT guide references: [Chapter 6](usatt_2016_tournament_guide_chapter_6.md), [Chapter 7](usatt_2016_tournament_guide_chapter_7.md), [Chapter 8](usatt_2016_tournament_guide_chapter_8.md) |
| Manage Tables | [Team Manage Tables SDD](manage-tables/team-manage-tables-sdd.md) | [Manage Tables mockup](manage-tables/team-manage-tables-mockup.html) |
| Matchup designation and player selection | [Team matchup selection SDD](matchup-selection/team-matchup-selection-sdd.md) | Mobile screen mockups in `matchup-selection/` |
| Score entry | [Team score entry SDD](score-entry/team-score-entry-screen-sdd.md) | [Score entry mockup](score-entry/team-score-entry-screen-mockup.html) |
| Round Robin team ranking and tie-breaking | [Team Round Robin ranking SDD](tie-breaking/team-round-robin-ranking-sdd.md) | USATT guide tie-breaking references are linked in that SDD |

The configuration folder currently uses the spelling `event-roudns-divisions-configuration`; links above intentionally
match that existing path.

## Shared domain concepts

- **Team event**: a tournament event whose entrants are teams. A player participates through a team roster and their
  team event entry, which identifies the team.
- **Round**: a stage such as One Up, One Down, or Round Robin. Its configured name/type determines draw and operational
  behavior.
- **Division**: a director-configured competition class within a round. Its display name is free text (for example,
  `Championship`, `Gold`, or `A`) and is the source for division labels in downstream screens.
- **Team match format**: the ordered singles/doubles match slots and their participant rules, victory condition,
  completion policy, and captain instructions. It belongs to a division, not to a round.
- **Team matchup**: one fixture between two teams. It is represented by an extended existing `MatchCard`, owns one
  schedule reservation, and contains the ordered component singles/doubles matches.
- **Team A / Team B**: per-matchup sides, not permanent team attributes. The first accepted captain designation sets
  `teamAFk`; the other participant is Team B. Player letters belong to the format and are customizable (the standard
  examples use A/B/C and X/Y/Z).

## Shared data and behavior contracts

### Configuration is the source of match structure

Each team division stores its `teamMatchFormat`, `tablesPerTeamMatchup`, and captain instructions. The format holds
ordered match slots, match type, game length, participant `choiceType` and editable role labels, team win condition,
and completion policy. `FIXED`, `CAPTAIN_CHOOSES`, and `NON_DOUBLES_PLAYER` describe how a configured slot is resolved;
they are not player identities. Division names and indexes are reused downstream and must not be replaced by hard-coded
division labels.

Team divisions also separate `teamDivisionCapacity` from `teamsPerGroup`. Group count is derived from the teams assigned
and group size. The existing division `drawMethod` selects Snake or Division ordering within Round Robin groups.
Preliminary Neighboring Seeds rounds use separately configured temporary group counts and sizes, balanced sizing, and
rating-tier placement with alternating snake direction within each band. Apply state-conflict resolution through
same-seed-position swaps across groups, then let directors make additional such swaps during review; save the reviewed
draw snapshot. Their fixtures pair teams one or two seed positions apart within the same group. A later-round destination division selects a source round and pool type,
plus a source division when applicable, and an inclusive team finishing rank range applied to every group in that pool.
The JOOLA files do not establish the official preliminary-to-division mapping, so it remains director-configured.
Separate destination divisions may select different non-overlapping ranges.

Team rounds define an inclusive scheduling day range with `day` as the first eligible day and `endDay` as the last;
`endDay` defaults to `day`. The editor displays weekday names derived from the tournament dates while storing 1-based
tournament-day ordinals. Each team matchup card is assigned to one actual tournament day within that range. For
initial rating-based placement, a team round also selects **Balanced sizes** or **Compressed** allocation through its
Team Distribution Method; this does not change feeder placements or within-division group draw method.

### Registration provides team identity and eligible rosters

`Team` and `TeamMember` represent the team and roster. Each player has a team-event `TournamentEventEntry` whose
`teamFk` points to that team. A player may be invited to only one team in a team event at a time. Invitation acceptance
and cart/roster commitment are separate state dimensions. Team/member changes are reconciled synchronously during cart
confirmation, discard, and expired-cart cleanup; the old `TeamChangedEvent` registration path is obsolete. Registration
cleanup must remove only team-event entries when removing a team, preserving a player's entries in individual and
doubles events.

### MatchCard is the durable matchup and schedule record

Create one team matchup `MatchCard` per fixture, not one card per group. The card stores both fixture team IDs
(`teamOneFk`, `teamTwoFk`), assigned side (`teamAFk`), both lineup maps (`teamAPlayerSelections`,
`teamBPlayerSelections`), round/division context, and schedule/table assignment. Persist side-specific division indexes
as `teamADivisionIdx` and `teamBDivisionIdx`; they are equal for a Round Robin fixture and can differ in a crossover
round. Do not persist duplicate team names: return transient `teamAName` and `teamBName` in bulk with the match-card
list response, then retain those names in the client match-card cache. This is separate from the player
`profileIdToNameMap`.

The matchup card may exist before either side or lineup is known. Lineups are maps from the division's configured player
letters to profile IDs. Resolve component matches from those maps and format rules; singles store each side's profile ID,
and doubles use the existing semicolon-separated pair of profile IDs. Do not add a second persisted copy of a captain's
choice when the resolved component `Match` already records the resulting players.

### Schedule belongs to the team matchup

Estimate one team matchup duration from its configured component-match lengths and the USATT minimum allowances in the
scheduling SDD. Round the allowance up to 30-minute grid reservations. Reserve the configured number of tables from
the division's `tablesPerTeamMatchup`. A player's personalized schedule finds the player's team from their team event
entry `teamFk`, then returns team matchup cards containing that team ID with their time and table assignments.

Manage Tables filters and bulk actions operate on the selected event/round scope. One Up, One Down, and Round Robin may
all use bulk start when cards are ready; **All Today's Events** disables bulk actions. Team match-card list rows show
both team names, and Round Robin sections use configured division names.

### Side assignment, lineups, and scoring lifecycle

The first accepted side-designation request atomically sets `teamAFk`; later requests cannot replace it. The other team
is Team B. Both captains submit valid lineups for their assigned side. Validate letters against the division format and
players against that team's eligible roster. Resolve match slots only when their participants are known, while keeping
the team matchup and its scheduled reservation intact.

Score entry reuses the existing singles/doubles match-card presentation for component matches. The team result is
derived from component match wins and shown in the Team ranking panel, with the winner first and the score expressed as
matches won. The score-entry screen obtains team names and division labels from the match-card response/cache and
configuration, without per-card name lookups.

### Round Robin team standings

Rank teams independently within each configured division and group, using 2 points for a team-match win, 1 for a played
loss, and 0 for a default loss. A two-team tie is decided by the direct team matchup. A tie of three or more is evaluated
using only matchups among the tied teams, then the team component-match ratio and subsequent tie-breaks. Game and point
ratios aggregate individual component results across the tied-team mini-table; incomplete matches, early-stopped
fixtures, and partial placements follow the team ranking SDD. Final group ranking is triggered when all matchup cards
in that group are complete according to the division's `teamMatchFormat.completionPolicy`. See [Team Round Robin ranking and tie-breaking
SDD](tie-breaking/team-round-robin-ranking-sdd.md) for the algorithm, handling rules, and current Java limitations.

## Recommended implementation order

The order below is a dependency sequence. Finish each foundation and its acceptance gate before integrating the next
dependent feature. Parallel work on isolated documentation or UI artifacts is possible, but the persisted contracts
should be agreed before dependent code is built.

| Order | Feature | Why it comes here | Exit gate before proceeding |
|---:|---|---|---|
| 1 | Event rounds and divisions configuration | Defines the division identity, team format, table count, and instructions used by all later features. | Versioned configuration round-trips; old configurations still load; each team division can be validated and edited with a preset or custom format and table count. |
| 2 | Team registration | Produces teams, eligible rosters, and per-player team event entries needed for team division assignment and draws. | Synchronous idempotent reconciliation covers confirmation, discard, expired-cart cleanup, and team/member event entries; one-team-per-player constraint is enforced. |
| 3 | Draws | Uses configured rounds/divisions and registered teams to create fixtures and extended MatchCards. | Correct team fixtures are generated for supported round types, with team IDs and side-specific division indexes persisted before scheduling. |
| 4 | Scheduling | Adds duration and table/time reservations to generated team matchup cards, based on USATT allowances and division table count. | Team match duration estimates round up to 30-minute grid blocks; assigned tables/time are available to match-card consumers and player schedules. |
| 5 | Manage Tables | Operates on the generated, scheduled cards and their readiness/status. | Event/round filtering, ready-card bulk start/print behavior, and team names in the list work for team rounds while individual-event behavior remains intact. |
| 6 | Matchup selection | Uses the persisted fixture, division format, roster, and scheduled card to collect sides and lineups and resolve component matches. | Atomic first-writer side designation; both valid lineups can be submitted; configured slots resolve to existing Match participants without losing the matchup schedule. |
| 7 | Score entry | Depends on resolved component matches and team identity to show team-oriented selection, match cards, results, and ranking. | Team matchup list and header render from returned names/divisions; component scores use existing entry behavior; matchup result and Team ranking update from component results. |
| 8 | Round Robin team ranking and tie-breaking | Immediately follows score entry and uses the same after-commit `MatchUpdateEvent` trigger as individual tie breaking. Recalculate when all matchup cards in the group are complete; score corrections reevaluate completion and ranking. | Each division/group is ranked by team match points; direct and multi-way ties, ratio handling, incomplete matches, and partial placements follow the team ranking SDD. |

### Sequencing notes

- Draw creation is downstream of both configuration and registration, even though the numbered order lists these as
  consecutive phases.
- Scheduling is initially attached to fixture MatchCards before player lineups are submitted. This permits the event
  schedule and table allocation to exist independently of captain response timing.
- Manage Tables readiness must distinguish a scheduled team matchup from one whose lineups or component matches are
  not yet ready to start. The team matchup selection SDD defines lineup states; the Manage Tables SDD defines its
  operational availability behavior.
- Score entry should consume resolved component matches and the bulk-enriched team names; it must not independently
  reconstruct team identity from player assignments.
- Team Round Robin uses the after-commit match update trigger from individual tie breaking. It recalculates final
  standings after every team matchup card in a group is complete under its division-level completion policy; score
  corrections reevaluate completion and standings before advancement.
- Database migrations and API/DTO changes should follow the same order as the owning data contract. Do not introduce
  separate team-matchup persistence if extending `MatchCard` satisfies the stated contract.

## Cross-cutting acceptance checklist

- A director can configure different formats, table counts, division names, and captain instructions by division.
- A team event registration has one consistent team roster and one correct team event entry for each participating
  player; reconciliation can be safely retried.
- Drawn fixtures retain both team identities and the correct round/division context even before side selection.
- Schedule duration honors the USATT minimum allowance and reserves the configured tables on 30-minute grid blocks.
- Team names and player names are supplied in bulk with the existing match-card response/cache strategy.
- Captain choices are race-safe, lineup validation follows the configured format, and unresolved participants are not
  treated as scoreable player matches.
- Manage Tables and score entry present the same persisted matchup identity and schedule throughout the lifecycle.
- Team scoring derives from component match results and does not overwrite individual match scores or unrelated event
  entries.
- Team Round Robin rankings aggregate all relevant matchup cards by division and group and explain each tie-break step.

## Scope boundary

This overall SDD coordinates the team-event work described above. Detailed format JSON, registration transition tables,
draw algorithms, duration formulas, button states, screen layout, and score-entry rendering remain in their linked
feature SDDs. Any change to a shared contract in this document should be reflected in the owning feature SDD and its
implementation plan before implementation proceeds.
