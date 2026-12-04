# Hardbat and Sandpaper Event Support

## Status and timing

Proposed specification. Defer implementation until after the December 19–20, 2026 tournament has concluded. This document records requirements and acceptance criteria only; it does not authorize starting implementation before then.

## Goal

Support Hardbat and Sandpaper events as explicit event formats, with correct game scoring, match completion, service rotation, event setup defaults, and report classification. Event format must be stored as event data and must not be inferred at runtime from the event name.

## Event format

Add an explicit event format selection, for example `STANDARD`, `HARDBAT`, or `SANDPAPER`. The exact field and enum names can be chosen during implementation.

Event format is separate from whether an event is singles or doubles. A Hardbat or Sandpaper event can use either entry format where the rest of the tournament system permits it. Event names remain director-editable display text and do not determine format or scoring behavior.

For existing events, preserve their current behavior. If existing Hardbat or Sandpaper events need explicit classification, use a one-time migration to set their event format; do not retain name-based runtime inference. An absent legacy value should resolve to Standard.

## Creation screen and defaults

Add an event format option to the event configuration screen when creating an event. Selecting Hardbat or Sandpaper supplies these defaults to newly created rounds and divisions:

| Setting | Hardbat and Sandpaper default |
|---|---:|
| Games per match | Best of 3 (first to 2 games) |
| Points to win a game | 21 |
| Minimum point margin | 2 |
| Service rotation before deuce | Every 5 points |
| Service rotation at deuce | Every 1 point |

Standard events continue to default to best of 3 games to 11 points, win by 2, service rotation every 2 points, and one point per serve at deuce. The director can continue to configure the number of games and round/division settings using the existing controls.

These are defaults for newly configured event rounds/divisions, not forced values that overwrite later director edits. The selected event format remains stored explicitly even when the director changes the display name. Define and test how changing an event's format after rounds or divisions have been configured affects those existing settings; it must not silently erase custom round/division values.

## Game scoring and completion

For Hardbat and Sandpaper games, a player wins by reaching at least 21 points and leading by at least 2. At 20–20, play continues until a two-point margin is reached; 22–20 is a win, while 21–20 is not.

For Standard games, retain the 11-point target with the same two-point margin rule beginning at 10–10. A game ends only when the target and margin conditions are both met. Match completion uses the configured best-of count; the Hardbat and Sandpaper default is first to 2 games in a best-of-three match.

Apply the same game-win rule wherever match completion is calculated, including score entry validation, match status, winner determination, results, and reports. A match must not be marked finished while a game is tied at or beyond the target or while the match winner has not won the required number of games.

## Service rotation

Track the score state needed to select the next server correctly:

- Hardbat and Sandpaper: change service after each block of 5 points scored across both sides, until 20–20.
- At 20–20 and later, change service after every point until the game ends.
- Standard: change service after each block of 2 points scored across both sides, until 10–10.
- At 10–10 and later, change service after every point until the game ends.

The rule must work across score entry, umpire/scoring screens, persisted match state, and any displayed serving order. A game reset starts a new service sequence according to the normal first-server selection.

The live scoring system is responsible for determining and updating who serves next. Its serve-selection logic must use the event's configured service interval and the current game score; this cannot be implemented only as a display change on the event configuration or match score screen. For a 21-point game, it must switch server after each five-point block before 20–20, then after every point from 20–20 onward. It must preserve the correct server when a score is corrected, a match is resumed, or a new game begins, and must continue to honor the existing singles/doubles serving order apart from the changed interval.

## Compact result strings

Continue producing the existing winner-oriented compact result convention, using the actual points-per-game and completed games. For a Hardbat/Sandpaper best-of-three match won 2–1 with game scores 21–18, 8–21, and 22–20, the result is `18,-8,20`.

The score serializer must include the opponent's score for games won by the match winner and the negative winner's score for games lost by the match winner. It must include the final deuce score and stop when the winning match score is reached. Do not treat 21–20 as a completed game.

## Reports

Results reports classify rows from the stored event format:

- `STANDARD` is reported as `Singles` for singles matches (and retains the separate doubles sheet for doubles matches).
- `HARDBAT` is reported as `Hardbat`.
- `SANDPAPER` is reported as `Sandpaper`.

Renaming an event must not change its report classification. Reports continue to use the configured completed-match rule and winner-oriented compact scores.

## Acceptance criteria

1. A director can select Standard, Hardbat, or Sandpaper when creating an event; the selection is stored and can be reopened and edited.
2. A newly created Hardbat or Sandpaper event defaults to best-of-three, 21-point games, win by two, service rotation every five points, and one-point service rotation at 20–20.
3. A newly created Standard event defaults to best-of-three, 11-point games, win by two, service rotation every two points, and one-point rotation at 10–10.
4. The game and match do not finish at 21–20 in a 21-point game; they finish at 22–20 when this gives the player a two-point lead and the match win condition is met.
5. The equivalent 11-point boundary behaves correctly: 11–10 is not a game win; 12–10 is.
6. Service changes after each fifth point for a 21-point game, then after each point from 20–20. The Standard equivalent changes every second point, then every point from 10–10.
7. Live scoring identifies the same next server as the configured rule after each point, at the deuce transition, after score correction, after match resume, and at the start of the next game. Singles and doubles retain their existing server/receiver order rules.
8. A best-of-three 21-point match with game scores 21–18, 8–21, and 22–20 is complete as a 2–1 win and produces compact result `18,-8,20` from the winner's perspective.
9. Editing an event's display name does not change its event format, scoring rules, or report classification.
10. Existing Standard events retain their current configured settings. A migration explicitly classifies any existing Hardbat/Sandpaper events identified for conversion; it does not rely on ongoing name checks.
11. Event format defaults do not overwrite director-edited values in existing rounds or divisions.

## Out of scope

- Changes to equipment eligibility or technical specifications for hardbat or sandpaper paddles.
- Changes to tournament draw formats, player eligibility, ratings calculations, or entry fees.
- Changing scoring defaults for existing events unless a director explicitly edits them or a migration is approved for that event.

## Implementation areas to review after the tournament

- Event entity, persistence, API, and event configuration screen.
- Round/division defaults and event configuration adapter precedence.
- Match score entry, match winner/completion logic, and score validation.
- Live scoring service-selection logic, including server state updates, score corrections, match resume, game transitions, and the service order display/update flow.
- Results and match reports, including removal of event-name-based rating type inference.
- Existing data migration and tests for standard, Hardbat, and Sandpaper edge cases.
