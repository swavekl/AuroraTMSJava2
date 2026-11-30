# Team Event Support: Task List

Source: [Team event implementation plan](team-event-implementation-plan.md) and [Team event configuration spec](team-event-configuration-sdd.md).

## Decisions to close before draw generation

- [ ] Define the tie-break when teams have equal team ratings while resorting a division after an upset.
- [ ] Decide whether directors may manually move teams between divisions before the initial draw snapshot.
- [ ] Confirm the exact event-time point at which team membership/rating changes stop affecting generated division placements.

Settled rules to implement:

- For JOOLA-style preliminary groups, use balanced group sizes and rating bands assigned in alternating snake directions. Resolve state conflicts with same-seed-position swaps across groups, allow director review and additional same-position swaps, and persist the approved group/seed snapshot.
- Generate one matchup per unique pair of teams in the same preliminary group whose seed positions differ by one or two. Validate the 2025 reference case: 16 groups of 12/13 teams produce 350 distinct matchups.
- Generate crossover matchups one at a time. After an upset, immediately swap the teams' division memberships and resort affected divisions by team rating before generating the next matchup.
- Run crossover rounds in order: **Down**, then **Up**. Generate Up pairings from placements after Down results have been applied. Keep these crossover stages distinct from Neighboring Seeds preliminary groups.
- Use placements after the Up round to assign teams to the division round robin. Preliminary match scores determine division placement; they do not count as round-robin standings results.
- Support team match formats as five named presets plus Custom, all using the same persisted configuration structure.
- Initial rating-based allocation defaults to **Balanced sizes** and also offers **Compressed**. For 250 teams across 16 divisions with capacity 16, Balanced gives ten divisions of 16 and six of 15; Compressed gives fifteen divisions of 16 and one of 10.
- In the Down round, let the director specify how many highest-ranked Division A teams receive a bye (e.g. 4 of 8); show corresponding unmatched Division B positions under same-position pairing.

## Phase 1 — Team match format configuration

- [ ] Add a versioned `teamMatchFormat` model and `tablesPerTeamMatchup` value to each team division in the rounds configuration in Java and TypeScript.
- [ ] Define the shared persisted format fields: preset identifier, required lineup size, ordered match slots with per-slot `bestOfGames`, participant roles and choice types, team wins required, completion policy, and captain instructions.
- [ ] Implement the five USATT guide formats as preset data using the same model as Custom.
- [ ] Keep team rating calculation and minimum/maximum team player controls on General Information.
- [ ] Add the format preset selector to each team's division configuration; support preset-to-Custom editing and copying a preset into Custom.
- [ ] Add the editable ordered match sequence for Custom formats within each division, including add, remove, reorder, match type, and side participants.
- [ ] Add a games-per-match setting to every singles/doubles slot; initialize preset slots to best of 5 and allow mixed lengths (for example, singles best of 5 and doubles best of 3).
- [ ] Add validation for lineup/roster compatibility, match slot participants, sequence order, and team win threshold.
- [ ] Validate each slot's supported odd `bestOfGames` value; keep individual match game length out of team-wide and round-wide settings.
- [ ] Preserve existing round settings and optional team format data when loading/saving older events.
- [ ] Deep-copy nested format configuration when cloning an event.
- [ ] Edit division-specific captain instructions on the General Settings tab and make them available to entry-facing event details.

**Done when:** directors can save all five presets and a custom format independently for each team division, and individual event configuration and team registration continue to behave as before.

## Phase 2 — Team-aware round and division configuration

- [ ] Extend the shared round model with a typed `teamRoundFormat` for `NEIGHBORING_SEEDS_BELOW`, `NEIGHBORING_SEEDS_ABOVE`, `NEIGHBORING_SEEDS_BELOW_AND_ABOVE`, `CROSSOVER_UP`, `CROSSOVER_DOWN`, `CROSSOVER_UP_AND_DOWN`, `ROUND_ROBIN`, and `SINGLE_ELIMINATION`, while preserving existing `NEIGHBORING_SEEDS_PRELIMINARY` and `singleElimination` data; add a shared `pairingSpots` value of 1 or 2 for the configured direction(s).
- [ ] Add round-level preliminary group count, maximum size, balanced group distribution, and rating-tier placement settings; keep them independent of division `teamsPerGroup` and rating-division capacity.
- [ ] Store `teamMatchFormat` and `tablesPerTeamMatchup` on each team division so divisions may use different formats and table counts within the same round.
- [ ] Configure the first team round's division placement by team rating and capacity; later crossover rounds use the current division rosters from the prior round.
- [ ] Generate each crossover matchup from current division positions; after an upset, immediately swap the teams' division memberships and sort affected divisions by team rating before generating the next matchup in that round.
- [ ] Do not use or expose generic `BY_RECORD` as a team draw method; it is an existing enum/UI option without a generator implementation.
- [ ] Show division placement source separately from round type/direction (One Up or One Down), with contextual helper text.
- [ ] Build a separate 710 px team-round settings dialog for round name, schedule, and stage type; leave the existing singles/doubles round dialog unchanged. Use a shared three-column grid: Round Name in column one and Team Distribution Method across columns two and three on row one; Start Day, Round Start Time, and End Day in columns one, two, and three on row two; Round Format across columns one and two and Spots per direction in column three on row three.
- [ ] Offer Crossover Up, Crossover Down, Crossover Up and Down, Neighboring Seeds Below, Neighboring Seeds Above, and Neighboring Seeds Below and Above as round pairing choices. Show one shared Spots per direction control with values 1 and 2 for these formats; keep it visible but disabled for Round Robin and Single Elimination.
- [ ] Add round-level `endDay`, inclusive and initialized to the selected Start Day, so a round remains single-day by default and its unassigned matchup cards can be offered on any day in the configured range. Display weekday names mapped to 1-based tournament-day ordinals.
- [ ] Add round-level **Team Distribution Method** choices `BALANCED` and `COMPRESSED` for initial rating-based allocation only; exclude feeder-derived placements.
- [ ] Add a Match Format tab to the team division dialog for team-match rules and ordered match sequence; keep table count and captain instructions on General Settings.
- [ ] Represent preliminary **Down** and **Up** as distinct ordered crossover rounds.
- [ ] Add team division settings for rating-based assignment, team capacity, and group size without conflating division capacity with teams per round-robin group.
- [ ] Add team-specific `teamsPerGroup`, `teamsToSeed`, and `teamsToAdvance` fields; derive the number of groups from assigned team count and group size.
- [ ] Expose the existing division `drawMethod` for team Round Robin grouping with Snake and Division choices; keep it separate from crossover placement and round type.
- [ ] Add prior-round feeder settings for source round (`previousRoundIdx`), source pool type (`previousPoolType`), source division when applicable (`previousDivisionIdx`), and `previousRoundTeamRankingStart` / `previousRoundTeamRankingEnd`. Apply the inclusive range to every group in the selected source pool.
- [ ] Allow separate destination divisions to consume non-overlapping finish ranges from the same source pool; validate feeder overlaps and unassigned qualifiers. Keep the actual 2025 JOOLA preliminary-to-division mapping director-configured because the supplied files do not establish it.
- [ ] Add snake placement configuration and adjacent-row pairing configuration.
- [ ] Configure Down pairings across A–B, C–D, etc.; configure Up pairings across B–C, D–E, etc.
- [ ] Add a configurable top-division Down Round bye count, apply it to the highest-ranked Division A positions, and validate it against the division size.
- [ ] Preview Division A bye positions and the corresponding unmatched Division B positions under same-position pairing; show later matchups as they are generated from updated positions and results.
- [ ] Ensure Up round setup can refer to division positions updated by Down round results.
- [ ] Use the Down round's post-swap division rosters as the Up round's entrant source; order teams inside each assigned division by team rating before creating Up pairings.
- [ ] Add team-aware labels and inputs to the division dialog (Teams per Group, Teams to Seed, Teams to Advance, feeder source round/pool, source division when applicable, and ranking range).
- [ ] Keep division table/group settings separate from team-match slots; do not apply the individual-event Number of Games setting to a team event's singles/doubles match slots.
- [ ] Distinguish initial rating-based division placement from current division membership carried into later crossover rounds; keep both separate from round direction and hide unsupported generic draw methods for team events.
- [ ] Update server and client models, defaults, copy constructors, JSON mapping, and editing controls together.
- [ ] Update the round copy constructor to preserve `day`, `endDay`, and team division distribution settings.
- [ ] Retain the existing ordered round columns, division cards, manual add/edit/delete actions, and reset flow.
- [ ] Preserve loading and editing of existing individual round configurations.

**Done when:** a director can configure Down, Up, and Round Robin stages and divisions in the existing rounds editor without generating actual matches.

## Phase 3 — Team quick-start and division preview

- [ ] Offer quick-start choices for Neighboring Seeds (2 Above, 2 Below), One Up, One Down, One Up and One Down (as two ordered rounds), and Round Robin formats, with a final-stage choice where applicable.
- [ ] For Team events, hide the individual/doubles Getting Started templates and show team preliminary templates, final-stage choices, and Build from scratch.
- [ ] Generate the selected editable team rounds in order; generate Down before Up for the One Up and One Down template.
- [ ] Initialize team divisions with a format preset and allow each division's format to be changed or copied into Custom independently.
- [ ] Reuse consistent division names and identities across all generated rounds.
- [ ] Configure preliminary group count and maximum size independently from competition division capacity and `teamsPerGroup`.
- [ ] Support balanced preliminary group sizes; for 199 teams in 16 groups with maximum size 13, produce seven groups of 13 and nine groups of 12.
- [ ] Assign consecutive team-rating bands across preliminary groups using alternating snake directions; for a partial final band, preserve balanced group sizes.
- [ ] Implement `TeamConflictFinder` beside `ConflictFinder`; compare every known roster-member state across all teams in each preliminary group, ignore unknown states, and do not infer clubs or apply club-conflict rules.
- [ ] Run team state-conflict detection and resolution using swaps only between teams at the same seed position across groups; mark both teams in every shared-state pair with a purple conflict marker and use a neutral marker when no shared-state conflict exists.
- [ ] Show remaining state conflicts and support director-made same-seed-position swaps between groups before draw generation; refresh seed/order-dependent matchups and persist the approved group membership, seed order, and team conflict status.
- [ ] Derive planned division count from event capacity and target division size (default 8).
- [ ] Balance actual entries across the planned divisions so their sizes differ by no more than one.
- [ ] Preview team rating order, snake placement, initial division memberships, division sizes, and boundary ties; explain that later crossover matchups depend on prior results and are generated in sequence.
- [ ] Include the top-division bye count in the quick-start configuration and preview the affected Down Round pairings.
- [ ] Allow the director to review and make permitted manual assignment/capacity changes before draw generation.
- [ ] Keep quick-start configuration creation separate from actual draw generation.
- [ ] Keep manual Add Round/Add Division available and make Reset's effect clear.

**Done when:** one action creates the selected editable stage structure and directors can inspect division assignments before generating draws.

## Phase 4 — Preliminary group formats, pairing, and division movement

- [ ] Generate one fixture per unique same-group pair with seed-position distance 1 or 2; for group size N >= 2, verify the fixture count is `2N - 3` (21 for 12 teams; 23 for 13).
- [ ] Persist the exact reviewed preliminary group and seed snapshot so rating changes cannot rebuild the generated draw.
- [ ] Invoke `TeamConflictFinder` from `DrawService.generateDraws` after preliminary team assignment and before draw items are saved; store the team-level conflict type on each affected team draw item, using a team-specific conflict enum value rather than overloading the individual-player `LIVES_NEARBY` type.
- [ ] Update the team branch of `DrawController.listAll` to retrieve team names, roster member names/states, and the saved team conflict type together with the draw items, following the individual draw response enrichment pattern. The client renders the returned conflict status and does not infer it independently.
- [ ] Update the team branch of `DrawController.update` to collect all draw items in both groups affected by a same-position swap, rerun `TeamConflictFinder`, and persist refreshed conflict markers along with the updated team placements.
- [ ] For Neighboring Seeds preliminary groups, restrict state-conflict adjustments to same-seed-position swaps across different groups; update conflict indicators and neighboring matchups after each swap.
- [ ] Build the preliminary Draws view modes as **Groups**, **Direct Seeds**, and **Matchups**, keeping the mode controls fixed above the scrollable panel.
- [ ] In **Groups**, show four temporary group tables per row, with **Seed**, **Rating**, **Team** (team name and member states on two lines), **Members**, and **Conflict** columns. Keep team state-conflict markers visible and provide a member-roster popup through a panel-level overlay that does not change panel scrolling.
- [ ] In the Neighboring Seeds format, make **Direct Seeds** a content-width table matching the Groups column styling and order, including the Round Robin destination; make **Matchups** one group table per row with neighboring-seed opponent columns and no Conflict or Members columns.
- [ ] In the division-crossover Preliminary format, retain the Direct Seeds view and show “No seeds were configured for this round.” when empty; make **Matchups** two group tables per row with **Seed**, **Rating**, **Team**, **1 Up**, and **1 Down** columns, without Conflict or Members columns.
- [ ] For Neighboring Seeds Groups, allow manual same-position swaps only between different groups; do not change seed positions or cascade other teams.
- [ ] For division-crossover Groups, show drag handles only on eligible group-boundary teams, excluding the overall first and last teams. Accept drag start from the handle, show valid drop targets with a darker background and thicker outline across the entire row, and reject invalid rating-order drops.
- [ ] Show a blank, seeded empty row when a group has room. Match the populated row height and separator, vertically center the seed, and allow rating-valid drops into the empty position so directors can reverse earlier moves.
- [ ] Insert a dragged crossover team at the selected target row and push overflow through subsequent groups, preserving rating order and allowing group sizes to change. If the dropped-on team has the same rating, offer **Swap Teams**, **Push Down**, or **Cancel**; Cancel must leave placements unchanged.
- [ ] Support **Undo Move** for the last accepted preliminary crossover swap or push-down cascade; restore the previous group assignments and derived seeds, conflict markers, and matchup display. Lock manual rearrangement when any matchup in the round has a recorded score, and unlock it only after scores are cleared.
- [ ] After every accepted manual move, persist changed team placements and refresh seeds, state-conflict markers, and the relevant neighboring-seed or crossover opponent display.
- [ ] Expose preliminary group finish positions as feeder sources for later stages, with source round/pool configured explicitly; do not infer the 2025 mapping.

- [ ] Implement team rating ordering and snake division placement from the approved assignment snapshot.
- [ ] Generate Down matchups one at a time across adjacent division rows A–B, C–D, etc., matching equal row positions; show byes and the next matchup based on current positions.
- [ ] Exclude the configured highest-ranked Division A teams from Down pairings and show the corresponding unmatched Division B positions.
- [ ] Record Down match outcomes.
- [ ] For every upset (higher-division team loses), swap the two teams' division memberships.
- [ ] Resort affected divisions by team rating after each swap, preserve configured division capacities, and use the updated positions to generate the next matchup in the same round.
- [ ] Snapshot updated team positions and assignments after Down.
- [ ] After Down is complete, generate Up matchups one at a time across B–C, D–E, etc. from the updated placements, matching equal row positions.
- [ ] Record each Up match outcome and apply the same immediate swap and resort rule before generating the next matchup.
- [ ] Snapshot final division placements for the Round Robin stage.
- [ ] Persist generated fixtures, match results, division assignments, and rating/order snapshots independently of editable event configuration.
- [ ] Reject or clearly report impossible pairing/capacity configurations rather than silently omitting teams or matches.

**Done when:** each team's Down and Up opponents, upset movements, byes, and final division are reproducible from saved configuration and match outcomes.

## Phase 5 — Giant Round Robin by division

- [ ] Resolve each division's feeder placements by selecting the configured ranking range from every group in its configured source round/pool; require a source division only for division-based pools.
- [ ] Keep division capacity separate from `teamsPerGroup`; derive the group count from the number of teams assigned.
- [ ] Verify examples: 8 teams with 4 per group create two groups of four; 14 teams with 7 per group create two groups of seven.
- [ ] Use the configured team draw method to distribute teams across groups, balancing group sizes when counts do not divide evenly.
- [ ] Apply the configured team match format to each team-vs-team fixture.
- [ ] Preserve applicable match game, points, table, and scheduling settings.
- [ ] Start round-robin standings without carried crossover scores; use preliminary outcomes for division placement only.
- [ ] Persist round-robin membership and fixtures so later rating changes do not alter generated draws.

**Done when:** every team is placed in the post-Up division and receives the configured round-robin schedule there.

## Phase 6 — Guide-based advancement format

- [ ] Add preliminary round-robin groups followed by Championship/Class A/Class B or director-defined final events.
- [ ] Configure team finishing positions that feed each final event.
- [ ] Keep finish-based placement distinct from direct rating-based Division A/B placement.
- [ ] Add further combinations or crossover pairing variants only after their rules are specified.

## Cross-cutting compatibility

- [ ] Keep `TournamentRoundsConfiguration` as the parent for ordered stages; extend with optional JSON fields where practical.
- [ ] Keep Java and TypeScript representations aligned.
- [ ] Keep team-only fields hidden/ignored for individual events.
- [ ] Deep-copy nested round, division, team format, and crossover configuration when cloning events.
- [ ] Never use player ranking fields to represent team rating placement or crossover movement.
