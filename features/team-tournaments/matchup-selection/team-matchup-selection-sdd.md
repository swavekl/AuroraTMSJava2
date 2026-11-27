# Team Matchup Designation and Player Selection: SDD

## Status

Proposed. This specification defines how a team-vs-team fixture is assigned Team A and Team B, how each
captain submits the player-to-letter mapping, and how the system resolves configured team-match slots to individual
matches. It covers server-side Java persistence and the captain-facing interaction states, without specifying client
implementation details.

## Goals

- Persist the two teams in a fixture before either captain has submitted a lineup.
- Let the first accepted captain designation choice determine which team is Team A; the other team becomes Team B
  automatically.
- Store the roster player assigned to each format letter for both sides.
- Keep unresolved participants out of scoreable individual matches until their identities are known.
- Support captain-selected match-slot choices, such as doubles pairs, when the selected format requires them.

## Terms

- **Team A / Team B**: the two sides of one matchup. These are matchup roles, not permanent properties of the teams;
  a team's role can differ in another fixture.
- **Player letters**: configurable labels defined by the selected team-match format for referring to players on each
  side. Standard formats commonly use A/B/C for Team A and X/Y/Z for Team B, but these labels are not fixed.
- **Designation choice**: the first captain's one-time choice of whether their team receives Team A or Team B status.
- **Lineup**: the mapping from a side's configured player letters to actual roster player profile IDs.
- **Team matchup**: one fixture between two teams. It owns its schedule reservation and its ordered individual match
  slots.

Keep side identity (Team A or Team B) separate from the player-letter labels within that side. For example, a custom
format could use P/Q/R for Team A and U/V/W for Team B while retaining the same designation and lineup workflow.

## Persisted matchup data

Reuse and extend `MatchCard` as the persisted team matchup and scheduling record. Team events create one `MatchCard` per
team-vs-team fixture (not one group-level card for all fixtures in a round-robin group). Each such card stores the two
participating team IDs, its round/division context, schedule assignment, side designation, and lineup selections. Do
not add a separate `TeamMatchup` entity for this purpose, and do not infer the opponent from unresolved individual
match player IDs.

Persist these matchup values:

| Value | Meaning |
|---|---|
| `teamOneFk`, `teamTwoFk` | The two fixture participants, stored when the card is created. These identities do not imply an A/B or X/Y designation. |
| `teamAFk` | Participant designated Team A. Null until the designation choice is accepted; afterward it must equal `teamOneFk` or `teamTwoFk`. |
| `teamAPlayerSelections` | JSON map from Team A's configured player letters (commonly A/B/C) to that team's Okta profile IDs. |
| `teamBPlayerSelections` | JSON map from Team B's configured player letters (commonly X/Y/Z) to that team's Okta profile IDs. |

The two lineup JSON maps are keyed by the selected format's player letters. For a standard three-player format, for
example:

```json
{
  "A": "okta-profile-id-1",
  "B": "okta-profile-id-2",
  "C": "okta-profile-id-3"
}
```

For a standard two-player format, Team A's map contains A and B and Team B's contains X and Y. Custom formats may use
other labels. Store profile IDs as JSON strings. A missing map means that side has not submitted a complete lineup;
accept a complete map atomically rather than persisting partially edited JSON. Validate required keys against the
selected division format, not a hard-coded list of letters.

`teamAFk` records the resulting side assignment. The team not referenced by `teamAFk` is Team B. The persisted
assignment does not record which captain submitted the winning choice; the screen must not attribute a pre-existing
assignment to a particular team.

## Participant choice types and runtime selections

The division's team-format configuration describes the rule for each slot participant. Represent `choiceType` in Java
with a named enum, for example:

```java
enum TeamParticipantChoiceType {
    FIXED,
    CAPTAIN_CHOOSES,
    NON_DOUBLES_PLAYER
}
```

Persist the enum names as stable JSON string values. These constants describe behavior; they are not player identities
or letter labels. The configured `roles` list contains the allowed, editable player letters for that participant.

- `FIXED`: resolve the configured role through that side's lineup map. It needs no runtime choice record.
- `CAPTAIN_CHOOSES`: the captain selects one or more roles from the configured allowed roles. Resolve the selected
  role or roles through the submitted lineup map and record the resulting profile IDs in the corresponding individual
  `Match` row. Do not add a second persisted copy of the choice; the resolved match participants are the source of
  truth. Validate the captain's request against the allowed roles before saving the match.
- `NON_DOUBLES_PLAYER`: derive the role deterministically from the resolved participants in the referenced doubles slot by
  removing the players used in doubles from the configured eligible role set. Do not ask the captain to select it
  again or persist it as a second independent choice. Resolve the remaining role through the lineup map and store its
  profile ID in the corresponding `Match` row.

The configured slot sequence defines what participant rule applies. The created `Match` row records the resolved
participants: singles use each side's profile ID, and doubles use the existing semicolon-separated pair of profile IDs
on each side. Do not persist captain choices a second time solely to repeat information already represented by the
resolved match participants. Keep the format configuration immutable for a generated matchup, or snapshot its ordered
slots, so each match's `matchNum` continues to identify its configured slot.

## Designation and lineup workflow

1. Create one extended `MatchCard` for the fixture with both participant IDs (`teamOneFk` and `teamTwoFk`), its
   round/division context, and its schedule fields. `teamAFk` and both lineup maps are initially null.
2. Either captain may submit a designation choice for their own team: Team A or Team B. The first accepted request
   sets `teamAFk` to the selected team if Team A was chosen, or to the opponent if Team B was chosen. This assigns the
   other team the remaining side automatically.
3. Accept the designation update only while `teamAFk` is null. Use an atomic conditional update or equivalent
   transaction so simultaneous requests cannot both succeed. Once set, reject later designation changes through the
   normal captain workflow.
4. Each captain submits the full lineup map for the side assigned to their team. The server verifies the team is the
   matchup participant assigned that side, the submitted letters are valid for the division's format, every required
   letter is present, and every profile ID belongs to that team's eligible roster. Reject duplicate player assignments
   unless the format explicitly allows the same person in those roles.
5. Store lineups without exposing one side's submitted lineup to the opposing captain until the applicable format's
   blind-submission/reveal conditions are met. For the USATT two-player format, both captains submit without showing
   names to the opposing captain; once both are complete, reveal them and lock further changes, consistent with
   Chapter 8, section 14.
6. Resolve each configured match slot from its participant letters and choice rules. Create or update a `Match` row
   when its player profile IDs are known. For doubles, store both resolved profile IDs on each side using the existing
   semicolon-separated representation. Preserve the configured match number and match type.
7. When a later captain choice is permitted by the format (for example, naming doubles players after the first two
   singles in the two-player format), validate the choice against the allowed roster/roles and write the selected
   profile IDs to that slot's `Match` row. Do not overwrite the original side lineup mapping or maintain a parallel
   JSON copy of the selection.

## Side selection screen states

The screen uses the same **Team Sides** title before and after designation. The radios show Team A and Team B with the
player letters configured for the division. The current captain can only submit a choice while `teamAFk` is unset.

| Scenario | State and response | Screen behavior and message |
|---|---|---|
| No choice has been made | `teamAFk` is null. | Show both radio options. Keep **Confirm Choice** disabled until a side is selected. On submit, show a progress indicator and disable the radios and button while the request is pending. |
| This captain's choice succeeds | The atomic server update stores `teamAFk` and returns success with the resulting assignment. | Lock the radio selection and replace the toolbar action with **Choose Players**. Show: “Your choices have been confirmed. Please choose players next.” Highlight “confirmed” in green. |
| This captain loses a simultaneous-choice race | The conditional update finds `teamAFk` already set and returns a conflict with the authoritative assignment. | Do not show a success message or retry the choice. Show the assigned radio as selected and disabled, offer **Choose Players**, and say: “Side choice already confirmed. Your assigned side is [Team A/Team B].” |
| Choice was already settled before this captain opened the screen | The initial matchup read returns the stored `teamAFk`. | Render the assigned radio selected and disabled; do not show **Confirm Choice**. Offer **Choose Players** and show the same neutral assigned-side message as for a race loss. |

The server must return enough assignment data on success and conflict for the client to display which configured
letters each team has. The losing or late-arriving captain must never be able to overwrite the accepted designation.
No `designationChosenByTeamFk` field is required; race-loss and pre-existing states use neutral wording because the
stored side assignment alone does not identify which team submitted it.

## Player selection screen states

The player selection screen uses the matchup's assigned side and configured player letters. Keep the table concise:
show each letter in the first column and a player-name selector in the second column, with a round clear (`X`) control
for each assignment. Do not repeat the team name, side name, letter sequence, or an instruction sentence above the
table; the captain already has that matchup context. Use the configured letters, whether they are A/B/C, X/Y/Z, or
custom labels.

- Populate each selector with eligible players from the captain's team roster. Keep already-selected players available
  in the other selectors so the captain can change their mind without clearing another row first.
- Allow temporary duplicate selections while editing, but show a validation message with spacing below the table and
  keep **Confirm Choices** disabled until every required letter has one distinct player.
- The clear control empties its row. It is disabled when that row has no selection.
- Before confirmation, the toolbar has **Back** on the left and **Confirm Choices** on the right. Enable confirmation
  only when all required assignments are complete and unique.
- On confirmation, submit the complete lineup map for the assigned side. Show progress while saving and prevent
  repeated submission. After a successful response, lock the selectors and clear controls, show “Your choices have
  been confirmed.” with “confirmed” highlighted in green, and replace **Confirm Choices** with **Matches** in the
  toolbar.
- Do not show the success message or enable **Matches** until the server confirms that the lineup was saved. On a
  validation or concurrency error, keep the selections editable, show the relevant error, and leave **Confirm Choices**
  available once the data is valid again.

## TBD handling

`DrawItem.TBD_PROFILE_ID` may continue to represent an unresolved individual participant where existing draw
transitions require it. It is not the team fixture identity, a lineup mapping, or a substitute for `teamAFk` and the
opposing team reference. Do not create a scoreable `Match` with TBD participants merely to represent the pending
captain workflow. Keep the fixture and its configured slot definitions available, then materialize/resolution-fill
individual matches as selections become known.

If compatibility requires creating placeholder `Match` rows before lineup submission, they must remain explicitly
unresolved, must not accept scores, and must retain a stable reference to the configured team-match slot so the actual
participants can replace the placeholders without losing slot identity.

## Validation and state

- Each team matchup `MatchCard` has exactly two distinct team participants from the correct draw/division.
- `teamAFk`, when set, must equal either `teamOneFk` or `teamTwoFk`; the other participant is Team B.
- A captain may only submit a choice or lineup for their own team, as authenticated by the event's team-captain rules.
- The designation choice is one-time and race-safe. Administrative corrections require a separate authorized,
  auditable operation.
- Lineup map keys must match the configured player letters for the division's selected team format and roster
  eligibility rules; do not assume labels A/B/C or X/Y/Z.
- Validate each `CAPTAIN_CHOOSES` selection against that slot's configured allowed roles and store the resolved
  participant IDs in its `Match` row. Recompute `NON_DOUBLES_PLAYER` from the referenced doubles `Match`; reject
  invalid or unresolved source references.
- Do not allow score entry for a match whose participant IDs or required doubles choices remain unresolved.
- Once lineups are jointly revealed, changes follow the tournament rules. The USATT guide permits a substitution for
  an injured player only with the opposing captain and referee's approval under the conditions in Chapter 8, section
  20.e.
- Repeated submissions of the same accepted designation or lineup should be idempotent; conflicting updates should
  return a validation conflict rather than silently replacing saved data.

## Java class responsibilities

- Extend `MatchCard` and create one card per team matchup. Persist both participating team IDs, `teamAFk`, and lineup
  JSON fields on that card, alongside its existing scheduling data.
- Define Java enums for participant choice types (`FIXED`, `CAPTAIN_CHOOSES`, `NON_DOUBLES_PLAYER`) and matchup sides;
  use enum names in JSON and validate them when reading persisted format data.
- Add a Java service for atomic designation selection, lineup validation/storage, choice resolution, and creation or
  updating of individual `Match` rows from configured slots.
- Keep `Match` as the score-bearing individual singles/doubles match with concrete profile IDs. Add a stable team-slot
  reference only if the existing `matchNum` and configured ordering are insufficient to preserve slot identity.
- Keep `DrawItem` responsible for team placement in the draw. Do not use it to store captain lineups, since those
  belong to a specific matchup and can differ from one fixture to another.
- Use DTOs for captain requests/responses so persistence JSON and internal entity fields are not exposed as an
  unvalidated write surface.

## USATT guide reference

Chapter 8, section 14.b says captains determine A/B versus X/Y designations by coin toss for the two-player format;
sections 14.c-14.d describe blind lineup submission and reveal after both captains have completed their lineups. The
guide does not define a universal designation procedure for all other team formats. A first-accepted captain choice
is therefore a configurable tournament procedure and must be announced where it deviates from the published format,
consistent with Chapter 8, sections 3.c and 13.

## Out of scope

- Team draw generation and team-to-team pairing algorithms.
- Scheduling duration and table assignment rules, covered by the [team scheduling SDD](../scheduling/team-event-scheduling-sdd.md).
- Client screen implementation.
- Changes to individual-event lineup or scoring behavior.
