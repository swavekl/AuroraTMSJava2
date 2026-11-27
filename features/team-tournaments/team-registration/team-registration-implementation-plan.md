# Team Registration Implementation Plan

## Objective

Complete team registration so that roster membership, each player's tournament entry, and the player's team event
entry remain consistent through edits, confirmation, discard, expired-cart cleanup, and pre-deadline team withdrawal.
The detailed domain decisions are in [Team Registration and Membership Management SDD](team-registration-sdd.md).

## Decisions to implement

- Keep membership/participation status (`TeamEntryStatus`: `INVITED` / `CONFIRMED` / `WITHDRAWN`) separate from roster edit state.
- Enforce one team membership or invitation per player per team event. A player must leave the existing team or have the existing invitation canceled and removed before another team can invite them.
- Show a **Team Event** step to a non-captain instead of **Team Builder**. Use one left-justified statement, “You have been invited to join:”, followed by the single team name and an **Accept** button. If the player does not accept, their status remains `INVITED`.
- The normal flow is that the captain confirms team registration before the invitee responds; the invitee normally sees `rosterStatus = ENTERED` and acceptance is saved immediately without advancing through the wizard.
- Add `TeamRosterStatus` to `TeamMember`: `PENDING_ADDITION`, `ENTERED`, and `PENDING_DELETION`.
- Associate pending roster changes with `TeamMember.cartSessionId`.
- Stage team roster edits in the cart. Confirm commits them; discard restores the original roster state.
- Put one transactional, idempotent `TeamService.reconcileTeam(teamId, cartSessionId, decision)` operation on `TeamService` for confirmation and discard. Include captains and members with pre-existing event entries.
- Each active roster member's `TeamMember.tournamentEntryFk` must identify that member's `TournamentEntry`; the corresponding team event entry must have the right event and `teamFk`.
- Enforce one `TournamentEventEntry` per tournament/event/tournament-entry regardless of status; resolve existing duplicates before applying the stronger constraint.
- Before the registration deadline, whole-team withdrawal removes that team's roster and team-event entries while preserving player tournament entries and all individual/doubles entries. After the deadline, withdrawal is a separate tournament-director process that preserves draw, score, and schedule history.
- Freeze self-service roster changes and invitation acceptance at the registration deadline (or an earlier published-draw freeze set by the tournament director). Server-side checks must reject late add, remove, transfer, and acceptance operations. Post-freeze corrections are a tournament-director workflow with an audit trail and explicit review of combined ratings, draws, and schedules.
- Expired-cart cleanup uses the same discard reconciliation. Abandoned-entry cleanup must respect references from `TeamMember`.
## Implementation phases

### 1. Persist explicit roster edit state

**Main Java files:** `TeamMember.java`, new `TeamRosterStatus.java`, `TeamService.java`, team repositories.

**Client files:** `team-member.model.ts`, `team-builder.component.ts`, `entry-wizard.component.ts`,
`entry-wizard-container.component.ts`, the client NgRx `TeamService`, and a focused team-invitation screen/route.

- Add `TeamRosterStatus` as a string-persisted enum and add `rosterStatus` to `TeamMember`. Add `WITHDRAWN` to
  `TeamEntryStatus` and a nullable `statusBeforeWithdrawal` field to restore membership if the withdrawal cart is
  discarded.
- Define how existing rows are initialized as `ENTERED`; keep `TeamEntryStatus` for invitation/participation state.
- Enforce at most one `TeamMember` row per player and team event, including pending additions/deletions. Validate in
  `TeamService.save` and reject duplicate invitations in the server. Disable or reject adding a player in Team Builder
  if they already belong to or have an outstanding invitation for another team in that event.
- Allow a new invitation only after the previous invitation is canceled/removed or the previous team membership has
  been withdrawn and its removal confirmed.
- Stage new roster members as `PENDING_ADDITION`; stage removal of committed members as `PENDING_DELETION`.
- If a pending addition is removed in the same cart, cancel that staged row. Do not stage a committed removal for it.
- Keep `cartSessionId` on pending member rows and reject conflicting edits owned by another active cart.
- Save all roster edits with the active cart ID. Do not rely on a transient team cart ID to recover pending changes.
- Ensure the client displays invitation acceptance and pending roster edits as separate information and handles save errors.
- Show a **Team Event** step to a non-captain with the single outstanding invitation. Display “You have been invited to join:”
  once, then the team name and a short **Accept** button; the invitation wording makes a separate `INVITED` label redundant. Omit event details, roster, roster editing, and cart controls;
  the tournament-entry context identifies the event. After acceptance keep the team name visible, show read-only `CONFIRMED` directly beneath it, hide **Accept**, and show a concise result. If the player does nothing,
  keep them `INVITED`.
- After a successful accept response, show the team name with read-only `CONFIRMED` below it and a concise acceptance confirmation; persist immediately. The player must press **Next** to continue through the wizard; cart confirmation is not required to accept. On later visits, render the Team Event step in its later-return state for `CONFIRMED` members; show the event name, team name, and read-only `CONFIRMED` status while leaving unrelated event add/drop actions available.
- At the registration deadline or earlier published-draw freeze, remove self-service team roster actions and reject them
  server-side, including invitation acceptance. Show confirmed team membership read-only. Route exceptional post-freeze
  changes through an audited tournament-director workflow that reviews rating, draw, and schedule effects.
- Define and display all three Team Event step states: before acceptance, show “You have been invited to join:” with the
  team name and **Accept**, without an `INVITED` label; after successful acceptance, retain that sentence and show the
  team name with read-only `CONFIRMED`, “Invitation accepted.”, and **Next**; on a later return, show “You are a member of
  a team in the [event name] event:” with the team name and read-only `CONFIRMED`, plus **Next** and no **Accept** or
  acceptance message. **Next** continues wizard navigation after acceptance is saved.
- Route acceptance through member-scoped `TeamService.acceptInvitation(teamId, memberId)`, not by saving the full team
  roster. Verify the authenticated user is accepting their own invitation.
- Acceptance changes only `TeamEntryStatus` (`INVITED` to `CONFIRMED`). Preserve `rosterStatus` and `cartSessionId`; it
  does not confirm the cart. For a committed roster row, ensure the single team event entry links to this team. For a
  pending addition, preserve cart ownership and defer event-entry linking to `reconcileTeam`.
- A member withdrawal stages `TeamEntryStatus.WITHDRAWN` plus `rosterStatus=PENDING_DELETION`; on cart discard restore
  `statusBeforeWithdrawal`, and on confirmation remove the member row and only their team event entry.

**Acceptance:** team registration prevents duplicate invitations or memberships per player/event; a player can join a
new team only after the prior invitation/membership has been removed; invitation acceptance does not overwrite pending
cart state; an accepted invitation is not shown again on later wizard visits; confirmed membership is read-only there
while other event add/drop remains available; server-side freeze rules reject self-service roster changes after the
deadline; withdrawal and cart transitions match the SDD table.
### 2. Implement team reconciliation

**Main Java files:** `TeamService.java`, `TeamMemberRepository.java`, `TournamentEntryService.java` / repository,
`TournamentEventEntryService.java` / repository.

- Implement `TeamService.reconcileTeam(teamId, cartSessionId, decision)` as one transaction, locking the team and
  relevant member and event-entry rows.
- Validate every non-null `TeamMember.tournamentEntryFk` against both profile ID and tournament ID.
- If the reference is missing, resolve by tournament and profile: create if absent, reuse exactly one match, and reject
  ambiguous duplicates. Persist the resolved ID to `TeamMember`.
- For every retained member, including the captain, find the team event entry by tournament entry plus event. Create
  only if absent; repair an unassigned `teamFk`; accept a link already pointing to this team; reject a link to another
  team. Preserve valid entered/waiting-list state and only transition pending entries owned by this cart.
- `CONFIRM`: promote additions to `ENTERED`; remove pending-deletion roster rows and only their team event entries.
- `DISCARD`: remove pending additions and their cart-created event entries; restore pending deletions and their prior
  event-entry state. Preserve event entries that predated the cart.
- Clear cart ownership after successful processing. A retry after success is a no-op; a failure rolls back or remains
  safely retryable.
- Do not remove a player's `TournamentEntry` here. Apply existing payment and remaining-event ownership rules in the
  appropriate cleanup path.

**Acceptance:** repeated confirm/discard processing cannot duplicate rows, create duplicate event entries, or steal an
entry linked to another team. Captain-only teams and members with existing unlinked event entries are reconciled.
`TeamService` has no dependency on `EventEntryStatusService` or the cleanup jobs; those callers invoke the team-owned
operation.

### 3. Stage changes in `TeamService` and remove event-based reconciliation

**Main Java files:** `TeamService.java`, `TeamController.java`, `TeamChangedEvent.java`,
`TeamChangedEventPublisher.java`, `TeamChangedEventListener.java`.

- Make `TeamService.save` validate and persist staged roster statuses and cart IDs, including for a captain-only team.
- Remove the captain-only event suppression assumption.
- Remove the `TeamChangedEvent` publication and listener path for team registration changes, including asynchronous
  creation/deletion of team event entries. Do not use an asynchronous event to invoke `TeamService.reconcileTeam`.
- Remove `TeamChangedEventPublisher`, `TeamChangedEvent`, and `TeamChangedEventListener` if they have no remaining
  non-registration consumers. If another consumer is discovered, retain only that unrelated notification behavior;
  registration persistence remains synchronous.
- Ensure roster staging and reconciliation use stable team/member identifiers, not only a profile-ID diff that loses
  cart transition context.

**Acceptance:** saving a roster edit does not commit the roster or mutate a pre-existing team event entry outside the
cart lifecycle; every pending change is discoverable by team and cart ID.

### 4. Wire confirmation and discard

**Main Java files:** `EventEntryStatusService.java`, `TeamService.java`, `CartSessionService.java`.

- On `confirmAll`, synchronously find all teams with pending member rows for the cart and call
  `TeamService.reconcileTeam(..., CONFIRM)` before finishing the cart session.
- On `discard`, synchronously find affected teams by persisted pending member rows/cart ID and call
  `TeamService.reconcileTeam(..., DISCARD)`, even when no team event entry exists yet.
- Ensure the ordinary event-entry confirmation/discard loops skip team event entries handled by reconciliation so each
  row transitions exactly once.
- Keep the team roster, team event entries, cart state, and entry counts consistent within one transaction or a retryable
  equivalent boundary.

**Acceptance:** confirmation commits both roster and entry changes; discard restores both; a failure does not mark the
cart finished while pending roster changes remain.

### 5. Integrate periodic cleanup jobs

**Main Java files:** `CleanupExpiredCartSessionJob.java`, `CleanupAbandonedTournamentEntriesJob.java`,
`TeamService.java`, team-member repositories.

- In `CleanupExpiredCartSessionJob`, synchronously find teams with pending roster rows for each expired cart, including
  carts with no team event-entry rows, and call `TeamService.reconcileTeam(..., DISCARD)` before finishing the session.
- Exclude team event entries reconciled by the service from the job's generic delete/restore loop. Preserve its handling
  of individual, doubles, and other non-team event entries.
- Finish an expired cart only after cleanup succeeds; keep session cleanup atomic or safely retryable.
- In `CleanupAbandonedTournamentEntriesJob`, retain any tournament entry referenced by a `TeamMember`, unless the
  owning pending roster has first been reconciled. Never delete an entry and leave a dangling member reference.
- Preserve existing event counts, payment/refund checks, and player/TD notifications. If an entry is considered for
  removal, re-check event entries, member references, and payment/refund ownership.

**Acceptance:** an abandoned browser session returns the roster and event entries to the pre-cart state, including when
only a pending roster row exists; cleanup cannot delete a tournament entry still referenced by a team member.

### 6. Implement pre-deadline whole-team withdrawal

**Main Java files:** `TeamService.java`, `TeamController.java`, team and member repositories,
`TournamentEventEntryService.java`, `TournamentEventListener.java`, and matchup/draw persistence services if records
already reference the team.

- Add a server-enforced withdrawal operation that checks the tournament registration deadline.
- In one transaction, remove the withdrawing team's team-event entries and its `TeamMember` and `Team` rows.
- Scope event-entry deletion to the team's event and its members. Preserve each player's `TournamentEntry` and every
  individual/doubles event entry.
- Handle legacy event entries with an unassigned `teamFk` only when the team/event/member relationship uniquely
  identifies them; do not delete a row associated with another team.
- Invalidate or remove existing matchup/draw/schedule references before deleting the team, so no dangling records
  remain.
- Use existing payment/refund ownership rules for refunds or any later cleanup of an otherwise orphaned tournament
  entry. Do not cascade-delete a player's tournament entry as part of team withdrawal.
- Reject self-service team withdrawal after the deadline; preserve that as a separate TD workflow.

**Acceptance:** withdrawing one team removes only that team's roster and team event entries; its players retain their
tournament registration and other event entries. A post-deadline request is rejected by the server.

### 7. Verify entry views and scheduling links

**Main Java files:** `TournamentEntryInfoService.java`, team query services, and the future `PlayerScheduleService` path.

- Confirm the tournament entry view continues to derive entered-event display from a player's `TournamentEventEntry`.
- Confirm team roster views exclude pending additions/deletions from committed roster counts as required by the product
  behavior, while allowing the editing captain to see staged changes in their cart.
- Confirm scheduling lookup can find each committed member's team using the team event entry's `teamFk`.
- Add diagnostics or repair tooling for legacy active team event entries with `teamFk == 0`, if needed for existing data.

**Acceptance:** the tournament entry view shows the team event for every committed roster member, and each member's
team event entry resolves to exactly the current team for matchup scheduling.

## Verification scenarios

Add automated coverage during implementation for:

- captain-only team creation and captain `teamFk` reconciliation;
- new member addition, invited-to-confirmed acceptance, cart confirmation, and discard;
- committed member removal, discard restoration, and add-then-remove within one cart;
- member with no `TournamentEntry`, exactly one existing entry, stale/wrong `tournamentEntryFk`, and duplicate entries;
- duplicate invitation/membership attempt for the same player/event is rejected; inviting the player to a new team
  succeeds only after the prior invitation or membership is fully removed;
- pre-existing event entry with no `teamFk`, same-team `teamFk`, and conflicting other-team `teamFk`;
- repeated confirm/discard calls and failure/retry behavior;
- expired-cart cleanup with event rows, without event rows, and with both additions and removals;
- abandoned-entry cleanup when a team member still references the entry;
- whole-team withdrawal before deadline preserving individual/doubles entries and after-deadline rejection;
- team withdrawal when matchup/draw references exist.

## Completion criteria

- The SDD status transitions are implemented and documented in code.
- All confirmation, discard, expiration, and withdrawal paths use the same reconciliation rules.
- No supported path leaves an active roster row without a valid player event entry, deletes unrelated event entries, or
  leaves a `TeamMember.tournamentEntryFk` or matchup record dangling.
- The verification scenarios above pass in the relevant Java and Angular test suites.

