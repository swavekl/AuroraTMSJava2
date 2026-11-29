# Team Round Robin Ranking and Tie-Breaking SDD

## Purpose

Specify how teams are ranked within each Round Robin group in a team event. A division may contain more than one group;
each group is ranked independently. One team matchup is one fixture between two teams and is represented by a team
`MatchCard` with component singles and/or doubles matches.

This specification adapts the USATT Tournament Director's Guide, Chapter 7, section 15, as referenced by Chapter 8,
section 14.g. The guide gives individual-event tie rules and says team-event tie breaking uses those procedures, but it
does not fully define how component results inside a team matchup map to every tie-break measure. Agreed behavior and
remaining interpretation decisions are identified separately below.

## Sources and current implementation

- [USATT 2016 Tournament Guide, Chapter 7](../usatt_2016_tournament_guide_chapter_7.md), section 15: group match points
  and multi-way tie procedure.
- [USATT 2016 Tournament Guide, Chapter 8](../usatt_2016_tournament_guide_chapter_8.md), section 14.g: team-event ties
  use Chapter 7 procedures.
- The existing Java [TieBreakingService](../../../server/src/main/java/com/auroratms/tiebreaking/TieBreakingService.java)
  ranks individual players from one round-robin group card. It computes match points, then game and point ratios for
  tied players, and records player advancement. It does not aggregate separate team matchup cards into team standings.

For the individual-event game ratio, the service sums each tied player's games won and games lost against the remaining
tied opponents, then divides the totals. It does not average a ratio calculated separately for each opponent. The team
component-match ratio above follows that same aggregate-then-divide pattern, with component match wins/losses in place
of individual game wins/losses.

The existing player algorithm is a reference for the tie sequence, not a directly reusable team-ranking implementation:
team ranking needs a team identity, a division-and-group scope, and results aggregated from all team matchup cards in that
group.

## Terms and ranking scope

- **Division**: a configured competition class, identified by the round's division index and configured division name.
- **Group**: a Round Robin pool within a division. A division can have multiple groups.
- **Team matchup**: one team-versus-team fixture. Its outcome is derived from the component matches and any defaults.
- **Component match**: a singles or doubles match within one team matchup.
- **Mini-table**: the set of decided team matchups among only the teams still tied at a tie-break step.

## Team matchup completion and ranking trigger

The division's `teamMatchFormat.completionPolicy` determines when each team matchup card is complete. The configuration
offers two behaviors:

- **Stop when decided (`STOP_ON_DECISION`)**: the team matchup is complete when one team reaches the configured
  `teamWinsRequired` from completed component matches.
- **Play all matches**: the team matchup is complete when every configured component match has a completed or defaulted
  result. This corresponds to the configuration option to complete all matches; the serialized value should be the
  division model's defined enum/token.

Calculate the division group's final rank only after **all team matchup cards in that Round Robin group** are complete
under their division's completion policy. Before then, standings may be displayed as provisional but must not be treated
as final or used for advancement. When a score is corrected, defaulted, or invalidated, reevaluate completion for its
card and the group's completion state; recalculate final ranks when every card is complete again.

Rank independently by `(tournament event, round, division, group)`. Never combine teams from different divisions or groups,
even when they share a round. The persisted matchup card must identify both teams and enough round/division/group context
to select the correct ranking scope.

## Team match points

For initial standings, award points from the **team matchup result**, not once for each component singles/doubles match:

| Team matchup result | Winner's match points | Loser's match points |
|---|---:|---:|
| Completed and played | 2 | 1 |
| Lost by default / unplayed or unfinished default | 2 | 0 |
| Not yet decided; fixture is still pending or in progress | No points yet | No points yet |

The first two rows follow Chapter 7's 2 points for a win, 1 for a played loss, and 0 for a default loss. The pending
case is a standings-lifecycle rule: a fixture that has not yet produced a result is not a default. Until all relevant
fixtures are decided, displayed standings are provisional and must not treat pending fixtures as losses.

## Ranking procedure

1. Collect all teams assigned to the target Round Robin division and group.
2. Aggregate decided team matchup results and sort teams by total team match points, descending.
3. A team with a unique total is assigned its position. Process each tied subset separately.
4. For a two-team tie, use the direct team matchup between those two teams. Its winner receives the higher position.
   This is the head-to-head rule from Chapter 7.
5. For a tie of three or more teams, build a mini-table containing only team matchups between teams in that tied subset.
   Recalculate team match points using those fixtures only. Rank teams with distinct mini-table point totals in descending
   order.
6. If the remaining tied subset contains exactly two teams, return to step 4 and use their direct team matchup. If
   three or more teams remain tied on mini-table match points, compare their component-match ratios within that
   mini-table, as described below. Rank distinct ratios from highest to lowest.
7. If a tie remains, apply the aggregate team game ratio and then aggregate team point ratio as defined in this SDD.
   Any positions still tied after the prescribed ratios are determined by lot, consistent with Chapter 7.
8. When a step assigns a position but leaves a subset tied, remove teams whose positions are resolved and restart the
   tie procedure for the remaining tied subset. This follows Chapter 7's instruction to exclude a clearly placed
   competitor and restart the tie-break for the remainder.

## Component-match ratio for a multi-way tie

The team-specific ranking rule uses the component singles/doubles record as the next comparison when tied teams have the
same mini-table team match points. For each team, first add together its component-match wins across all mini-table
fixtures, then add together its component-match losses across those fixtures. Divide the total wins by the total losses
once:

`componentMatchRatio = sum(component matches won) / sum(component matches lost)`

Count decided component matches only in team matchups among the teams still tied. A larger ratio ranks higher. Do not
calculate a separate ratio for each team matchup and average those ratios; do not include component matches played
against teams outside the tied subset.

This is a proposed team-event interpretation of the guide's multi-way match-ratio step. Chapter 7 does not explicitly
state that the component singles/doubles match record inside a team matchup is the intended team equivalent. The
tournament's adopted policy should confirm this mapping before implementation.

### Worked three-team example

Assume teams A, B, and C are in the same Round Robin group and use a format in which the team result can be recorded as
the number of component matches won by each team. Their results are:

| Team matchup | Component matches won | Team-match points |
|---|---:|---:|
| A defeats B | A 5, B 3 | A 2, B 1 |
| B defeats C | B 5, C 4 | B 2, C 1 |
| C defeats A | C 5, A 2 | C 2, A 1 |

**Step 1 — Initial team match points:** Each team has one team-match win (2 points) and one played loss (1 point):

| Team | Total team-match points |
|---|---:|
| A | 3 |
| B | 3 |
| C | 3 |

The group is tied three ways.

**Step 2 — Build the tied-team mini-table:** All three teams are still tied, so include only matchups among A, B, and C.
Those are all three fixtures in this example. Each team still has 3 mini-table match points, so match points do not
separate them.

**Step 3 — Compare component-match ratios:** Add each team's component-match wins across both fixtures it played in
the mini-table, and separately add its component-match losses. Divide the first total by the second:

| Team | Total matches won/lost | Won/lost ratio |
|---|---:|---:|
| A | 7 / 8 | 7 / 8 = 0.875 |
| B | 8 / 9 | 8 / 9 = 0.889 |
| C | 9 / 7 | 9 / 7 = 1.286 |

For each team, these totals include its own component-match results from both fixtures, whether the team won or lost the
overall team matchup. For example, A won 5 component matches against B and 2 against C, for 7 total wins; A lost 3 to B
and 5 to C, for 8 total losses. Under the proposed team-specific rule, the order is **C, B, A** by descending ratio.
Since all three aggregate ratios differ, this example does not reach the game-ratio or point-ratio stages.

This example demonstrates the proposed component-match-ratio step; it does not claim that the guide explicitly defines
that mapping for team events.

### If component-match ratios remain tied: aggregate game ratio

The previous example separates all teams at the component-match ratio stage. To illustrate the next step, consider a
three-team group where the team matchups still form a cycle, but each team matchup ends 5:4 in component matches:

| Team matchup | Component-match result | Individual match game scores (first team's perspective) |
|---|---:|---|
| A defeats B | A 5, B 4 | 1) 3:2; 2) 3:0; 3) 0:3; 4) 1:3; 5) 3:1; 6) 2:3; 7) 3:0; 8) 1:3; 9) 3:2 |
| B defeats C | B 5, C 4 | 1) 3:0; 2) 3:0; 3) 3:0; 4) 3:0; 5) 3:1; 6) 1:3; 7) 1:3; 8) 1:3; 9) 0:3 |
| C defeats A | C 5, A 4 | 1) 3:2; 2) 3:0; 3) 3:0; 4) 3:0; 5) 3:0; 6) 2:3; 7) 0:3; 8) 0:3; 9) 0:3 |

Aggregate component-match wins and losses across each team's two fixtures:

| Team | Total matches won/lost | Won/lost ratio |
|---|---:|---:|
| A | 9 / 9 | 9 / 9 = 1.00 |
| B | 9 / 9 | 9 / 9 = 1.00 |
| C | 9 / 9 | 9 / 9 = 1.00 |

All three teams remain tied, so proceed to the game ratio. Sum each team's individual games won and lost across both
mini-table fixtures, then divide the totals once:

| Team | Total games won | Total games lost | Won/lost ratio |
|---|---:|---:|---:|
| A | 19 (vs B) + 14 (vs C) = **33** | 17 (vs B) + 17 (vs C) = **34** | 33 / 34 = 0.971 |
| B | 17 (vs A) + 18 (vs C) = **35** | 19 (vs A) + 13 (vs C) = **32** | 35 / 32 = 1.094 |
| C | 13 (vs B) + 17 (vs A) = **30** | 18 (vs B) + 14 (vs A) = **32** | 30 / 32 = 0.938 |

This game ratio ranks **B, A, C**. As with the component-match ratio, aggregate the wins and losses first; do not average
separate per-team-matchup ratios. This illustration assumes all listed component matches were played and scored.

### If game ratios remain tied: aggregate point ratio

If teams are still tied after comparing total games won/lost, compare total points won/lost. For each individual game,
count the points scored by the team and its opponent, then sum those points across the team's component matches in the
tied-team mini-table. The following sample shows two of Team A's component matches; each game score is from A's
perspective:

| Fixture and component match | Game point scores (A : opponent) | A's points won | A's points lost |
|---|---|---:|---:|
| A vs B, match 1 (A wins 3:2) | 11:8, 8:11, 11:6, 9:11, 11:9 | 50 | 45 |
| C vs A, match 1 (A loses 2:3) | 8:11, 11:8, 9:11, 11:6, 9:11 | 48 | 47 |
| **Sample subtotal** |  | **98** | **92** |

For the actual tie-break, include every played individual game in every component match between the tied teams, not just
these two sample matches. Add Team A's point totals across that full mini-table and divide total points won by total
points lost once. Apply the same calculation to each tied team and rank distinct ratios from highest to lowest. Do not
average per-match or per-game point ratios. The sample subtotal above only demonstrates the addition; it is not Team A's
full mini-table point ratio.

## Tie-break calculations and explanation

The ranking result should be explainable to a tournament director and should identify, for every ranked team:

- team match points used for initial standings;
- the teams included in each mini-table;
- mini-table team match points;
- the component-match wins/losses and ratio, when used;
- game wins/losses and ratio, when used;
- point totals/ratio, when used;
- the direct matchup result when it settles a two-team tie; and
- any final lot decision.

Use the same score-change trigger as individual event tie breaking: a component `Match` update publishes
`MatchUpdateEvent`, and the tie-breaking listener processes it after the score transaction commits. For a team event,
reload the affected team matchup card and reevaluate its division-level completion policy. When all team matchup cards
in the group are complete, recompute the group's final ranking from all current results. This also recalculates the
ranking when a completed score is corrected. If a correction or invalidation makes a matchup card incomplete, clear or
invalidate the group's final ranking and treat standings as provisional until all cards are complete again. A
later-stage draw or advancement process must consume the latest final rank for the matching division and group, not a
division-wide ordering that mixes groups.

## Aggregation and partial-placement rules

The guide refers team events to Chapter 7 but does not spell out these team-specific details. Apply the following
decisions:

- **Incomplete or unplayed component matches:** Treat the component match as 0:0 for ranking calculations. It does not
  contribute a component-match win or loss, games, or points. A pending team matchup is not assigned team match points;
  a team matchup that is decided by default still awards 2 points to the winner and 0 to the defaulting team.
- **Early-stopped team matchups:** Count only component matches actually played. Unplayed slots after the team result is
  decided do not contribute component-match wins/losses, games, or points.
- **Ratio calculation:** Sum wins and losses or points won and lost across the applicable mini-table results, then
  divide once. Do not average separate matchup or individual-match ratios.
- **Zero denominator:** Follow the same ratio behavior used for individual and doubles event tie breaking; do not invent
  a separate team-specific result.
- **Partial placements:** Follow the individual/doubles group tie-breaking procedure. At any step, assign positions that
  are determined, remove those teams from further calculations, and restart the tie-break sequence for the remaining
  tied subset. A remaining two-team tie is settled by head-to-head; a remaining tie of three or more starts again with
  match points among those teams, then proceeds through the ratio stages.
- **Ratio precision and lot:** Use the same ratio comparison and final lot procedure as individual/doubles tie
  breaking.

## Data and service implications

- Rank from all team matchup cards in one `(event, round, division, group)` scope; one fixture card alone is not enough.
- Derive a team's team-match result from its component results according to that division's configured team format and
  completion/default policy. Do not count an unfinished fixture as a loss merely because no winner is recorded.
- Preserve team identity and team matchup result separately from component individual match results. Component scores
  remain available for tie-break aggregation and ratings.
- Return team ranking data in a team-oriented response model; do not force team IDs into the current
  `PlayerTieBreakingInfo` model or interpret player profile IDs as teams.
- Store or otherwise make the calculated rank available to any draw advancement, results, and score-entry views that
  need team standings. Define whether rankings are persisted snapshots or recalculated from source results in the
  implementation design; saved match results remain the source of truth.

## Acceptance criteria

- Each team Round Robin group is ranked independently, including when a division has multiple groups.
- Final ranking waits until every team matchup card in the group is complete under its division-level completion policy.
- Initial team standings award 2 / 1 / 0 points per decided team matchup using the table above.
- A two-team tie is settled by their direct team matchup.
- A three-or-more-team tie uses only matchups among the tied teams to calculate mini-table team match points.
- Distinct mini-table totals, component-match ratios, aggregate game ratios, and aggregate point ratios rank teams in
  descending order, with smaller unresolved ties processed separately.
- Pending fixtures are not misclassified as defaults or losses.
- Incomplete component matches contribute 0:0 and are excluded; early-stopped fixtures include only played component
  matches.
- Partial placements and ratio behavior follow the individual/doubles tie-breaking procedure.
- Ranking explanations expose the calculations and matchups used at each step.
