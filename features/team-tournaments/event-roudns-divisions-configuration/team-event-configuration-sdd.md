# Team Event Configuration: Spec Driven Development

## Status

Proposed. This document defines the first implementation slice: configuring team match formats as part of each team
division and stage settings as part of each round in the Rounds & Divisions editor. Generating team draws and team match cards are later slices.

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
The team rating is separate from the individual rating shown for each roster member and from match results. This
section specifies the existing formula and does not add a new rating method.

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
- Changing team registration, team fee, eligibility, or team rating calculation behavior.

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

Extend team rounds with an inclusive `endDay` and a `teamDivisionDistribution` setting:

| Property | Meaning |
|---|---|
| `day` | First day on which this round's match cards may be scheduled. Reuse the existing round day property, stored as a 1-based tournament-day ordinal. |
| `endDay` | Last eligible tournament day, inclusive, stored as a 1-based tournament-day ordinal. Defaults to `day`, so existing and same-day rounds remain single-day. |
| `teamDivisionDistribution` | Team Distribution Method for initial rating-based allocation: `BALANCED` (default) or `COMPRESSED`. |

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
  "day": 2,
  "endDay": 3,
  "teamDivisionDistribution": "BALANCED"
}
```

The **Team Distribution Method** selector and day range belong in the team **Edit Round Settings** dialog, on separate
rows: Round Name and Team Distribution Method on the first row; Start Day, Round Start Time, and End Day on the second.
Show the distribution setting for team rounds that allocate teams into divisions; it is inapplicable to a round whose
entrants are entirely determined by feeder placements. Keep the existing division-level Snake/Division setting for
distributing teams among Round Robin groups; it is independent of division-size allocation.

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
| `teamsToSeed` | Number of teams directly seeded into separate groups, following the individual/doubles behavior. |
| `teamsToAdvance` | Number of teams advancing from each group to a later stage. |
| `previousDivisionIdx` | The one source division in the immediately preceding round. |
| `previousRoundTeamRankingStart`, `previousRoundTeamRankingEnd` | Inclusive finishing-position range selected from every Round Robin group in the source division. |

Derive the number of Round Robin groups from the assigned team count and `teamsPerGroup`; do not add a separate group
count field. For example, 14 teams with `teamsPerGroup: 7` form two groups. A division of eight teams with
`teamsPerGroup: 4` forms two groups of four. Distribute entrants as evenly as possible when the count is not divisible
by the group size, using the selected draw method.

The division's `drawMethod` controls only how teams are distributed among Round Robin groups after feeder placements
are resolved:

- **Snake:** sort by team rating, then serpentine-distribute the ordered teams among groups to balance ratings. For
  example, with 16 teams and two groups of eight, alternate group direction for each seed row.
- **Division:** sort by team rating and fill one group at a time with consecutive rating positions (for example,
  ranks 1–8 in Group 1 and 9–16 in Group 2).

Do not use this field to control crossover placement or round type. For team division editing, show only Snake and
Division as Round Robin group methods: `BY_RECORD` is not implemented for team draws, and single elimination is chosen
as the round stage rather than as a group draw method.

For a later-round feeder, the destination division selects one source division and a rank range. Apply that same rank
range to **every group** in the selected source division. For example, if the source division has four groups, selecting
ranks 1–2 feeds eight teams into the destination division. Different destination divisions may select separate,
non-overlapping ranges from the same source division. Validate that feeder ranges do not duplicate teams or leave
qualifiers unintentionally unassigned. Selecting multiple different source divisions into one destination division is
not part of this configuration slice.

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
General Information. Do not add a separate Team Configuration tab solely for match sequences.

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
draw method, and prior-round feeder placement on General Settings, and team-match rules on Match Format. For a feeder, show the
source division plus ranking start/end fields. The rank range applies to every group in that source division. Preserve
the existing round dialog unchanged for individual events.

Keep the per-slot game setting as the only team-event source for individual singles and doubles match length. Do not
use the existing division-level number-of-games selector to set a team match's individual-match length. Round and
division table, points, and scheduling controls remain separate from team-match slot game length.

For team events, add a quick-start flow in Rounds & Divisions that can create a preliminary sequence and final stage.
Offer common templates such as One Up, One Down, One Up and One Down, and Round Robin; applying a template creates
editable rounds and initializes each round's settings. Directors can also start with manually configured rounds.
When the event entry type is Team, show team-specific quick-start choices and hide the existing individual/doubles
templates (Standard Progression, Giant Round Robin, and Single Elimination). Let the director choose a final stage,
such as Division Round Robin, Round Robin Groups, Single Elimination, or no final stage, and offer a start-empty path
for manual setup.

### Draw-stage configuration & Preliminary Round Rules

Continue using the existing Rounds & Divisions tab to configure stages. Team events need to support at least two
distinct ways to form divisions:

1. **Rating-based divisions (direct division draw):** Rank all registered teams using the event's configured team rating
   calculation, then split the ordered list into consecutive divisions.
2. **Preliminary finish-based events (guide model):** Draw teams into preliminary round robin groups, then place teams
   into Championship/Class A/Class B based on finishing positions.

### Team division placement and prior-round assignments

For the first preliminary round, assign teams to divisions by team rating and configured division capacity. Each division has a configurable **Tables per Team Matchup** value, defaulting to 2, which controls how many tables are assigned to every matchup involving teams in that division. Generate
each crossover matchup from the teams' current division positions. After each upset, immediately swap the two teams'
division assignments, then order teams in each affected division by team rating before generating the next matchup in
that phase. The next matchup therefore uses the post-swap rosters. Do not run a separate record-based division draw or
recalculate division membership from match records; the completed upset swaps already determine membership. The
crossover direction (Up or Down) is configured separately from division placement.

The generic `BY_RECORD` enum and UI choice are present in the singles/doubles configuration, but the draw generator
factory currently returns no generator for that value. Do not expose it as a team division draw method in this design.
Team rounds should show the initial rating placement when relevant and, for later crossover rounds, identify that they
use the current division assignments from the prior round, including applied swaps. Keep this placement source distinct
from round type and crossover direction.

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
4. A destination division can select one prior source division and an inclusive rank range applied to every group in
   that source division. Different destination divisions can consume non-overlapping finishing ranges.
5. A team Round Robin division can choose Snake or Division group placement using its `drawMethod`; this does not
   change crossover placement or round type.
6. A team round's inclusive `day` to `endDay` window allows its match cards to be scheduled across multiple tournament
   days; existing rounds default to a one-day window.
7. Initial rating-based division allocation supports balanced sizes and fill-to-capacity sizing; this does not change
   group size, group placement method, or feeder-derived entrants.
8. A team-event quick-start can create one or more editable preliminary rounds and a final round; manual round
   configuration remains available.
9. The preliminary draw setup supports Snake placement across division rows.
10. Up and Down crossover play is stored and executed as separate ordered rounds. Selecting the One Up and One Down
   quick-start creates two rounds, Down first and Up second.
11. Matchups in Up and Down rounds pair teams directly above or below in the snake grid.
12. The Down Round resolves division movement and updates placements before the Up Round pairings are generated.
13. The Down Round lets the director specify a top-division bye count; with 8 teams in Division A, a count of 4 gives A1–A4 byes, and the preview shows the corresponding unmatched Division B positions.

## Source material

- `../usatt_2016_tournament_guide_chapter_6.md` — draw methods and elimination stages.
- `../usatt_2016_tournament_guide_chapter_7.md` — round robin structure, advancement, and tie breaking.
- `../usatt_2016_tournament_guide_chapter_8.md` — team sizes, five match formats, team stages, seeding, carry-over,
  scheduling, and announced rules.
- Current event editor: `../../../client/src/app/tournament/tournament-config/tournament-event-config`.
- Current event model/configuration: `../../../client/src/app/tournament/tournament-config/tournament-event.model.ts` and
  `model/tournament-event-configuration.model.ts`.
- Current stage models: `../../../server/src/main/java/com/auroratms/event/TournamentEventRound.java`,
  `TournamentEventRoundDivision.java`, `TournamentRoundsConfiguration.java`, and client equivalents under
  `client/src/app/tournament/tournament-config/model/`.
- Current quick-start and configured round/division layouts:
  `../../../client/src/app/tournament/tournament-config/event-rounds-divisions-config`.
