# Team Event Configuration: Spec Driven Development

## Status

Proposed. This document defines the first implementation slice: configuring team match formats as part of each team
division and stage settings as part of each round in the Rounds & Divisions editor. Generating team draws and team match cards are later slices. The [Team event eligibility settings mockup](team-event-eligibility-settings-mockup.html) shows the event-level eligibility checker control.

## Problem

Team entry is supported for tournament events, including a minimum and maximum roster size and team rating calculation.
The rounds editor does not yet describe how two teams play their team match. Draw generation will need this information
on each configured team division to generate the correct team-vs-team fixture and ordered individual matches within it.
Different divisions may use different formats within the same round.

Team rounds also define the inclusive day range on which their match cards may be scheduled. When initial team
placements are allocated across multiple divisions, the round can request balanced division sizes or fill divisions
to capacity before starting the next one.

## Team rating calculation: Sum of top 3 players

The existing **Sum of top 3 players** calculation sets a team's rating from the player ratings in its registered
roster. Use every member in the team roster, not only players selected for a particular team-match lineup. Sort the
member ratings from highest to lowest and sum the first three, or all available ratings if the roster has fewer than
three members:

Let `k = min(3, rosterSize)`. Then `teamRating = sum(sortedMemberRatings[i])` for `i` from `0` through `k - 1`.

Use the ratings as stored, without averaging or rounding. A rating of zero contributes zero; it is not removed before
selecting the top three. An empty roster calculates to zero. For example, member ratings `850, 810, 758, 720, 0` sort
to `850, 810, 758, 720, 0`, so the team rating is `850 + 810 + 758 = 2,418`. A two-player roster rated `850` and
`810` has a team rating of `1,660`.

The client currently calculates this value in `TeamRatingCalculator` and includes it in the team data. Java stores the
calculation-method selection on the event and the resulting `teamRating` on the team; the team division draw generator
sorts by that stored value. No Java service that recalculates the team rating from roster member ratings was found.
The team rating is separate from the individual rating shown for each roster member and from match results.

The **Team Rating Calculation** selector on General Information offers these choices:

| Choice | Event team rating |
|---|---|
| **Average of All Players** | Average every active roster member's rating. |
| **Sum of top 3 players** | Sum the three highest active roster ratings, or all available ratings if fewer than three. |
| **Sum of top 2 players** | Sum the two highest active roster ratings, or all available ratings if fewer than two. |
| **JOOLA algorithm** | Calculate JOOLA qualifying and seeding values using the roster-size formulas below; use the seeding rating as the event's `teamRating`. |

The JOOLA algorithm is a rating-calculation choice, separate from the **Team Eligibility Checker**. The checker decides
whether the roster is eligible; the rating calculation supplies the event team rating used for display and seeding.
When JOOLA calculation is selected, calculate the qualifying value from ratings on the tournament eligibility date and
the seeding value from the independently configured seeding date. Do not substitute the qualifying value for the
seeding value or overwrite individual member ratings.

The **Sum of top 3 players** value is not the JOOLA qualifying rating described in the
[Ratings Eligibility Rechecks and Notifications SDD](../../ratings-eligibility-notifications/ratings-eligibility-notifications-sdd.md).
The Team Eligibility Checker is also event-level. For the combined-rating upper-bound checker, use the selected event
Team Rating Calculation and the tournament eligibility date. The JOOLA checker uses the tournament eligibility date
for qualifying ratings and the separately configured seeding date for seeding ratings. Keep these two configuration
choices independent: selecting the JOOLA rating calculation does not automatically turn on JOOLA eligibility checks.

The tournament director's guide (USATT 2016 Tournament Guide, Chapters 6–8) describes five standard formats. It also
allows organizers to define any other team size or match format, provided the details are announced to entrants. Team
roster size is distinct from the number of players required to play a team match.

## Goals

- Let a tournament director select any of the five guide formats independently for each team division.
- Let the director define a custom format without requiring a new software release for each variant.
- Make roster size, match lineup size, match order, match types, and team victory conditions explicit and reviewable.
- Preserve and extend the existing event rounds and divisions configuration for preliminary stages and final divisions,
  with team match format settings owned by each team division.
- Support direct rating-based team divisions, assigning successive rating bands to divisions (for example, Division A
  contains the top 8 teams, Division B the next 8).
- Keep the configuration understandable in the entry-facing event details so captains know the method of play before
  competition starts.

## Out of scope

- Generating team draws, team-vs-team schedules, or individual match cards.
- Entering team lineups or scores, deciding team-match results, rating submission, or tie-breaking.
- Automatically designing preliminary/final stages from the number of registered teams.
- Changing team registration or team fee. Team rating eligibility is specified in the
  [Ratings Eligibility Rechecks and Notifications SDD](../../ratings-eligibility-notifications/ratings-eligibility-notifications-sdd.md).

## Guide-derived standard formats

The format selector must offer these five named presets plus **Custom**. All presets and Custom use the same underlying
format configuration shape and persist the resolved values (ordered match slots, participants, per-slot individual
match length, team win condition, completion policy, and instructions). A preset is a named starting configuration
that populates this shared shape; it is not a separate hard-coded format representation. Directors can edit any preset,
after which it is treated as Custom while retaining all values. This makes every preconfigured format a special case of
Custom and permits future formats without changing the data model.

| Preset                                              | Match roster                                                              | Ordered matches                                           | Team win condition               |
|-----------------------------------------------------|---------------------------------------------------------------------------|-----------------------------------------------------------|----------------------------------|
| 2-player, best of 5 (4 singles + 1 doubles)         | 2 lineup players per side; captain selects doubles pair from roster      | A vs X, B vs Y, doubles, A vs Y, B vs X                    | First to 3 individual match wins |
| 3-player World Team, best of 5 (5 singles)          | 3 players per side; A and B play twice, C once                           | A vs X, B vs Y, C vs Z, A vs Y, B vs X                     | First to 3 wins                  |
| 3-player Olympic, best of 5 (4 singles + 1 doubles) | 3 players per side; doubles includes C/Z and one of A/B / X/Y             | A vs X, B vs Y, doubles, non-doubles A/B vs Z, C vs non-doubles X/Y | First to 3 wins             |
| 3-player, best of 7 (6 singles + 1 doubles)         | 3 singles players plus a doubles pair; pair may include roster alternates | A vs Y, B vs X, C vs Z, doubles, A vs X, C vs Y, B vs Z  | First to 4 wins                  |
| 3-player, best of 9 (Classic Swaythling Cup; 9 singles) | 3 players per side                                                     | A vs X, B vs Y, C vs Z, B vs X, A vs Z, C vs Y, B vs Z, C vs X, A vs Y | First to 5 wins |

These are the guide's prescribed match orders (Chapter 8, Sections 14–18). The letters identify lineup positions,
not registered players. Doubles match slots use captain-selected pairs where the guide leaves the pair choice open.
For the Olympic format, the final two singles slots are determined by who played doubles: the non-doubles A/B player
faces Z, then C faces the non-doubles X/Y player.

All listed individual matches default to best of 5 games (first to 3 games). The director can change the game length
for each individual match slot independently, so a team match can mix lengths (for example, best of 5 for singles and
best of 3 for doubles). The guide's 2-player format also permits an
option to stop once a team reaches 3 wins or to complete all five matches; capture this as a completion policy. For
other formats, the standard policy is to stop when the team win condition is reached, with the custom editor allowing a
different policy.

The 2-player and Olympic formats include a doubles match. The 7-match format permits a doubles pair made up of singles
players or separate roster members. Presets initialize the participant choice type and eligible role set on each match
slot. Custom configuration uses these same per-slot controls to specify fixed roles, captain-selected roles, and
non-doubles players; do not add a separate doubles-participation setting that can conflict with slot configuration.

## Proposed team round configuration

Extend team rounds with a `teamRoundFormat`, an inclusive `endDay`, and a `teamDivisionDistribution` setting:

| Property | Meaning |
|---|---|
| `teamRoundFormat` | Stage's matchup format, stored on the round because it controls how that stage's team matchups are generated. Supported formats include legacy `NEIGHBORING_SEEDS_PRELIMINARY`, `NEIGHBORING_SEEDS_BELOW`, `NEIGHBORING_SEEDS_ABOVE`, `NEIGHBORING_SEEDS_BELOW_AND_ABOVE`, `CROSSOVER_UP`, `CROSSOVER_DOWN`, `CROSSOVER_UP_AND_DOWN`, `ROUND_ROBIN`, and `SINGLE_ELIMINATION`. |
| `pairingSpots` | Number of positions matched in each configured direction for crossover or Neighboring Seeds rounds. Allow only 1 or 2; a legacy `NEIGHBORING_SEEDS_PRELIMINARY` round defaults to 2 spots above and below. |
| `preliminaryGroupCount` | Number of temporary groups used by a `NEIGHBORING_SEEDS_PRELIMINARY` round. It is independent of the later division count. |
| `preliminaryTeamsPerGroup` | Maximum group size for a Neighboring Seeds round. When the number of teams does not divide evenly, distribute the remainder using the selected preliminary group distribution. |
| `preliminaryGroupDistribution` | How to split teams of unequal group sizes. `BALANCED` keeps group sizes within one team; the 2025 JOOLA example uses this behavior. |
| `preliminaryGroupPlacementMethod` | Initial assignment method for temporary groups. `RATING_TIERS` distributes successive rating bands with an alternating snake direction; state-conflict adjustments may swap teams only at the same seed position across groups. Persist the reviewed group and seed assignment as a draw snapshot. |
| `day` | First day on which this round's match cards may be scheduled. Reuse the existing round day property, stored as a 1-based tournament-day ordinal. |
| `endDay` | Last eligible tournament day, inclusive, stored as a 1-based tournament-day ordinal. Defaults to `day`, so existing and same-day rounds remain single-day. |
| `teamDivisionDistribution` | Team Distribution Method for initial rating-based allocation: `BALANCED` (default) or `COMPRESSED`. |

Add a **Round Format** dropdown to the team Edit Round Settings dialog. Offer **Crossover Up**, **Crossover Down**,
**Crossover Up and Down**, **Neighboring Seeds Below**, **Neighboring Seeds Above**, **Neighboring Seeds Below and Above**,
**Round Robin**, and **Single Elimination**. Show one shared **Spots per direction** control with values 1 and 2 for the
crossover and Neighboring Seeds choices; disable it for Round Robin and Single Elimination while keeping it visible.
Persist the selected format and
`pairingSpots`. The choices represent different structures, not variations of one draw algorithm:

| Round format | Team placement and matchup scope | Default screen label |
|---|---|---|
| `NEIGHBORING_SEEDS_PRELIMINARY` | Temporary preliminary groups; each team plays nearby seeds within its own group. | **Neighboring Seeds (2 Above, 2 Below)** |
| `NEIGHBORING_SEEDS_BELOW` | Match each team with the configured number of lower neighboring seeds in its temporary group. | **Neighboring Seeds Below** |
| `NEIGHBORING_SEEDS_ABOVE` | Match each team with the configured number of higher neighboring seeds in its temporary group. | **Neighboring Seeds Above** |
| `NEIGHBORING_SEEDS_BELOW_AND_ABOVE` | Match each team with the configured number of neighboring seeds above and below in its temporary group. | **Neighboring Seeds Below and Above** |
| `CROSSOVER_UP` | Cross-division matchups in the Up direction using the configured number of positions. | **Crossover Up** |
| `CROSSOVER_DOWN` | Cross-division matchups in the Down direction using the configured number of positions. | **Crossover Down** |
| `CROSSOVER_UP_AND_DOWN` | Cross-division matchups in both directions using the configured number of positions per direction. | **Crossover Up and Down** |
| `ROUND_ROBIN` | Full round robin within the configured division groups. | **Round Robin** |
| `SINGLE_ELIMINATION` | Elimination bracket fed by the configured advancement placements. | **Single Elimination** |

The neighboring-seed format is a preliminary-group option, not a division crossover and not a complete round robin. Preliminary groups are temporary pools whose standings can feed later competition divisions. A preliminary group is distinct from a Round Robin group configured inside a later division. Configure preliminary group count, maximum size, and group distribution separately from `teamRoundFormat`; do not reuse the division's `teamsPerGroup`.

This neighboring-seed rule is derived from the supplied 2025 JOOLA results, not prescribed by the USATT guide. A tournament using it should publish the matchup and advancement rules to entrants.

For `NEIGHBORING_SEEDS_PRELIMINARY`, first remove any teams reserved as direct seeds by the configured destination Round Robin divisions. Sort the remaining teams by the configured event team rating, highest to lowest, and divide them into consecutive rating bands whose size is the preliminary group count. Assign each band one team per group, alternating direction: the first band goes Group 1 to Group N, the second Group N to Group 1, and continue reversing direction for every band. A final partial band follows its alternating direction and assigns at most one additional team to each group; distribute any remainder so group sizes differ by at most one. This gives each preliminary group a team from each rating band. The teams' seed positions within each group follow the rating-band order.

After the snake assignment, run the existing state-conflict resolution logic constrained to same-position swaps across different groups. A candidate swap exchanges the teams occupying the same seed position in two groups; it must preserve group sizes and rating-band membership and reduce or resolve a shared-state conflict. Do not move a team to another seed position, and do not apply club-based conflict checks in this preliminary workflow. Keep any unresolved conflicts visible for director review. Persist the resulting group and seed assignments before generating matchups.

For a Neighboring Seeds group with `N` teams, use `pairingSpots` (1 or 2) and the selected direction to determine opponents. **Below** pairs seed `i` with valid positions `i+1` through `i+pairingSpots`; **Above** pairs it with `i-1` through `i-pairingSpots`; **Below and Above** applies both ranges. The legacy `NEIGHBORING_SEEDS_PRELIMINARY` format is equivalent to Below and Above with two spots. Generate one team matchup for each unique qualifying pair. Teams near group ends consequently play fewer matches. Generate each fixture once; do not store a duplicate opponent-list entry as another matchup. With two spots in both directions, this produces `2N - 3` matchups for groups of at least two teams: 21 for 12 teams and 23 for 13 teams.

### 2025 JOOLA preliminary-group evidence

The supplied 2025 Phase 1 results contain 16 groups and 199 teams: Groups 1–7 have 13 teams each, and Groups 8–16 have 12 each. This is a balanced split for 199 teams in 16 groups with a maximum size of 13: seven groups receive the extra team. The matrices contain 350 distinct team matchups, exactly `7 * 23 + 9 * 21`, and the matchups follow the one-or-two-neighbor rule within each group. Use this as a generation consistency check, not as a fixed group count for other events.

The team roster ratings and group positions strongly suggest a rating-tiered, snake-style group draw: for 196 of the 199 listed team positions, a team's overall rating rank among the preliminary entrants falls in the 16-team rating band corresponding to its row position in the group matrix. Within each band, observed group numbers generally alternate forward and reverse across adjacent bands. The roster has 203 teams; its four highest-rated teams are absent from the preliminary groups and appear in Division 1, consistent with direct seeding that bypasses preliminaries. Some band assignments depart from a strict snake and include same-band group exchanges, consistent with state-conflict adjustments. The files do not include the original draw or a movement log, so this is evidence for a snake baseline with adjustments, not proof of JOOLA's exact process. For new events, `RATING_TIERS` uses the explicit alternating snake rule below and allows same-position state-conflict swaps. Store the resulting team-to-group and seed-order snapshot; allow the director to review and manually adjust it before generating matchups.

The supplied team-rating list does not exactly reproduce every group position: for example, in Group 5 it lists AYTTOWestford at rating 1,576 before MDTTC 7 at 1,749, and the analysis finds three group-position/rating-band exceptions. Therefore, a saved JOOLA group order must not be silently rebuilt from current ratings. For new events, use the configured rating-tier distribution to propose groups, then persist the reviewed group assignment and seed order.

The source files do not contain a complete preliminary standings-to-division assignment audit. They list 199 Phase 1 teams but 203 teams in the later division round-robin sheets. The four highest-rated teams' direct placement in Division 1 is observable, but the other teams' full preliminary finish-to-division mapping is not. Do not infer or hard-code that remaining mapping from these files. The director must configure how preliminary group finishing positions feed later divisions; preliminary standings themselves remain available as feeder inputs.

For `CROSSOVER_UP` and `CROSSOVER_DOWN`, keep the existing cross-division placement and matchup behavior. These are separate rounds from preliminary-group play; their Up/Down direction is not the “above/below” seed-neighbor rule. The director may configure a sequence such as Down then Up as two separately ordered rounds.

In the editor, show the weekday names derived from the tournament's actual dates, such as **Saturday** and **Sunday**.
Map those labels to the existing 1-based tournament-day ordinals in configuration; do not persist weekday names or
calendar dates. When a team round is created, initialize `endDay` to the selected `day`. A round therefore remains a
single-day round unless the director extends its End Day.

`BALANCED` divides entrants as evenly as possible across the configured divisions; division sizes differ by at most one.
For 250 teams, 16 divisions, and a capacity of 16, this produces ten divisions of 16 and six divisions of 15.
`COMPRESSED` fills each division in order to its configured capacity before starting the next, maximizing the number
of full divisions; with the same inputs, this produces fifteen divisions of 16 and one division of 10. The strategy
applies to initial rating-based allocation only. It does not change the Round Robin group size, the division's
`drawMethod`, or feeder placements derived from prior-round results. If a round is fed from a prior round, the feeder
ranges determine its entrants and this allocation strategy does not repartition them.

The `day`–`endDay` range determines which daily Manage Tables schedules may offer the round's not-yet-scheduled team
matchup cards. It does not assign all cards to one day: each team matchup card records its actual scheduled `day`, start
time, and assigned tables. A card may be assigned on any eligible day in the inclusive range. `endDay` defaults to
`day` when loading older configurations. The tournament's day numbers remain relative to its start date, so moving the
tournament dates does not require editing round settings. Daily table operating hours and availability are handled by
the scheduler for the selected day.

Example round fields:

```json
{
  "roundName": "Championship Round Robin",
  "ordinalNum": 3,
  "teamRoundFormat": "ROUND_ROBIN",
  "day": 2,
  "endDay": 3,
  "teamDivisionDistribution": "BALANCED"
}
```

Example neighboring-seed preliminary round:

```json
{
  "roundName": "Preliminary Groups",
  "ordinalNum": 1,
  "teamRoundFormat": "NEIGHBORING_SEEDS_PRELIMINARY",
  "preliminaryGroupCount": 16,
  "preliminaryTeamsPerGroup": 13,
  "preliminaryGroupDistribution": "BALANCED",
  "preliminaryGroupPlacementMethod": "RATING_TIERS",
  "day": 1,
  "endDay": 1
}
```

The **Round Format** dropdown, preliminary-group controls, **Team Distribution Method** selector, and day range belong in the team **Edit Round
Settings** dialog. The desktop dialog is 710 px wide and uses a shared three-column grid. Use three control rows: Round
Name in column one and Team Distribution Method across columns two and three on the first row; Start Day, Round Start
Time, and End Day in columns one, two, and three on the second; Round Format across columns one and two and **Spots per
direction** in column three on the third. Keep Spots visible for every format, enable it for crossover and Neighboring
Seeds formats, and disable it for Round Robin and Single Elimination. Show the distribution setting for team rounds that allocate teams into divisions; it
is inapplicable to a round whose entrants are entirely determined by feeder placements. Keep the existing
division-level Snake/Division setting for distributing teams among Round Robin groups; it is independent of
division-size allocation.

## Proposed division configuration model

Add a versioned `teamMatchFormat` object, separate team division capacity and group size settings, feeder placement
settings, `tablesPerTeamMatchup`, and `captainInstructions` to each team division in the existing rounds/divisions
configuration. Division capacity governs rating divisions and crossover placement; `teamsPerGroup` governs how the
teams assigned to a Round Robin division are divided into groups. This keeps matchup rules and instructions with the
division they govern and allows divisions in the same round to use different formats. Existing divisions with no
team-only values continue to load.

Conceptual shape:

```json
{
  "rounds": [
    {
      "name": "Division Round Robin",
      "divisions": [
        {
          "name": "Division B",
          "tablesPerTeamMatchup": 2,
          "captainInstructions": "Captains submit their singles order before the team match.",
          "teamMatchFormat": {
            "version": 1,
            "preset": "OLYMPIC_3_PLAYER_BEST_OF_5",
            "playersRequiredPerTeam": 3,
            "matches": [
              {
                "sequence": 1,
                "type": "SINGLES",
                "bestOfGames": 5,
                "sideAPlayers": [{"choiceType": "FIXED", "roles": ["A"]}],
                "sideBPlayers": [{"choiceType": "FIXED", "roles": ["X"]}]
              },
              {
                "sequence": 2,
                "type": "SINGLES",
                "bestOfGames": 5,
                "sideAPlayers": [{"choiceType": "FIXED", "roles": ["B"]}],
                "sideBPlayers": [{"choiceType": "FIXED", "roles": ["Y"]}]
              },
              {
                "sequence": 3,
                "type": "DOUBLES",
                "bestOfGames": 5,
                "sideAPlayers": [{"choiceType": "FIXED", "roles": ["C"]}, {"choiceType": "CAPTAIN_CHOOSES", "roles": ["A", "B"]}],
                "sideBPlayers": [{"choiceType": "FIXED", "roles": ["Z"]}, {"choiceType": "CAPTAIN_CHOOSES", "roles": ["X", "Y"]}]
              },
              {
                "sequence": 4,
                "type": "SINGLES",
                "bestOfGames": 5,
                "sideAPlayers": [{"choiceType": "NON_DOUBLES_PLAYER", "roles": ["A", "B"], "sourceMatchSequence": 3}],
                "sideBPlayers": [{"choiceType": "FIXED", "roles": ["Z"]}]
              },
              {
                "sequence": 5,
                "type": "SINGLES",
                "bestOfGames": 5,
                "sideAPlayers": [{"choiceType": "FIXED", "roles": ["C"]}],
                "sideBPlayers": [{"choiceType": "NON_DOUBLES_PLAYER", "roles": ["X", "Y"], "sourceMatchSequence": 3}]
              }
            ],
            "teamWinsRequired": 3,
            "completionPolicy": "STOP_ON_DECISION"
          }
        }
      ]
    }
  ]
}
```

`matches` is an ordered list of match slots. Each slot includes `bestOfGames`, the odd number of games for its
individual singles or doubles match (for example, 3, 5, 7, or 9). This is configured per slot, not at team-match or
team-match level. A preset initializes every slot to best of 5 games; directors may edit slots independently. Division
settings control tables per team matchup and do not override match game length. Each side's
participants are structured entries with a `choiceType` and editable `roles` list. `FIXED` uses the listed role;
`CAPTAIN_CHOOSES` lets the captain choose one role from the list when submitting the lineup; and `NON_DOUBLES_PLAYER`
uses the listed role not selected for the referenced doubles match, identified by `sourceMatchSequence`. In the
Olympic example, the doubles slot requires fixed roles C and Z plus a captain choice from A/B and X/Y; the later
singles slots use the non-doubles role from each pair. The UI can show role lists as slash-separated text such as
`A/B`, while the configuration stores them as arrays for reliable parsing. For custom formats, the UI must support
adding, removing, reordering, and editing slots, and assigning each side's participant choice type and role list.
The model should allow a match sequence to reference a player in multiple slots.

### Team Round Robin group size and feeder placement

Use team-specific properties instead of reusing the player-named properties from individual/doubles divisions:

| Property | Meaning |
|---|---|
| `teamDivisionCapacity` | Number of teams assigned to a rating division for crossover stages. It is separate from Round Robin group size. |
| `teamsPerGroup` | Maximum number of teams in one Round Robin group within this division. |
| `drawMethod` | Round Robin group placement method: `SNAKE` or `DIVISION`. Reuse the existing division property; do not add a duplicate team-only field. |
| `teamsToSeed` | Number of highest-rated event teams that bypass preceding preliminary play and are directly seeded into separate Round Robin groups in this division. |
| `teamsToAdvance` | Number of teams advancing from each group to a later stage. |
| `previousRoundIdx` | The source round in the ordered rounds configuration. |
| `previousPoolType` | Source pool kind: `PRELIMINARY_GROUPS` or `DIVISION_ROUND_ROBIN`. |
| `previousDivisionIdx` | Source competition division when `previousPoolType` is a division; omitted for temporary preliminary groups. |
| `previousRoundTeamRankingStart`, `previousRoundTeamRankingEnd` | Inclusive finishing-position range applied to every group in the selected source pool. |

Derive the number of Round Robin groups from the assigned team count and `teamsPerGroup`; do not add a separate group
count field. For example, 14 teams with `teamsPerGroup: 7` form two groups. A division of eight teams with
`teamsPerGroup: 4` forms two groups of four. Distribute entrants as evenly as possible when the count is not divisible
by the group size, using the selected draw method.

When `teamsToSeed` is greater than zero, select that many highest-rated teams from the original event entries using the
event's configured Team Rating Calculation. These teams bypass the preceding preliminary round and enter this division's
Round Robin directly. Place one direct seed in each of the highest-seeded separate Round Robin groups before assigning
preliminary qualifiers. `teamsToSeed` must not exceed the number of Round Robin groups in this division. Exclude direct
seeds from preliminary group assignment and from preliminary feeder counts. The remaining Round Robin places are filled
from the configured preliminary feeder; the number of feeder qualifiers plus direct seeds must equal the division's
configured team count. Persist the selected direct-seed teams and their group assignments in the draw snapshot.

The Round Robin `drawMethod` controls placement of the feeder qualifiers after direct seeds have been placed in separate
groups. It must not put two direct seeds in the same group while another group has none. This allows a division such as
Division 1 to contain the highest-rated directly seeded teams alongside teams that advance from preliminary groups.
For example, four direct seeds and sixteen preliminary qualifiers can form four Round Robin groups of five, with one
direct seed and four qualifiers in each group.

The division's `drawMethod` controls only how teams are distributed among Round Robin groups after feeder placements
are resolved:

- **Snake:** sort by team rating, then serpentine-distribute the ordered teams among groups to balance ratings. For
  example, with 16 teams and two groups of eight, alternate group direction for each seed row.
- **Division:** sort by team rating and fill one group at a time with consecutive rating positions (for example,
  ranks 1–8 in Group 1 and 9–16 in Group 2).

Do not use this field to control crossover placement or round type. For team division editing, show only Snake and
Division as Round Robin group methods: `BY_RECORD` is not implemented for team draws, and single elimination is chosen
as the round stage rather than as a group draw method.

For a later-round feeder, identify `previousRoundIdx` and `previousPoolType`. The source may be a temporary preliminary
group round or a competition division containing Round Robin groups. For a competition-division source, also identify
`previousDivisionIdx`; for a temporary preliminary-group source, division is not applicable. Apply the configured finish
range to every group in that source pool. Different destination divisions may select separate, non-overlapping ranges
from the same source pool. A destination division may combine direct seeds from the original event entries with
qualifiers from one configured prior-round pool; this is the supported mixed-source case. Combining qualifiers from
multiple prior-round pools in one destination division is not specified. Validate that feeder ranges do not duplicate
teams or leave qualifiers unintentionally unassigned, and account for direct seeds when checking the destination's
configured team count. The 2025 JOOLA files do not identify the full preliminary finish-to-division mapping, so that
mapping must be configured by the director and must not be inferred from those files.

Example: four preliminary groups each contain six teams. Three destination divisions each receive eight teams and form
two Round Robin groups of four:

```json
{
  "roundName": "Final Round Robin",
  "divisions": [
    {
      "divisionIdx": 0,
      "divisionName": "A",
      "teamDivisionCapacity": 8,
      "teamsPerGroup": 4,
      "teamsToSeed": 0,
      "teamsToAdvance": 2,
      "previousRoundIdx": 0,
      "previousPoolType": "DIVISION_ROUND_ROBIN",
      "previousDivisionIdx": 0,
      "previousRoundTeamRankingStart": 1,
      "previousRoundTeamRankingEnd": 2
    },
    {
      "divisionIdx": 1,
      "divisionName": "B",
      "teamDivisionCapacity": 8,
      "teamsPerGroup": 4,
      "teamsToSeed": 0,
      "teamsToAdvance": 2,
      "previousRoundIdx": 0,
      "previousPoolType": "DIVISION_ROUND_ROBIN",
      "previousDivisionIdx": 0,
      "previousRoundTeamRankingStart": 3,
      "previousRoundTeamRankingEnd": 4
    },
    {
      "divisionIdx": 2,
      "divisionName": "C",
      "teamDivisionCapacity": 8,
      "teamsPerGroup": 4,
      "teamsToSeed": 0,
      "teamsToAdvance": 2,
      "previousRoundIdx": 0,
      "previousPoolType": "DIVISION_ROUND_ROBIN",
      "previousDivisionIdx": 0,
      "previousRoundTeamRankingStart": 5,
      "previousRoundTeamRankingEnd": 6
    }
  ]
}
```

Each destination receives two teams from every source group (eight teams total), then creates two groups of four. This
example covers group size and feeder placement only; it does not define the separate Two Up/Two Down movement rules.

The existing `minTeamPlayers` and `maxTeamPlayers` remain the permitted roster range. `playersRequiredPerTeam` describes
the format's starting lineup requirement and should default to the preset's standard minimum. Where doubles may use
alternates, the director can configure whether a pair must come from the lineup or may be selected from the full roster.
Validation must catch an impossible configuration (for example, a required lineup larger than the minimum roster).

The model should also allow optional rules text/instructions so that custom lineup submission, substitutions, rest
intervals, and other announced procedures can be displayed to captains. This first slice stores and displays those
instructions; it does not enforce them during play.

## Rounds & Divisions editor behavior

Keep the existing event tabs and leave Team Rating Calculation, Minimum Team Players, and Maximum Team Players on
General Information. The Team Rating Calculation selector offers **Average of All Players**, **Sum of top 3 players**,
**Sum of top 2 players**, and **JOOLA algorithm**. Add a separate **Team Eligibility Checker** selector with **None**,
**Combined Rating Upper Bound**, and **JOOLA Qualification** choices. These selectors are independent.

For team events, relabel the existing **Maximum Player Rating** field **Maximum Combined Team Rating**. This field
supplies the inclusive limit used by the Combined Rating Upper Bound checker; do not add a second maximum-rating input.
Each division-specific team event has its own limit (for example, 3,000 on **U3000 Teams**). Teams do not select a
registration division in Team Builder. The upper-bound checker uses the selected Team Rating Calculation and the
tournament-level eligibility rating date.

For JOOLA, use the tournament-level eligibility date for qualification and a separately configured **Seeding Rating
Date**. Keep the seeding-date picker visible beside Team Eligibility Checker; disable it when neither the JOOLA
calculation nor JOOLA Qualification checker is selected, rather than hiding it. Show the tournament eligibility date
as read-only context and the JOOLA qualification/spread-cap summary when applicable. Keep these controls at the Team
event level in General Information, separate from each division's Match Format settings. Do not add a separate Team
Configuration tab solely for match sequences.

For team events, configure the **Team Match Format** on each division, not on each round. The division's Match Format
tab offers the five guide presets plus Custom, an ordered editable match sequence, players required per team match,
team win threshold, and completion policy. Each match slot configures its own participant roles and choice types.
General Settings includes tables per team matchup
(default 2) and division-specific captain instructions. Each individual match slot stores its own games setting.
Divisions may use different team-match formats within the same round.

Use a distinct **Edit Team Round Settings** dialog for team rounds rather than adding team-only fields to the current
round dialog, which is designed for singles and doubles events. The team round dialog holds round name, start day, end
day, start time, round type, and—where rating allocation is used—division-size distribution mode. The **Edit Team
Division** dialog holds division capacity, Round Robin group size/advancement,
draw method, and prior-round feeder placement on General Settings, and team-match rules on Match Format. For a feeder, show source round, source pool type, source division when applicable, and ranking start/end fields. The rank range applies to every group in that source pool. Preserve
the existing round dialog unchanged for individual events.

Keep the per-slot game setting as the only team-event source for individual singles and doubles match length. Do not
use the existing division-level number-of-games selector to set a team match's individual-match length. Round and
division table, points, and scheduling controls remain separate from team-match slot game length.

For team events, add a quick-start flow in Rounds & Divisions that can create a preliminary sequence and final stage.
Offer neighboring-seed preliminary groups, One Up, One Down, One Up and One Down, and Round Robin templates; applying
a template creates editable rounds and initializes each round's settings. **Neighboring Seeds (2 Above, 2 Below)**
creates one preliminary-group round using `NEIGHBORING_SEEDS_PRELIMINARY`. One Up and One Down create separate
cross-division rounds using `CROSSOVER_UP` and `CROSSOVER_DOWN`. Directors can also start with manually configured
rounds.
When the event entry type is Team, show team-specific quick-start choices and hide the existing individual/doubles
templates (Standard Progression, Giant Round Robin, and Single Elimination). Let the director choose a final stage,
such as Division Round Robin, Round Robin Groups, Single Elimination, or no final stage, and offer a start-empty path
for manual setup.

### Draw-stage configuration & Preliminary Round Rules

Continue using the existing Rounds & Divisions tab to configure stages. Team events must distinguish temporary
preliminary groups from competition divisions and support these ways of forming later divisions:

1. **Rating-based divisions (direct division draw):** Rank all registered teams using the event's configured team rating
   calculation, then split the ordered list into consecutive divisions.
2. **Preliminary finish-based events (guide model):** Draw teams into temporary preliminary groups, then place teams
   into Championship/Class A/Class B divisions based on finishing positions. The preliminary groups are not the later
   divisions and may use either full round robin or the Neighboring Seeds format.

### Team division placement and prior-round assignments

For a first cross-division crossover round, assign teams to divisions by team rating and configured division capacity.
Each division has a configurable **Tables per Team Matchup** value, defaulting to 2, which controls how many tables are
assigned to every matchup involving teams in that division. Generate each crossover matchup from the teams' current
division positions. After each upset, immediately swap the two teams' division assignments, then order teams in each
affected division by team rating before generating the next matchup in that phase. The next matchup therefore uses the
post-swap rosters. Do not apply this division-swap behavior to Neighboring Seeds preliminary groups: their teams stay
within their preliminary group, and their results contribute to group standings and later feeder placement.

The generic `BY_RECORD` enum and UI choice are present in the singles/doubles configuration, but the draw generator
factory currently returns no generator for that value. Do not expose it as a team division draw method in this design.
Team rounds should show the initial rating placement when relevant and, for later crossover rounds, identify that they
use the current division assignments from the prior round, including applied swaps. Keep this placement source distinct
from round format and crossover direction. Neighboring-seed preliminary rounds show group seed order and temporary
group membership; they do not show competition divisions as the group labels.

#### Cross-Division Preliminary (Snake Placement & Separate Up/Down Rounds)

When setting up preliminary cross-division matchups, teams are placed into divisions using a **Snake
Placement** layout. Up and Down are always stored as separate rounds. A quick-start choice of **One Up and One Down**
creates two rounds in sequence (**Down Round**, then **Up Round**); it does not combine both directions into one round.

##### 1. Snake Placement Grid

Teams are placed into divisions based on overall seed:

- **Division A (Row 1):** Ranked 1 to 8 (left-to-right)
- **Division B (Row 2):** Ranked 9 to 16 (right-to-left)
- **Division C (Row 3):** Ranked 17 to 24 (left-to-right)

![Snake team placement across rating divisions](TeamsSnakePlacement.svg)

##### 2. Matchup Generation Algorithm

Rather than calculating complex positional offset formulas ($8 + 1$), matchups are generated by taking a team's position
in the grid and matching it with the team directly below (Down Round) or directly above (Up Round). The snake
placement naturally enforces inverse-seed pairings (e.g., A1 vs B1 is Seed 1 vs Seed 16; A8 vs B8 is Seed 8 vs Seed 9).

* **Down Round:** Position $p$ in Division $i$ plays the team directly below in Division $i+1$.
* **Up Round:** Position $p$ in Division $i$ plays the team directly above in Division $i-1$.

The Down Round configuration includes **Top Division Byes**, a count the tournament director can set to give the highest-ranked teams in Division A a rest. For example, with 8 teams in Division A, the director can set the count to 4 so positions A1–A4 receive byes and do not play a Down Round match. This setting is a team count, not a percentage, and must be between zero and the top division's team count. Byes are based on positions at the start of the Down Round. With the same-position pairing rule, the corresponding Division B positions are also unmatched in that round; the pairing preview must make this effect visible rather than silently omitting teams or fixtures. Division A has no Up Round opponent, so these configured bye teams do not play either preliminary crossover round unless another stage is explicitly added.

###### Down Round Pairings Diagram

![One Down round matchups](TeamOneDownMatchup.svg)

###### Up Round Pairings Diagram

![One Up round matchups](TeamOneUpMatchup.svg)

These diagrams show the initial position-based matchup pattern. During draw generation and play, create matchups
sequentially. After an upset, update division membership and rating order before generating the next matchup, so later
pairings can differ from the diagram based on earlier results.

##### 3. Phase Execution & Movement Rules

Down and Up rounds are run as separate sequential phases. The **Down Round** is executed first. Its matchups are
generated one at a time from current division positions. After each result, apply any upset swap and re-sort the
affected divisions by team rating before generating the next Down matchup. Once Down is complete, start the **Up Round**
from the resulting division rosters and follow the same one-match-at-a-time swap and resort rule. The placements after
Up determine the teams' divisions in the following Round Robin. Preliminary match scores determine division membership
and do not count as Round Robin standings results.

### Next implementation slice: team rounds and divisions

The next slice addresses team-specific Rounds & Divisions design:

- Providing a team quick-start with One Up, One Down, One Up and One Down (two separate sequential rounds), and Round Robin choices, plus a final-stage choice where applicable.
- Providing a **Neighboring Seeds (2 Above, 2 Below)** preliminary option that creates a `NEIGHBORING_SEEDS_PRELIMINARY` round; keep its temporary preliminary groups distinct from competition divisions.
- Configuring multiple team stages independently.
- Defining Down and Up rounds separately, with Down first and Up pairings based on updated placements.
- Configuring the number of highest-ranked Division A teams that receive a Down Round bye.
- Previewing initial crossover pairing patterns and division round robin group memberships. Generate each later crossover matchup after the preceding result, using updated division rosters.
- Previewing rating order and snake team-to-division assignments before generation.

## Acceptance criteria

1. No separate Team Configuration tab is added solely for match-sequence settings; team rating calculation and
   minimum/maximum roster size remain on General Information.
2. Each team round can independently use one of the five standard formats or a Custom format, with its own ordered
   match sequence, team decision rule, and per-slot game-length settings.
3. Division capacity and `teamsPerGroup` are separate settings: 8 teams with 4 per group produce 2 groups; 14 teams
   with 7 per group produce 2 groups.
4. A destination division can select one prior source round and pool type, a source division when applicable, and an
   inclusive rank range applied to every group in that pool. Different destination divisions can consume
   non-overlapping finishing ranges from the same pool.
5. A team Round Robin division can choose Snake or Division group placement using its `drawMethod`; this does not
   change crossover placement or round type.
6. A team round's inclusive `day` to `endDay` window allows its match cards to be scheduled across multiple tournament
   days; existing rounds default to a one-day window.
7. Initial rating-based division allocation supports balanced sizes and fill-to-capacity sizing; this does not change
   group size, group placement method, or feeder-derived entrants.
8. Each team round stores a `teamRoundFormat`; it distinguishes neighboring-seed preliminary groups, Up/Down crossovers,
   division Round Robin, and single elimination.
9. A Neighboring Seeds round generates one matchup for each pair within the same preliminary group whose seed positions
   differ by one or two. It never generates cross-division matches or changes division membership directly.
10. A team-event quick-start can create one or more editable preliminary rounds and a final round; manual round
   configuration remains available. The preliminary draw setup supports both Neighboring Seeds groups and Snake
   placement for cross-division crossover rounds.
11. Up and Down crossover play is stored and executed as separate ordered rounds. Selecting the One Up and One Down
   quick-start creates two rounds, Down first and Up second.
12. Matchups in Up and Down rounds pair teams directly above or below in the snake grid.
13. The Down Round resolves division movement and updates placements before the Up Round pairings are generated.
14. The Down Round lets the director specify a top-division bye count; with 8 teams in Division A, a count of 4 gives A1–A4 byes, and the preview shows the corresponding unmatched Division B positions.

## Source material

- `../usatt_2016_tournament_guide_chapter_6.md` — draw methods and elimination stages.
- `../usatt_2016_tournament_guide_chapter_7.md` — round robin structure, advancement, and tie breaking.
- `../usatt_2016_tournament_guide_chapter_8.md` — team sizes, five match formats, team stages, seeding, carry-over,
  scheduling, and announced rules.
- `2025 JOOLA Teams data/2025_joola_na_teams_pgroups_phase_1_results.md` and
  `2025 JOOLA Teams data/2025_JOOLA_teams-tournament_teams_and_players.md` — example source for Neighboring Seeds.
- `2025 JOOLA Teams data/2025_JOOLA_rating_upsets_and_placements_analysis.md` — analysis of rating upsets and later
  division Round Robin placements in that event.
- Current event editor: `../../../client/src/app/tournament/tournament-config/tournament-event-config`.
- Current event model/configuration: `../../../client/src/app/tournament/tournament-config/tournament-event.model.ts` and
  `model/tournament-event-configuration.model.ts`.
- Current stage models: `../../../server/src/main/java/com/auroratms/event/TournamentEventRound.java`,
  `TournamentEventRoundDivision.java`, `TournamentRoundsConfiguration.java`, and client equivalents under
  `client/src/app/tournament/tournament-config/model/`.
- Current quick-start and configured round/division layouts:
  `../../../client/src/app/tournament/tournament-config/event-rounds-divisions-config`.
