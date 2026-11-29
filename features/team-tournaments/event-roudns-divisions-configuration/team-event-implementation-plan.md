# Team Event Support: Implementation Plan

## Purpose

Turn [the team event configuration spec](team-event-configuration-sdd.md) into reviewable implementation increments, beginning with team division match-format configuration and team-round stage settings in Rounds & Divisions, then progressing to team draw generation. Registration already supports team entry. This plan does not change registration behavior.

## Recommended delivery order

### Phase 0 — Resolve draw rules and lock the first-slice contract

Before implementing team preliminary generation, lock the remaining rules that affect which teams meet and which division they occupy afterward:

- **Settled:** assign rating-ranked teams to division rows in snake order; configure Down and Up as separate sequential rounds, in that order; process Down results and update division placements before generating Up pairings.
- **Settled:** initial rating-based division allocation offers the **Team Distribution Method** choices **Balanced sizes** and **Compressed**. With 250 teams, 16 divisions, and capacity 16, balanced allocation produces ten divisions of 16 and six of 15; compressed allocation produces fifteen divisions of 16 and one of 10.
- **Settled:** generate crossover matchups one at a time from current division positions. If a team from a higher division loses to one from a lower division, immediately swap their division assignments and resort affected divisions by team rating before generating the next matchup. Apply this rule in both Down and Up rounds.
- Configure a top-division bye count for the Down round; the director can specify how many highest-ranked Division A teams rest (for example, 4 of 8).
- **Settled:** the giant round robin uses the division assignments after Preliminary Round 2 (Up). Preliminary results determine which division each team enters; do not treat the preliminary match scores as round-robin standings results unless that is separately specified.

These are tournament rules, not UI details. Down completes before Up begins; each round generates its next matchup from the current division rosters, applying and sorting after any upset before continuing. The remaining draw-rule decision is how team-rating ties are ordered when resorting.

### Phase 1 — Team match format configuration

Implement match-format editing within each team division in the existing Rounds & Divisions editor. Do not add a separate
Team Configuration tab solely for match sequences.

1. Add a versioned `teamMatchFormat` object and `tablesPerTeamMatchup` value to each team division in the existing rounds/divisions configuration model on server and client.
2. Implement the five guide formats as named presets that populate the same configuration shape used by Custom; persist the resolved ordered match slots (including each slot's `bestOfGames`), participant roles and choice types, team win threshold, completion policy, and captain instructions. Editing a preset must not create a separate persistence path. Default each slot to best of 5, while allowing singles and doubles slots to use different lengths.
3. Keep the existing team rating calculation and min/max roster controls on General Information.
4. Build the preset selector and editable custom match-sequence UI in the team division editor's Match Format tab. Editing preset data changes it to Custom; switching presets after edits warns that those settings will be replaced.
5. Validate team roster range against lineup size, match slot shape, participant role references, sequence order, and team win threshold before save.
   Validate `bestOfGames` per slot as a supported odd game count; do not introduce a team-wide individual-match length that conflicts with slot settings. Division settings own tables per team matchup and match format; rounds own stage type and schedule.
6. Ensure division load/save, division copying, and event cloning preserve each division's format values; existing divisions without the optional field remain readable.
7. Edit division captain instructions on the General Settings tab and make them available to entry-facing event details.

**Completion gate:** directors can configure and save every standard format and a valid custom format independently on each team division without changing individual-event behavior or team registration.

### Phase 2 — Shared rounds model and team-aware editor

Extend the current ordered rounds/divisions model rather than introducing a parallel team-round hierarchy.

1. Add a typed stage discriminator that can represent `ROUND_ROBIN`, `SINGLE_ELIMINATION`, and team crossover stages; preserve compatibility with existing `singleElimination` JSON while existing individual events are migrated/read. Model Up and Down as separate ordered crossover rounds, using a direction field or distinct stage values.
2. Add optional team division settings for rating assignment, `teamDivisionCapacity`, `teamsPerGroup`, existing `drawMethod` (`SNAKE` or `DIVISION` for Round Robin groups), `teamsToSeed`, `teamsToAdvance`, prior-round feeder placement, tables per team matchup, and `teamMatchFormat`. Keep rating division capacity separate from group size. A feeder selects one prior source division and an inclusive finishing rank range applied to every group in that source division; allow multiple destination divisions to use separate ranges from the same source.
   Configure initial team divisions by team rating and capacity. Generate each crossover matchup from current division positions. After an upset, immediately swap the teams' division assignments and sort affected divisions by team rating before generating the next matchup in that phase. Do not perform a separate record-based division draw. Keep division placement separate from the round's Up/Down direction.
3. Add round-level configuration for snake division placement and adjacent-row pairing. In the Down round, pair adjacent division rows A–B, C–D, and so on; in the Up round, pair B–C, D–E, and so on. The Up round must use current division rosters after completed Down results and upset swaps; order teams within affected divisions by rating before pairing.
4. Add a configurable `topDivisionByeCount` for the Down round; apply byes to the highest-ranked teams in Division A and validate the count against the division size. Under same-position pairing, show corresponding unmatched Division B positions in the preview.
5. Add round-level `endDay`, initialized to the selected `day`, as the inclusive last day on which this round's match cards can be scheduled. A round is single-day by default; a multi-day round can be discovered on every eligible daily Manage Tables screen before its cards have been assigned.
6. Add team round-level `teamDivisionDistribution` with `BALANCED` and `COMPRESSED` values for initial rating-based division allocation. Do not apply it to feeder-derived teams or conflate it with division-level Round Robin group `drawMethod`.
7. Update Java and TypeScript models, copy constructors, defaults, serialization, and editor dialogs together. Correct the existing round copy constructor so it copies `day` and the new `endDay`.
8. Make shared division-dialog labels contextual: players for individual events, teams for team events. Show rating-and-capacity placement for the first team round and current division assignments for later crossover rounds; keep this separate from round direction and hide unsupported generic draw methods such as `BY_RECORD` for team events.
9. Add a distinct **Edit Team Round Settings** dialog for round name, applicable team distribution method, start weekday, start time, end weekday, and stage type. Display weekday names mapped to 1-based tournament-day ordinals; preserve the current singles/doubles round dialog unchanged.
10. Add stage-type-aware editing while retaining the existing ordered round columns, division cards, Add Round/Add Division, Edit/Delete, and Reset interactions.

**Completion gate:** a director can manually represent a Down round, an Up round, and a following round robin without generating matches; existing individual round configurations still load and edit as before.

### Phase 3 — Team quick-start and rating-division preview

Add a team-only quick-start flow in the empty Rounds & Divisions state, with a choice of preliminary and final stage templates.

1. Offer team quick-start choices for a preliminary One Up round, One Down round, One Up and One Down (two ordered rounds), and a Round Robin format, with a final-stage choice where applicable.
   For Team events, hide the existing singles/doubles quick-start cards (Standard Progression, Giant Round Robin, and Single Elimination) and show team-specific preliminary choices, final-stage options, and Build from scratch.
2. Initialize the selected ordered rounds using the chosen templates; for One Up and One Down create distinct Down then Up rounds, followed by the configured final stage. Keep division names/identities consistent across rounds and build Up pairings from placements after Down movement is applied.
3. Apply a team match format preset to each generated round and let the director select another preset, copy a preset into Custom, or configure that round's sequence manually.
4. Propose rating-division count using the event's configured maximum and a default target capacity of eight. Default to `BALANCED` sizing, with sizes differing by at most one, and allow `COMPRESSED`; keep division capacity separate from `teamsPerGroup`, which controls Round Robin group size. Support director edits for capacities, labels, and number of divisions.
5. Preview team-rating order, proposed team-to-division assignments, rating ties at boundaries, and team count per division before generation.
6. Allow authorized manual assignment adjustments before the draw snapshot is created.
7. Keep template initialization separate from actual draw generation and make Reset behavior clear.
8. Include the top-division Down Round bye count in the team template and preview which Division A and corresponding Division B positions will not be paired.

**Completion gate:** the chosen quick-start creates a complete, editable stage configuration, initializes team divisions with match formats, and shows the exact snake-based rating division assignment before draw generation.

### Phase 4 — Crossover pairing and movement engine

Implement the agreed preliminary-stage rules as a deterministic domain service, separate from UI rendering.

1. Generate Down matchups one at a time by matching equal positions across alternating adjacent division rows (A–B, C–D, and so on) in the snake placement. Show configured byes and preview the next matchup based on current positions.
2. Exclude the configured highest-ranked Division A positions from Down pairings and show their corresponding unmatched Division B positions.
3. After each completed matchup, if the higher-division team loses, immediately swap the two teams' division memberships and resort affected divisions by team rating. Preserve division capacities and produce an auditable updated-assignment snapshot before generating the next matchup.
4. After Down is complete, generate Up matchups one at a time from the updated division positions, matching equal positions across the other alternating adjacent division rows (B–C, D–E, and so on).
5. Apply Up results using the same immediate upset/swap/re-sort rule before generating the next matchup, then record the final division snapshot for the round robin.
6. Persist generated cross-division match fixtures and the exact team assignments/ranking snapshot used; do not recompute them from changing ratings or registrations.
7. Clearly flag configurations that cannot satisfy division capacities or pairing constraints instead of silently omitting matches.

**Completion gate:** every team's Down and Up opponents, movement, byes, and resulting division can be explained from saved configuration and recorded match outcomes, including upsets in adjacent boundaries.

### Phase 5 — Giant round robin draws by division

Generate the round-robin stage using division assignments resulting from Preliminary Round 2 (Up).

1. Apply each destination division's feeder source and rank range to every group in that source division; then assign those teams to groups using `teamsPerGroup`.
2. Derive group count from assigned team count and `teamsPerGroup`. For example, 14 teams with seven per group create two groups; an eight-team division with four per group creates two groups of four.
3. Respect separate division capacity and Round Robin group size settings. Keep `teamsToSeed` and `teamsToAdvance` specific to groups and feeder behavior.
4. Apply the configured team-match format to each team-vs-team fixture and preserve existing scheduling/table settings where applicable.
5. Use Up/Down results to determine division membership; round-robin standings begin with the division round robin unless a separate carry-over rule is specified.
6. Store stage membership and generated fixtures as draw data so later rating changes do not move teams after generation.

**Completion gate:** generated round-robin fixtures contain the right teams for every division and honor configured team-match rules.

### Phase 6 — Guide-based preliminary placement and additional formats

After the rating-divisions workflow is established, add the separate USATT guide model: preliminary round-robin groups, followed by Championship/Class A/Class B (or configured final events) based on finish positions. Keep it distinct from direct rating-based Division A/B assignment. Add other stage combinations and custom crossover pairing options only when their rules are specified.

## Cross-cutting compatibility requirements

- Keep `TournamentRoundsConfiguration` as the persisted parent for ordered stages; use optional fields to evolve event JSON without adding per-format database columns.
- Keep all corresponding Java and TypeScript representations aligned.
- Existing individual events and saved round JSON must continue to deserialize and display correctly.
- Team-only match format fields belong to team divisions and should be absent or ignored for individual event divisions.
- Cloning an event must deep-copy nested team format, crossover, division, and round data.
- Store generated assignment/pairing snapshots separately from editable configuration.
- Do not interpret player ranking fields as team rating assignment or cross-division movement.

## Main implementation areas

- Event configuration UI and model: `../../../client/src/app/tournament/tournament-config/tournament-event-config`, `tournament-event.model.ts`, `model/tournament-event-configuration.model.ts`.
- Event configuration JSON and round models: `../../../server/src/main/java/com/auroratms/event`, corresponding TypeScript models under `client/src/app/tournament/tournament-config/model/`.
- Existing round/division editor and quick-start: `../../../client/src/app/tournament/tournament-config/event-rounds-divisions-config`, `division-config-dialog/`, and `round-config-dialog/`.
- Draw setup and generation integration: `../../../server/src/main/java/com/auroratms/draw`, especially draw configuration/controller/services and `draw/generation/teams/`.
- Team rating and team entries: existing team entry and team rating services; reuse current team rating calculation rather than introducing a second rating implementation.

## First implementation increment

Start with Phase 1 only: per-division format model, five presets, Custom sequence editing in the division editor, persistence, validation, and compatibility. Keep quick-start generation and actual team draws as subsequent increments so each division's match rules can be saved and reviewed before they are consumed by draw generation.
