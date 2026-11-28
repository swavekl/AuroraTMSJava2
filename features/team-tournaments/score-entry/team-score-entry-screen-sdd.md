# Team Score Entry Screen SDD

## Purpose

Specify how the Match Scores screen presents team matchups for selection and score entry. The screen reuses the current
singles/doubles score-entry panel structure, while presenting a team-versus-team matchup as the selected card.

The visual reference is [team-score-entry-screen-mockup.html](team-score-entry-screen-mockup.html). The existing panel
structure is in [matches.component.html](../../../client/src/app/matches/matches/matches.component.html).

## Screen flow

1. The Events list shows the tournament's team event. Selecting it loads the event's team matchup cards.
2. A Round dropdown filters the match card list to **One Up**, **One Down**, or **Round Robin**. Do not include an
   **All** option because it creates the longest list and makes it harder to find a matchup.
3. Remember the last selected round when the scorekeeper returns to the screen. Persist the choice per tournament and
   team event so a selection from one event does not affect another. The browser mockup demonstrates this with local
   storage.
4. Selecting a matchup loads its header, component match cards, and team ranking panel in the score-entry area.

## Team names in the match-card list response

Return the Team A and Team B names with each team matchup card so the list and selected-matchup panel can render from
the already-loaded cards. The persisted card stores the team IDs (`teamAFk` and `teamBFk`) and their division indexes
(`teamADivisionIdx` and `teamBDivisionIdx`). Make the side-specific division indexes nullable for non-team match cards.
Round Robin team matchups store the same division index for both sides; cross-division One Up/One Down matchups store
each participating team's own index. Add transient response fields `teamAName` and `teamBName` for the display names.
Do not persist duplicate team names on the card.

When the match-card list is fetched for a team event, collect the unique Team A and Team B IDs across the result and
resolve their names in one bulk team lookup. Populate `teamAName` and `teamBName` on each returned card before
serialization. Add the fields to the client `MatchCard` model and retain them in the existing match-card cache. The
score-entry list and selected-card header then use these values without a per-card name request or a separate lookup
endpoint. This is distinct from `profileIdToNameMap`, which maps player profile IDs to player names.

## Team matchup list

- Each item represents one team matchup and shows the two team names on separate lines.
- Place **vs** in a narrow column to the left of the names, centered vertically against both names. Use 15px team-name
  text and 14px **vs** text. Truncate long team names with an ellipsis while keeping the full name available on hover.
- Show the green check icon only when the team matchup card is complete. Incomplete or in-progress cards have no empty
  status circle.
- Do not show round or match-number context as an extra text line in list items; the Round dropdown identifies the
  selected stage.
- For One Up and One Down, list matchups directly without an additional section heading.
- For Round Robin, group matchups by division and show a sticky heading in the form **Division: [configured name]**.
  Obtain the display name from the selected round's division configuration, not from a hard-coded A–E label.

The division name is configured on each `TournamentEventRoundDivision.divisionName` field. The rounds/divisions editor
allows director-defined names; examples include **Championship**, **Gold**, **Silver**, and **Bronze**. See
[TournamentEventRoundDivision](../../../client/src/app/tournament/tournament-config/model/tournament-event-round-division.model.ts)
and [Team Draws Screen Specification](../draws/team-draws-screen-spec.md).

## Selected matchup header

Keep the existing `match-card-header` table structure and extend it for team matchups:

1. Tournament title row spanning all columns.
2. Column labels: **Event**, **Round**, **Division**, **Tables**, and **Time**.
3. Values for the selected matchup.
4. A team matchup row spanning the table width, with Team A and Team B names on opposite sides, **vs** centered between
   them, and each team's configured division name below its name. Resolve each division name independently from the
   selected round's division configuration using `teamADivisionIdx` and `teamBDivisionIdx`; do not infer both sides from
   the single generic `divisionIdx` on `MatchCard`.

Use 14px bold column labels and 24px values. Allocate less width to Event and Tables to accommodate the Round column.
The Tables column must fit the configured table count, normally two tables; the Time column must keep values such as
**10:00 AM** on one line. The Round value is **One Up**, **One Down**, or **Round Robin**. For a crossover, Division shows
both participating divisions (for example, **A–B**); for Round Robin, it shows the configured division name.

## Component match cards and score entry

Use the existing `match-display` table structure and score-entry behavior from `matches.component.html`:

- Retain the two header rows: match number, player letter, rating, player name, default, game columns, and Enter/Score.
- Render each component match as two player rows, with the match number and **Enter** button spanning both rows.
- Separate component matches with a gray line across the full table width.
- Apply the existing winner background (`greenyellow`) to the winning player's name cell.
- Use the selected division's team match format and selected teams' player assignments to populate rows and match order.

For a doubles component match, show one row per side, with the side's configured player letters grouped in the second
column and both players' names combined in the Player Name cell. For the configured sample doubles match, display
**A/B** and **X,Y**. Show the pair's combined rating. Follow the same two-row layout and scoring controls as singles.

## Team ranking panel

Use the existing ranking-results table layout, adapted to the two teams in the selected matchup:

- Title the panel **Team ranking**.
- Show columns **Rank**, **Team Name**, and **Score**.
- List the winning team first at rank 1 and the losing team second at rank 2. Bold the winning team's name.
- Score is the number of component matches won by that team. In the displayed best-of-five example, show **3** for the
  winner and **2** for the other team.
- Include the **Explain** button below the table, aligned to the right.
- Update the team names, rank order, and match-win scores when a different matchup is selected or a score changes.

## Out of scope

This screen specification covers presentation and selection behavior. Team matchup generation, persistence of team
assignments, score calculation rules, and promotion/relegation updates are defined by the draw, team-player selection,
and scheduling specifications.
