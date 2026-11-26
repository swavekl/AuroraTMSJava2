# Team Draws Screen: Spec Driven Development

## Status

Proposed. This spec describes the first team-event Draws screen presentation using the [team draws screen mockup](team-draws-screen-mockup.html).

## Purpose

Show the teams assigned to each division in every configured team-event round. Team draws are division draws: division membership is the primary content, with compact shaded connector cells showing crossover opponents in preliminary rounds. A giant round robin remains readable without rendering every team match fixture.

## Screen structure

- Retain the existing Draws page event selector and toolbar.
- Show a tab for each configured team round. The current mockup uses **One Up**, **One Down**, and **Round Robin** tabs.
- Present all divisions as rows in a single table, ordered from top to bottom as Divisions A, B, C, D, and E. Use one narrow division-name column followed by eight equal-width team cells; shared table columns keep every division's team cells aligned and use the available width efficiently.
- Use a snake order for the team rankings within each row: Division A, C, and E run from rank 1 at the left to rank 8 at the right; Division B and D run from rank 1 at the right to rank 8 at the left. This places paired positions in adjacent divisions in the same horizontal column.
- Give the division label column a fixed desktop width; divide the remaining table width evenly among the eight team cells.
- Give every division exactly eight evenly sized, visibly outlined cells. Leave unfilled rank positions empty so all division rows remain aligned and connector cells never refer to an empty cell.
- The ATC roster PDF example has 7 teams in Division One, 8 in Division Two, 8 in Division Three, 7 in Division Four, and 8 in Division Five.
- Each round tab shows all division rows. In One Up and One Down, add a connector row between each adjacent pair of divisions. Fill active matchup cells with a light purple shade and display the assigned table number and matchup time. The Round Robin tab has no connector rows.
- Each division row lists all teams assigned to that division for the selected round. Preliminary rounds display the roster for that stage; the Round Robin tab displays the final post-preliminary divisions.
- Division rows are ordered by division. Teams remain sorted by descending team rating along the configured snake direction; officials may choose the order of teams tied at the same rating.
- Show a short, read-only division name in the first column. Configure the naming scheme once in the Teams event configuration and reuse those names everywhere divisions appear. The mockup uses compact defaults **A**, **B**, **C**, **D**, and **E**; supported naming schemes may include **One**, **Two**, **Three**, and custom names such as **Championship**, **Gold**, **Silver**, and **Bronze**. Do not show a team count in this column.
- Do not show team position numbers; the displayed order itself communicates rating order.
- A director or referee may manually change the selected round's division positions by dragging a team cell to another division or to an equal-rated position within its division.

## Preliminary matchup cells

- Use a light purple inset fill for active matchup cells, with horizontal padding and no cell border to distinguish them from team cells while retaining the shared table grid. Do not draw arrows or curved connectors; each matchup cell sits between the two division rows and in the shared column of the teams it connects. The One Up or One Down tab communicates which division is moving up or down.
- Every crossover pairs complementary positions whose ranks sum to 9: position 1 with 8, 2 with 7, 3 with 6, and 4 with 5. Matchup cells must align these paired ranks, not teams occupying the same rank in adjacent divisions. For example, rank 4 plays rank 5, and rank 3 plays rank 6.
- **One Up:** shaded matchup cells appear across all four adjacent boundaries: A–B, B–C, C–D, and D–E. At each boundary, positions 1–4 in the division below meet positions 8–5 in the division above (1+8, 2+7, 3+6, 4+5). Division A positions 1–4 and Division E positions 5–8 receive byes.
- **One Down:** shaded matchup cells appear across all four adjacent boundaries: A–B, B–C, C–D, and D–E. At each boundary, positions 1–4 in the division above meet positions 8–5 in the division below (1+8, 2+7, 3+6, 4+5). Division A positions 5–8 and Division E positions 1–4 receive byes.
- Connector cells have the same height as team cells and touch the team cells directly above and below. Each displays the assigned table number or numbers and scheduled time on separate lines, with enough padding to keep both readable. When a team-match result is available, also display its final score. Its accessible label or tooltip identifies both division positions and their sum and, when available, the score and winning team.
- For an in-progress team matchup, show the current score with an **In Progress** label. Do not bold either team's name until the matchup has a winner.
- Assign each matchup the configured Tables per Team Matchup value from its division (default 2). If fewer tables remain than the configured value, assign one table to each remaining matchup so every match can be scheduled. With the default of two tables and the ATC example's 28 tables, One Up assigns two tables to each of 14 matchups. One Down has 15 matchups, so 13 receive two tables and the final two receive one table each.
- Leave connector cells empty for positions that have no crossover in the selected preliminary round. Round Robin has no connector rows.
- Keep the position-sum formula fixed at 9 when a division has fewer than eight teams. If a team's complementary position is empty, give that team a bye and label it **BYE** in its team cell. For the ATC example, Division B's rank 1 (The Invincibles) has a bye because Division A rank 8 is empty; Division E's rank 1 (FSU) has a bye because Division D rank 8 is empty in One Up.
- Connector cells describe scheduled crossover matches; manual team moves change the selected round's pairings without overriding the configured post-match swap and resort rules.

## Team row content

Each team entry presents:

1. The team name on the first line uses normal font weight by default, with long names clipped to the team cell width and the full name available on hover. When a team-match result is available, only the winning team's name uses bold font weight. Losing teams and teams that did not play a matchup in that round retain normal font weight.
2. The calculated team rating and the team's state code or combined state codes together on a second line. Use normal font weight for the rating and do not give it a colored background.

Calculate the displayed team rating using the event's configured rating calculation method. For **Sum of top 3 players**, use the algorithm documented in [the team event configuration spec](../event-roudns-divisions-configuration/team-event-configuration-sdd.md#team-rating-calculation-sum-of-top-3-players). The mockup uses real example teams and player ratings from the provided ATC roster PDF. It shows two sample One Up lower-division wins with the winners' names in bold and carries those division exchanges into the One Down tab.

## Team roster popup

- Keep the division table compact. Place a small people icon in the lower-right corner of each team cell; hovering over it or reaching it by keyboard focus opens a popup with that team's roster. When a team has a bye, place the **BYE** label immediately to the icon's left.
- List each player's rating before the player's name. Show all registered team members without reserving expanded rows in the division table.
- The popup can be inspected without changing the table layout or losing the selected round.

## Manual division moves

- Allow tournament directors and referees to drag a team cell to a position in a different division in the selected round.
- Allow cross-division moves only between adjacent divisions (A–B, B–C, C–D, or D–E). Reject a move that skips a division.
- Keep teams in descending team-rating order after each move. When a team is inserted into a division with room, place it at its rating position and shift the other team cells as needed. Compact and resort the source division, leaving its unused rank cell at the end of its snake order.
- Do not cascade teams automatically into other divisions. After moving a team from B to A, for example, the official may move a team from C to B, then continue to D and E if desired. Each step must be between adjacent divisions.
- If the destination division is full, require the official to make room first. As an exception, allow a direct swap when the dragged and destination teams have the same team rating; this resolves ties such as Mean Blockers and IndyPong in the example roster without breaking rating order.
- Within one division, allow two teams with the same rating to swap positions. This changes only their order within the tie and keeps the division sorted by rating. Reject any within-division move between teams with different ratings; do not create a gap in the division roster.
- Recalculate the selected round's crossover cells, table assignments, and BYE labels after each accepted move.
- When a round is advanced, use its resulting division assignments to seed the next configured round. If a preliminary result causes two teams to exchange divisions, place each team in its new division and sort both divisions by descending team rating before calculating the next round's matchups. Do not rebuild the next round from the original registration divisions. The Round Robin draw uses the final post-preliminary assignments.
- Show the resulting assignments directly in the subsequent round's Draws tab. The teams that exchanged divisions after an upset appear in their new divisions there, making the change visible to tournament directors when they open that round's tab.
- Manual adjustments apply to the selected round. When the next round is generated or advanced, carry forward the resulting team placements, including any manual corrections and result-driven division exchanges, then re-sort each affected division by rating.
- Lock manual team rearrangement for a round as soon as any score is recorded for one of its team matchups. This prevents an entered result from becoming associated with different teams. Keep the round locked while any such score remains recorded; clearing or resetting the round's scores through the normal scoring workflow removes the lock.
- Enable **Undo Move** after a manual move. It restores the positions from immediately before the most recent move and is disabled when no move can be undone.
- Manual moves do not replace a team or change its roster, rating, or identity.

## Toolbar behavior

- **Back**, **Generate**, **Clear Draw**, **Status**, and **Print Match Cards** retain their existing Draws screen roles.
- Enable **Undo Move** after a manual division move; keep it disabled until an action can be undone.
- Disable **Replace Team**. Team replacement is not supported from the Draws screen; changing a roster requires the registration/team-management workflow and must be reflected in draw generation through the normal draw lifecycle.
- Make occupied team cells draggable between division rows. Empty team cells can receive a dropped team.

## Example round times in the mockup

- **One Up:** 9:00 AM in every matchup connector cell.
- **One Down:** 12:00 PM in every matchup connector cell.
- **Round Robin:** Saturday, 3:00 PM shown above the division table.

These are illustrative times. Preliminary matchup connector cells show the configured match table and time; Round Robin has no crossover connector cells.

## Acceptance criteria

- A director can select each team round and see all teams assigned to each division in that round.
- Advancing from one round to the next carries forward the prior round's resulting division assignments. An upset exchange changes the two teams' divisions for the next round, and the affected divisions are sorted by rating before its matchups are drawn.
- Preliminary tabs show division rosters as the primary content and use light purple connector cells to identify crossover matches, including each match's table assignment and time. The screen does not list every matchup as a separate fixture row.
- Team positions follow the alternating snake layout, and matchup cells align with the two teams they connect. Manual moves preserve positions until another move or draw generation changes them.
- Division names are read-only on the Draws screen and match the names configured for the event across all round tabs.
- Directors and referees can drag teams only to an adjacent division or to an equal-rated position in the same division. Equal-rated teams in one division can swap positions without changing rating order. A cross-division move into an available slot inserts the team in rating order and compacts the source division; a full division accepts only a direct swap between equal-rated teams. Invalid drops are rejected with an explanation.
- Manual moves retain rating order, are limited to adjacent divisions, can be undone, and update the selected round's crossover and BYE display.
- Recording a score for any team matchup locks manual rearrangement for that round while the score remains recorded; a locked round rejects drag and drop and disables **Undo Move**.
- Teams without a crossover opponent because their complementary rank is empty are explicitly marked **BYE**.
- Team names appear on the first line; cumulative ratings and state codes appear together on the second line.
- Team names use normal font weight by default; bold font weight identifies only a matchup winner. Losing teams and teams without a matchup retain normal font weight. The mockup's One Up tab shows final scores, one in-progress matchup, one matchup awaiting a score, two lower-division upsets, and BYEs for teams without a matchup.
- Each team cell has a lower-right people icon that reveals member names and ratings in a popup on hover or keyboard focus; a **BYE** label, when present, sits to its left.
- Team cells have equal widths and clip long team names with a full-name tooltip.
- Division rows omit team counts, placement numbers, and table numbers.
- Team replacement remains disabled.
