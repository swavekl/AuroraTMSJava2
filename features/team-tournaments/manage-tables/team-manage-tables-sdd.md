# Team Events in Manage Tables SDD

## Purpose

Extend the Manage Tables screen to list, start, and print team matchup cards alongside the existing individual and
doubles event cards. The table occupancy grid continues to show current table use across the tournament day.

The visual reference is [team-manage-tables-mockup.html](team-manage-tables-mockup.html). The existing screen is
implemented in [table-usage.component.html](../../../client/src/app/table-usage/table-usage/table-usage.component.html)
and [table-usage.component.ts](../../../client/src/app/table-usage/table-usage/table-usage.component.ts).

## Event and round filter

Keep **All Today's Events** and the existing individual/doubles event choices. Add team-round choices to the same
selector:

- **Teams: One Up**
- **Teams: One Down**
- **Teams: Round Robin**

When the tournament has more than one team event on the day, include the event name in each option so each round
selection is unambiguous. A selected team-round option scopes the match list and both bulk actions to the specified
team event and round. Do not add a general **All** round option.

Represent the active selection as a filter scope that can distinguish all-today, an individual event, and a team event
round. For team rounds, retain the team event ID and configured round identity; do not treat a round selection as only
an event ID. Round display names come from the team event's rounds configuration.

## Match card list

For a team matchup card, render:

1. **Team A name vs Team B name** on the first line.
2. Start time and assigned table number(s) on the second line. Mark unavailable assigned tables with the existing red
   **(N/A)** indicator.
3. Playability status on the third line, using the existing status colors and presentation.

Show only match cards that are not completed or currently in progress, consistent with the existing Manage Tables list.
Keep ready cards and cards waiting on players or prior results visible with their reason. A team matchup is not **Ready**
until its required team-side and player selections are complete and its players are available to play. Team-specific
waiting states should identify whether side selection, player assignments, player availability, or prior results block
starting the matchup.

For Round Robin, group list items under sticky **Division: [configured division name]** headings. Resolve the names from
the selected round's division configuration. For One Up and One Down, do not add a repeated round heading; the selected
filter identifies the round. Use the team display names supplied with match cards as described in the
[Team Score Entry Screen SDD](../score-entry/team-score-entry-screen-sdd.md).

Individual and doubles list rows retain their existing event/group or event/round identifier, time/table line, and
status line.

## Bulk start and print behavior

- Rename **Start RR Matches** to **Start Matches** because the bulk action also applies to One Up and One Down.
- On an individual or doubles event selection, start all ready Round Robin match cards in that event, preserving current
  behavior.
- On a team-round selection, start all ready team matchup cards in that selected round across its configured divisions.
  Leave waiting and unavailable cards unstarted. Start the selected cards as one bulk operation.
- Disable bulk start when **All Today's Events** is selected. Enable it for a specific event or team round only when at
  least one ready match card is in scope.
- Bulk **Print Match Cards** prints all match cards in the selected event or team-round scope, including cards already
  started when the current behavior includes them. Disable bulk printing for **All Today's Events**.
- Printing a single selected match card remains available through the existing selected-card action.
- Starting a card makes its assigned table(s) show the active team matchup in the table occupancy grid. The card leaves
  the ready/waiting list while it is in progress and returns only if it is stopped before completion.

## Single-match and table controls

Keep **Start Match**, **Stop Match**, and **Move Match** as selected-card/table actions. **Start Match** is enabled only
for one selected ready card. Stop and Move follow existing selection and table availability rules. The filter scopes the
left-hand card list and bulk operations; it does not hide other occupied tables from the table grid.

## Data and implementation notes

- The match-card list needs each team matchup's `teamAName` and `teamBName` to render the first line without another
  request. Populate these names in bulk with the team IDs when returning the match-card list, as specified in the score
  entry SDD.
- Team round and side division identities must remain available on each card so the selected filter and the Round Robin
  division headings can be resolved from event configuration.
- Extend `MatchCardStatusUtil` or its team-aware equivalent so availability is evaluated for the entire team matchup,
  including all component matches and selected lineup players. Reuse existing `MatchCardPlayabilityStatus` display and
  add team-specific explanatory states only as needed.
- Keep the current table occupancy grid data flow. Team matchup labels shown on occupied tables should identify both
  teams rather than trying to render an individual-player pairing as the event name.

## Out of scope

This SDD covers Manage Tables filtering and actions. Team draw generation, team-side selection, player assignment, and
score entry are specified in the draws, team-player-selection, and score-entry specifications.
