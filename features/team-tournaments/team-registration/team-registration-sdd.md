# Team Registration and Membership Management: SDD

## Status

Proposed. This document records the current Java and Angular registration flow for team events, identifies the
registration behavior already implemented, and specifies the consistency requirements for team rosters and per-player
tournament event entries. It is intended to guide follow-up implementation; it does not change the current code.

## Purpose and scope

A team registration has two related representations:

1. A `Team` and its `TeamMember` rows represent the named roster, captain, member invitation status, and payer.
2. Each participating player has an individual `TournamentEntry` for the tournament and a
   `TournamentEventEntry` for the team event. The team event entry links the player's tournament entry to the team
   event and records `teamFk` for tournament entry views and later team scheduling.

This SDD covers creating a team, adding/joining members, confirming membership, removing members, and keeping those
representations consistent through registration confirmation or discard. Team draws, matchup designation, lineups,
and scoring are specified elsewhere.

## Existing Java and persistence model

### `Team`

`Team` persists the event (`tournamentEventFk`), team name, calculated rating, entry price, payer tournament-entry ID,
and the roster. Its `teamMembers` relationship is one-to-many with cascade and orphan removal. The class provides
`addTeamMember` and `removeTeamMember` helpers to maintain the relationship.

### `TeamMember`

`TeamMember` persists a roster row with its team relationship, player `profileId`, captain flag, `TeamEntryStatus`,
optional `tournamentEntryFk`, event ID, and cart session ID. `TeamEntryStatus` currently has `INVITED` and `CONFIRMED`.
Player name and rating are transient display values.

### `TournamentEntry` and `TournamentEventEntry`

`TournamentEntry` is the per-player tournament registration. `TournamentEventEntry` is the per-player event selection;
it stores `tournamentEntryFk`, `tournamentEventFk`, event-entry status, cart session, price, and `teamFk`.
`teamFk` is a primitive `long` and defaults to zero when it is not explicitly set. The entity's unique constraint
includes tournament, event, tournament entry, and status. Because status is part of the current key, it may permit
duplicate logical rows for the same player/event under different statuses. Clean up any duplicates and enforce one
`TournamentEventEntry` per tournament, event, and tournament entry regardless of status. The service must also
lock/recheck this identity during acceptance and reconciliation.

The two status fields serve different purposes: `TeamMember.status` describes roster acceptance, while
`TournamentEventEntry.status` describes registration/cart state (`PENDING_CONFIRMATION`, `ENTERED`,
`PENDING_DELETION`, and related values). They must not be treated as interchangeable.

### Proposed `TeamMember` statuses

Extend the membership status to represent an accepted member who later withdraws, and add a separate `rosterStatus`
field using a `TeamRosterStatus` enum. Preserve the prior membership status while a withdrawal is pending so a
discard can restore it; this can be a nullable `statusBeforeWithdrawal` field set only for a staged withdrawal.
`WITHDRAWN` is the pending withdrawal reason/state; after confirmation the member row is removed. It is not a durable
withdrawal-history record.

```java
public enum TeamEntryStatus {
    INVITED,
    CONFIRMED,
    WITHDRAWN
}
```

```java
public enum TeamRosterStatus {
    PENDING_ADDITION,
    ENTERED,
    PENDING_DELETION
}
```

`TeamEntryStatus` records invitation/participation state: `INVITED` means no acceptance response has been recorded,
`CONFIRMED` means the player accepted this team, and `WITHDRAWN` means a previously accepted player left this team.
Enforce one `TeamMember` row per player and team event, including pending invitations and cart changes. A player must
leave the current team or have the existing invitation canceled and removed before another team can invite them.
Validate this in `TeamService.save` and enforce it in the persistence layer where supported. `WITHDRAWN` rows are
inactive and must not count toward the team's active roster, rating, or player limits. An active team event entry links
to that player's one team.
`TeamRosterStatus` answers whether the roster membership is committed or has an unconfirmed cart change. A team member
may therefore be `INVITED` and `PENDING_ADDITION` at the same time. `TeamMember.cartSessionId` identifies which cart
owns a pending roster change. The team roster transition must be coordinated with the corresponding
`TournamentEventEntry` transition.

| Scenario | Point in flow | Membership status (`INVITED` / `CONFIRMED` / `WITHDRAWN`) | Roster status (`TeamRosterStatus`) | Result |
|---|---|---|---|---|
| Happy path: add member | Captain adds a member who has not accepted yet | `INVITED` | `PENDING_ADDITION` | Stage the invitation under the active cart. Do not create an active team event entry until one invitation is accepted. |
| Happy path: add member | Member accepts before the cart is confirmed | `CONFIRMED` | `PENDING_ADDITION` | Acceptance is recorded; the roster addition is still uncommitted. |
| Happy path: add member | Cart is confirmed | `CONFIRMED` | `ENTERED` | Commit the accepted roster member and ensure their team event entry. If still unaccepted, keep an invitation row as `INVITED` without an active team event entry. |
| Discard: add member | Cart is discarded while the addition is pending | Either status | Row removed | Remove the staged roster/invitation row and any team event entry created for this cart. Apply existing payment/ownership rules before deleting an otherwise unused `TournamentEntry`. |
| Discard: remove member | Existing member is marked for removal, then cart is discarded | Preserve prior acceptance status | `PENDING_DELETION` → `ENTERED` | Retain the roster member and restore/retain their active team event entry. |
| Remove member | Existing member is marked for removal | Preserve prior acceptance status | `ENTERED` → `PENDING_DELETION` | Keep the row and event entry pending until cart confirmation. |
| Remove member | Cart is confirmed | Prior acceptance status is no longer relevant | Row removed | Remove the roster row and its team event entry together. |
| Member withdraws | Accepted member requests withdrawal in a cart | `CONFIRMED` → `WITHDRAWN` (save prior status) | `ENTERED` → `PENDING_DELETION` | Stage the withdrawal. On confirmation, remove the member and only their team event entry; on discard, restore the prior membership status and `ENTERED`. |
| Player changes teams | Player leaves Team X before Team Y invites them | Team X: `CONFIRMED` to `WITHDRAWN` | `ENTERED` to `PENDING_DELETION`; confirm removal before a new invitation | Remove the old roster membership and its team event entry first. Team Y may then invite the player; accepting that invitation creates/links the one team event entry to Team Y. |
| Add then remove in same cart | A `PENDING_ADDITION` member is removed before confirmation | Either status | Row removed | Cancel the staged addition directly; no committed removal or restoration is needed. |

For a newly created team, the captain follows the same roster lifecycle: normally `CONFIRMED` plus
`PENDING_ADDITION`, becoming `CONFIRMED` plus `ENTERED` when the cart is confirmed. Any special case for a captain who
already has a team event entry must still reconcile that entry's `teamFk` and avoid creating a duplicate.

### Invitation acceptance flow

In the registration wizard, show a **Team Event** step to a non-captain with an outstanding invitation instead of the
captain's **Team Builder** step. Keep it left-justified and show the statement “You have been invited to join:” once,
then one row with the team name and a short **Accept** button. The invitation wording communicates the pending state, so do not repeat it with an `INVITED` label. Do not show roster-edit or cart controls. If the player
does not accept, the status remains `INVITED`; inactivity is not a decline.

Show the Team Event step in these three states:

| Scenario | Introductory sentence | Team row | Actions and result |
| --- | --- | --- | --- |
| Before acceptance (`INVITED`) | “You have been invited to join:” | Team name only; omit a redundant `INVITED` label. | Show **Accept**. If the player does nothing, status remains `INVITED`; inactivity is not a decline. |
| Accept succeeds | Keep the invitation sentence visible. | Team name with read-only `CONFIRMED` directly beneath it. | Hide **Accept**, show “Invitation accepted.”, and show **Next**. Save acceptance immediately; pressing **Next** advances the wizard. |
| Later wizard return (`CONFIRMED`) | “You are a member of a team in the [event name] event:” | Team name with read-only `CONFIRMED` directly beneath it. | Do not show **Accept** or the acceptance confirmation; show **Next** to continue the wizard. Other eligible event add/drop actions remain available. |

Do not show roster-edit or cart controls on this step. If the player returns while still `INVITED`, show the before-acceptance
state. If membership is confirmed, show the later-return state instead of another invitation prompt.

Enforce one team membership or outstanding invitation per player per team event. To switch teams, the player must
leave the current team first; for an unaccepted invitation, the team must cancel that invitation before another team
can invite the player. Do not show multiple simultaneous team invitations. After the old membership/invitation has been
removed, the new team may invite the player.

Team roster changes are self-service only before the tournament's registration deadline. At the deadline, freeze team
membership so a player cannot accept a new invitation, leave or switch teams, or be added/removed through the entry
wizard. This protects combined team ratings used for seeding and draws, and prevents player changes from invalidating
published draws or schedules. Enforce the deadline on the server for all roster mutation and invitation-acceptance
operations; hiding controls in the client is not sufficient. After the deadline, only a tournament director may make a
necessary correction through an audited administrative workflow that recalculates affected ratings and explicitly
reviews draw and schedule impacts. The deadline is the default freeze point; if draws are published earlier, the
tournament director may freeze rosters earlier and that freeze must also be enforced server-side.

The normal sequence is that the captain confirms team registration before the invitee responds. Acceptance changes
only `TeamEntryStatus` from `INVITED` to `CONFIRMED` and saves immediately; the player need not advance through the
wizard for acceptance. If the player needs to renew expired USATT membership, they may continue through registration
and the separate membership-payment steps. Those steps do not gate invitation acceptance.

After a successful acceptance response, keep the team name visible, show its read-only `CONFIRMED` status directly beneath it, and hide **Accept**; show a concise confirmation
(for example, “Invitation accepted. You are joining 5C Stars.”). The response is persisted immediately; do not require
the player to press Next or confirm the cart just to accept; after acceptance is saved, the player presses **Next** to
continue through the wizard. On a later wizard visit, show the Team Event step in its later-return state: “You are a
member of a team in the [event name] event:” followed by the team name and read-only `CONFIRMED` status. The player may
still add or drop other eligible events. If the player
has an outstanding `INVITED` membership, show the Team Event step again with **Accept**. After the registration freeze,
show confirmed membership read-only and do not offer self-service team roster changes.

If the roster row is already `ENTERED`, acceptance ensures one team event entry linked to that team. If the invitation
is still `PENDING_ADDITION`, acceptance preserves its cart status and lets `reconcileTeam` create/link the event entry
when the captain confirms that cart. A cart discard removes that pending roster addition even if the player accepted;
this is an edge case because invitations normally follow team registration.

If a confirmed member withdraws from the team event or tournament, set `TeamEntryStatus.WITHDRAWN` and stage removal
with `TeamRosterStatus.PENDING_DELETION`. On confirmation, reconciliation removes that membership and only its team
event entry. On discard, restore the previous status and roster membership. This is a withdrawal from the current
team, not a decline or simultaneous transfer; another team may invite the player after the old membership is removed.
The player's other event entries change only as part of a separate event/tournament withdrawal.

Implement acceptance and withdrawal as member-scoped `TeamService` operations, not by submitting the full roster from
the Team Builder or invitation screen. Verify that the authenticated player is acting on their own membership and do
not overwrite another member's pending roster state or cart ID.
## Team Builder rating eligibility

Use the event-configured Team Eligibility Checker to validate the roster when a captain creates a team,
accepts/adds a member, edits the roster, or confirms team registration. The checker type is either **Combined Rating
Upper Bound** or **JOOLA Qualification**, or disabled when the event has no team rating eligibility rule. Validation is
server-side and applies to the projected
committed roster for the cart. Pending unaccepted invitations are not active roster members; accepted pending additions
are included in the roster that the cart would commit. Do not trust the client-calculated team rating as the eligibility
decision.

Each division-specific team event has its own event-level eligibility checker and limit. For example, teams enter the
**U3000 Teams** event; they do not choose a separate registration division. Show the event's configured combined-rating
calculation, rating date, limit, and the team's calculated value. For a U3000 ceiling, exactly 3,000 qualifies and a
value above 3,000 does not, using the event's configured Team Rating Calculation.

Team Rating Calculation and Team Eligibility Checker are separate event settings. The rating calculation options are
Average of All Players, Sum of top 3 players, Sum of top 2 players, and JOOLA algorithm. Choosing JOOLA algorithm
calculates JOOLA qualifying/seeding values and uses the seeding value as the event team rating; it does not select the
JOOLA eligibility checker. The checker independently selects None, Combined Rating Upper Bound, or JOOLA Qualification.

Show checker-specific values: for **Combined Rating Upper Bound**, the event's combined rating and maximum; for
**JOOLA Qualification**, the qualifying rating, highest qualifying-date player rating, spread cap, and seeding rating.
Show an **Eligible**, **Ineligible**, or **Not yet evaluable** state. Keep qualifying and seeding ratings distinct.
Label provisional values until their configured snapshot date passes. When the checker fails or required rating inputs
are missing, explain the reason and allow roster correction before registration freeze. The server must prevent
confirmation of an invalid roster unless an authorized, audited tournament-committee override applies.

Re-evaluate confirmed teams after nightly ratings updates for as long as their tournaments remain future events. If a
team becomes ineligible, direct the captain to Team Builder while registration is open. Once the roster is frozen,
show the status read-only and direct corrections to the tournament director. The shared rating formulas, cutoff-date
handling, nightly check, recipients, and duplicate-notice behavior are defined in the
[Ratings Eligibility Rechecks and Notifications SDD](../../ratings-eligibility-notifications/ratings-eligibility-notifications-sdd.md).

## Existing registration flow

### Client behavior

- `EntryWizardComponent` creates an empty team shell for a team event when no team is loaded. It includes the payer's
  `TournamentEntry` ID and the event's entry price.
- `TeamBuilderComponent` supports team-name editing, adding a roster member through profile search, joining an open
  team, confirming one's membership, changing the captain, and dropping a member. It recalculates the team rating from
  member ratings after roster edits.
- The first player joining an empty roster becomes captain and has `TeamEntryStatus.CONFIRMED`. A captain-added member
  is initially `INVITED`; a player joining an open team is `CONFIRMED`.
- Team changes are emitted to `EntryWizardContainerComponent`, which sends the team to the team API through the NgRx
  `TeamService` and reloads teams for the event after the request completes.
- Team listing can be filtered by event IDs and, for a player's entry view, by profile ID. `TeamService` hydrates member
  display names and eligibility ratings for those views.

### Server behavior

- `TeamController` exposes authenticated create, update, get, and list endpoints. Create and update both delegate to
  `TeamService.save`.
- `TeamService.save` captures the previously persisted member profile IDs for updates, persists the submitted team and
  roster through `TeamRepository`, then publishes a `TeamChangedEvent` for most saves. It suppresses the event for a
  newly created team whose only member is the captain, based on the assumption that the captain already has a team
  event entry.
- `TeamChangedEventPublisher` classifies the change as `CREATED` or `UPDATED` and carries the saved team, previous
  profile IDs, and cart session ID.
- `TeamChangedEventListener` handles the event asynchronously after the team transaction commits, running as a system
  principal. It diffs previous and current member profile IDs.
- For additions, the listener finds or creates the member's `TournamentEntry`, then creates a pending
  `TournamentEventEntry` if one does not already exist. A newly created event entry receives the team ID in `teamFk`,
  the current cart session, event price, and `PENDING_CONFIRMATION` status.
- For removals, the listener finds the member's team event entry and marks it `PENDING_DELETION` with the cart session
  ID. It does not immediately delete the entry.
- `EventEntryStatusService.confirmAll` confirms all event-entry changes for a cart session. Confirming a new entry
  changes it to `ENTERED`; confirming a pending deletion deletes it. It publishes a separate team-member event for
  confirmed team event additions/removals.
- `EventEntryStatusService.discard` deletes pending additions and reverts pending deletions to `ENTERED`. It does not
  revert the already-persisted `Team` roster.
- `CleanupExpiredCartSessionJob` deletes cart-owned pending event entries or restores event entries pending deletion.
  It does not currently reconcile `TeamMember` rows for that cart.
- `CleanupAbandonedTournamentEntriesJob` removes old tournament entries with no event entries and no payments/refunds.
  It does not currently check whether a `TeamMember` still references a tournament entry.
- `TournamentEventListener` handles confirmed team-entry changes. For a withdrawing tournament entry with no remaining
  event entries, it deletes the `TournamentEntry` only when there are no tournament-entry payments/refunds. It does not
  reconcile the `Team` or `TeamMember` records.
- `TournamentEntryInfoService` builds event IDs shown in the tournament entry information from
  `TournamentEventEntry` rows. The Angular entry view separately loads the team roster data by team event and player.
  This makes correct per-player event-entry creation important to the entry screen's event list, while correct team
  persistence remains necessary for the displayed roster.

## Current gaps discovered

The roster is saved before its corresponding event-entry changes are confirmed, and those changes are processed in an
asynchronous listener. The current flow therefore does not maintain a single commit/cancel boundary across the roster
and each member's event entry.

1. **Captain-only creation is not reconciled.** `TeamService.save` suppresses the change event for a new team with only
   its captain. The captain's existing team event entry is assumed, but this path does not verify or set its `teamFk`.
2. **Existing event entries are left untouched.** `makeEventEntry` creates an entry only when none exists. When one is
   found, it does not set or correct `teamFk`, status, or cart ownership. Existing entries can therefore remain
   unlinked from the team.
3. **New `TeamMember.tournamentEntryFk` is not reliably populated.** The addition listener may create a
   `TournamentEntry`, but it does not write that ID back to the corresponding persisted `TeamMember`. For members
   whose client-side `tournamentEntryFk` was null, the roster row can lack the relationship to the entry created for
   them.
4. **Discarding an addition can leave a roster-only member.** The saved `TeamMember` remains after discard removes its
   pending team event entry.
5. **Discarding a removal can leave an event-entry-only member.** The event entry is restored to `ENTERED`, but the
   saved roster remains without that member.
6. **Confirmed removal deletes the event entry but roster update is already independent.** This is eventually aligned
   when processing succeeds, but the two operations are not atomic; listener failure or delay can leave inconsistent
   data.
7. **Team deletion has no entry reconciliation.** `TeamChangedEventListener` currently does nothing for `DELETED`.
   `TeamController` does not currently expose a delete endpoint, but `TeamService.delete` exists and directly deletes
   the team row.
8. **Entry-row identity selection assumes one matching tournament entry.** The listener takes the first result from
   `listForTournamentAndUser`; behavior should be defined if duplicate tournament entries exist for a player.
9. **Scheduled cleanup does not reconcile pending team roster rows.** An expired cart can have its team event entry
   deleted or restored while the `TeamMember` remains pending. The abandoned-entry job can also consider deleting a
   `TournamentEntry` that a roster row still references if no event entry remains.

As a result, the scheduling design that resolves a player's team matchup through the team event entry's `teamFk` is
not guaranteed by the current registration implementation.

## Required behavior for the registration design

The implementation should enforce these invariants for each team event:

- Every active team member with `TeamEntryStatus.CONFIRMED` and `TeamRosterStatus.ENTERED`, including the captain, has
  exactly one relevant `TournamentEntry` and one logical `TournamentEventEntry` for the team's event.
- Multiple `INVITED` rows for different teams do not create multiple team event entries. Once a team is accepted, there
  is at most one `TournamentEventEntry` for the player's tournament entry and that team event, regardless of event-entry
  status; its `teamFk` points to the selected team.
- Each active `TeamMember.tournamentEntryFk` points to that member's tournament entry when one is required for the
  roster state.
- Each active member's team event entry points to that same tournament entry, has the correct event ID, and has `teamFk`
  equal to the member's one selected team. An unaccepted `INVITED` row is not an active team membership and must not
  create a competing active team event entry.
- An event entry that already exists is reconciled deliberately; it is not silently treated as complete merely because
  a row exists.
- Acceptance reuses the one existing team event entry or creates it if absent. It never creates a second row for another
  team in the event.
- A removed roster member has no active team event entry once the removal is confirmed. A discarded removal restores
  both roster membership and event-entry state.
- A discarded addition removes both the new membership and its pending event entry (and removes an otherwise orphaned
  tournament entry only under the established payment/ownership rules).
- Team and member edits, event-entry updates, and cart confirmation/discard have a defined consistency boundary. The
  system must not expose a confirmed roster change while the corresponding entry is still missing or associated with a
  different team.
- A pre-deadline whole-team withdrawal removes the team's roster and team-event entries together while preserving
  members' tournament entries and all their individual/doubles entries. Any existing matchup references are handled
  before the team row is removed.

### Whole-team withdrawal before the registration deadline

If a team withdraws before the tournament's registration deadline, the team, its roster rows, and its entries in that
team event may be deleted. This operation is scoped to the withdrawing team's event:

- Delete only each roster member's `TournamentEventEntry` for this team's `tournamentEventFk`. Resolve each row using
  that member's `TournamentEntry` and the team event; require `teamFk` to match this team when assigned. A legacy
  unassigned `teamFk` may be handled only when the team roster and event uniquely identify the row.
- Preserve every member's `TournamentEntry` and all entries in other events, including individual and doubles events.
  Any later cleanup of an otherwise orphaned `TournamentEntry` must use the existing payment/ownership rules and must
  verify that no other event entries remain.
- Delete the team's `TeamMember` rows and `Team` record in the same transaction as removal of its team event entries.
  Do not remove the team while leaving its team event entries active, or delete players' unrelated event entries.
- If matchup/draw records already reference the team, invalidate or remove those references as part of the withdrawal
  before deleting the team. Do not leave dangling match cards or scheduled reservations.
- Do not apply this self-service deletion policy after the registration deadline. Post-deadline withdrawals require a
  separate tournament-director process that preserves draw, score, and schedule history.

The whole-team withdrawal operation must be idempotent: retrying it after success must not affect unrelated event
entries or fail because the team rows are already absent. The deadline check and deletion must be enforced on the
server, not only hidden in the client UI.

Use staged roster changes with `TeamRosterStatus` and `cartSessionId` to support the transitions in the table. Cart
confirmation commits pending additions and deletions together with the corresponding event-entry changes; discard
removes pending additions and restores pending deletions. The operation must be idempotent so retries cannot duplicate
members or event entries. Asynchronous listeners may notify or perform follow-up work; they should not be the only
mechanism that can establish required registration consistency unless retries and failure recovery are defined.

### Team registration reconciliation operation

Implement one transactional operation on `TeamService`, for example
`TeamService.reconcileTeam(teamId, cartSessionId, decision)`, where `decision` is `CONFIRM` or `DISCARD`. It is the
single owner of applying or undoing roster changes and aligning the team's `TournamentEntry` and
`TournamentEventEntry` records. `TeamService.save` stages roster changes; it must not separately create/delete event
entries in an asynchronous listener. `EventEntryStatusService` and cleanup jobs call this operation synchronously
inside their confirmation, discard, or expired-cart-cleanup transaction instead of independently confirming or
discarding the same team event entries. `TeamService` must not depend back on those callers; keep cart orchestration in
them and team-specific reconciliation in `TeamService` to avoid cyclic service dependencies.

The current `TeamChangedEvent` → `TeamChangedEventListener` registration path becomes obsolete. Remove its event
publication and listener-based creation/removal of team event entries; asynchronous after-commit processing cannot
atomically coordinate the roster and event-entry state with cart confirmation or discard. Do not publish an event to
invoke `reconcileTeam`. If a future non-authoritative notification needs an event, it must run after the synchronous
state transition and must not own registration persistence.

#### Invocation points

- **Roster edit/save:** `TeamService.save` persists the edited roster with `PENDING_ADDITION` or
  `PENDING_DELETION` and the active `cartSessionId`. It does not call `reconcileTeam`; changes remain staged while the
  user is editing the registration cart.
- **Invitation acceptance:** the focused invitation screen has one **Accept** button for the single outstanding team
  invitation. The member-scoped acceptance operation changes `INVITED` to `CONFIRMED`. For an `ENTERED` roster row,
  ensure the player's one team event entry points to this team; for a `PENDING_ADDITION`, preserve cart ownership and
  defer event-entry creation/linking to `reconcileTeam`.
- **Member withdrawal:** an accepted member's withdrawal saves their prior membership status, sets
  `TeamEntryStatus.WITHDRAWN`, and sets `TeamRosterStatus.PENDING_DELETION` under the active cart.
  `reconcileTeam(..., CONFIRM)` removes the member and only their team event entry;
  `reconcileTeam(..., DISCARD)` restores the saved membership status and roster state.
- **Cart confirmation:** `EventEntryStatusService.confirmAll` synchronously identifies every team with pending member
  rows for that cart and calls `TeamService.reconcileTeam(teamId, cartSessionId, CONFIRM)` for each affected team inside
  the confirmation transaction. This occurs before the cart session is finished. The normal event-entry confirmation
  loop must skip team-event entries owned by this reconciliation, so each entry is transitioned exactly once.
- **Cart discard:** `EventEntryStatusService.discard` synchronously identifies affected teams using the cart session ID
  and calls `TeamService.reconcileTeam(teamId, cartSessionId, DISCARD)` inside the discard transaction. It must do this
  even if no `TournamentEventEntry` exists yet, since a pending roster addition can be the only persisted record of the
  change.
- **Team created with captain only:** the captain is staged as a pending addition like any other member; the team is
  included in the cart-confirmation reconciliation. There is no special save-time skip based on captain-only roster
  size.

The affected-team lookup must use persisted pending `TeamMember` rows (or an equivalent durable cart-to-team change
record), not only event-entry rows or the transient `Team.cartSessionId`. The operation may be invoked once per team
within the enclosing cart transaction; if any team fails reconciliation, the cart confirmation/discard must roll back
or remain retryable without partially finalizing the cart.

For either decision, the operation should:

1. Load and lock the team and its `TeamMember` rows, and verify that each pending row belongs to the supplied
   `cartSessionId`. A row pending under another cart is a conflict; do not overwrite or silently finalize it.
2. Process all active confirmed rows for the team, not only non-captains or newly added profile IDs. This includes the
   captain and existing `ENTERED` members so their player entry references and event-entry `teamFk` links can be checked
   and repaired. Preserve `INVITED` rows without creating active team event entries; exclude `WITHDRAWN` rows from
   active roster reconciliation.
3. For every retained member, resolve their `TournamentEntry` by validating `TeamMember.tournamentEntryFk` against
   both profile and tournament. If it is absent, resolve by tournament plus profile ID: create one if none exists,
   reuse it if exactly one exists, and fail for ambiguous duplicates. Persist the resolved ID back to
   `TeamMember.tournamentEntryFk`.
4. For each active confirmed member, find all event-entry rows for the resolved tournament-entry ID and
   `Team.tournamentEventFk`, across every status. Require zero or one logical row. Create one only if none exists. If
   one exists, reuse it and set `teamFk` to this team ID when it is unassigned. If it is already linked to this team,
   leave it linked; if linked to a different team, report a conflict because the old team membership must be removed
   before a new invitation is allowed. Preserve valid entered or waiting-list state; apply pending event-entry
   transitions only when they belong to this cart. If duplicate rows already exist, stop and report the integrity error
   rather than selecting the first.
5. Apply the decision to roster rows and corresponding event entries in the same transaction. On `CONFIRM`, promote
   active `PENDING_ADDITION` rows to `ENTERED` and remove `PENDING_DELETION` members together with only their team event
   entries. On `DISCARD`, delete
   `PENDING_ADDITION` rows and restore `PENDING_DELETION` rows to `ENTERED`, retaining/restoring their event entries and
   restoring `statusBeforeWithdrawal` when present.
6. Clear the processed rows' cart-session association and return success only after all member and event-entry
   invariants hold. A retry after success sees the committed target state and makes no additional changes; a retry
   after failure rolls back the complete operation and can safely try again.

For additions already staged with a `PENDING_CONFIRMATION` event entry, confirmation promotes that same row rather
than creating another. Discard deletes only the pending row created for this cart; an event entry that existed before
the cart must be preserved. For removals, retain enough prior event-entry state to restore it on discard when the
previous state is not the ordinary `ENTERED` state. Do not delete a player's `TournamentEntry` as part of member
reconciliation; the existing payment and remaining-event ownership rules decide whether it is orphaned after the
confirmed drop.

The operation applies to a newly created captain-only team too. It resolves the captain's existing tournament and team
event entries, links the team event entry to the new team, and avoids creating a duplicate. This replaces the current
captain-only event suppression assumption with explicit reconciliation.

### Expired-cart and abandoned-entry cleanup

Scheduled cleanup must use the same reconciliation rules as user-initiated discard; it must not implement a separate
team-roster state machine.

| Cleanup path | Required team-registration behavior |
|---|---|
| `CleanupExpiredCartSessionJob` | For each expired cart, synchronously call `TeamService.reconcileTeam(teamId, sessionId, DISCARD)` for teams found from pending `TeamMember` rows, including teams with no event-entry row, before marking the cart session finished. Remove pending additions and their cart-created event entries; restore pending deletions and their event-entry state. |
| `CleanupExpiredCartSessionJob` event-entry loop | Exclude team event entries handled by reconciliation from the generic delete/restore loop to prevent a double transition. Continue existing behavior for individual, doubles, and other non-team entries. |
| `CleanupAbandonedTournamentEntriesJob` | Before deleting an old tournament entry with no event entries and no payments/refunds, verify that no `TeamMember.tournamentEntryFk` references it. Retain referenced entries or reconcile the owning pending roster first; never leave a roster row pointing at a deleted tournament entry. |

Cleanup for one expired session should be atomic or safely retryable. Finish the cart session only after roster and event-entry
cleanup succeeds, so an error does not strand pending roster rows in a session that will no longer be selected. Retain
existing event-count updates and player/TD notifications, while ensuring cleanup removes only event entries owned by the
expired cart. If deleting the last event entry makes a `TournamentEntry` otherwise unused, remove it only after checking
its other event entries, team-member references, and payment/refund ownership.

## Java components to address the gaps

| Component | Current responsibility | Follow-up responsibility |
|---|---|---|
| `TeamService.save` | Save team/roster and publish a profile-ID diff | Validate roster changes; ensure captain-only creation is included in reconciliation; coordinate the change with cart lifecycle or persist a reversible change record. |
| `TeamService.delete` / team withdrawal endpoint | Directly delete the team row; no controller delete endpoint currently exists | Enforce the registration deadline and perform whole-team withdrawal transactionally: remove only this team's event entries and roster/team rows, preserve other event entries, and handle matchup references. |
| `TeamChangedEvent` / publisher / listener | Asynchronously reconcile roster additions/removals after team save | Obsolete for registration persistence; remove the publication and listener path. Do not use an asynchronous event to invoke reconciliation. |
| `TeamService.reconcileTeam` (proposed method) | Not present | Atomically and idempotently confirm/discard staged roster changes and reconcile member/event-entry links, including captain and pre-existing entries. |
| `Team` / `TeamMember` / repositories | Persist team, roster, captain, status, and entry references | Enforce one membership or invitation per player per event and reliably resolve member-entry relationships. |
| `TournamentEventEntryService` / repository | Query and persist event entries by player entry/event/cart | Enforce one logical row per tournament/event/tournament-entry regardless of status; provide idempotent upsert/relink behavior and detect existing duplicates. |
| `EventEntryStatusService` | Confirm or discard cart-scoped event-entry changes | Synchronously call `TeamService.reconcileTeam` within confirm/discard transactions; skip team event entries handled by reconciliation in generic loops. |
| `CleanupExpiredCartSessionJob` | Delete expired pending event entries and restore pending event-entry deletions | Synchronously call `TeamService.reconcileTeam(..., DISCARD)` for teams with pending roster rows before finishing the session; skip those entries in the generic loop. |
| `CleanupAbandonedTournamentEntriesJob` | Delete old tournament entries with no event entries or payments/refunds | Retain entries referenced by `TeamMember`, or reconcile the owning pending roster before deletion. |
| `TournamentEventListener` | Clean up an unneeded tournament entry after a confirmed team drop | Coordinate cleanup with membership references and ensure an entry is not deleted while a current roster or another event still owns it. |
| `TournamentEntryInfoService` | Derive displayed event IDs from event-entry rows | Continue using event entries as the source of registered events; optionally expose validation diagnostics for missing or incorrect team links. |
| Angular `TeamBuilderComponent` / `EntryWizardComponent` / container and NgRx `TeamService` | Edit roster and save team changes through the team API | Reflect staged versus confirmed membership consistently, including error and discard handling, once the server lifecycle is defined. |

## Suggested implementation sequence

1. Add `TeamRosterStatus` to `TeamMember`, keep invitation acceptance in the existing membership status, and associate
   pending roster changes with a cart session as specified in the transition table.
2. Implement `TeamService.reconcileTeam` as the single transactional and idempotent owner
   of roster and event-entry reconciliation, including the captain and members with pre-existing event entries.
3. Persist and validate each member's `tournamentEntryFk`; use a stable identity rather than selecting the first
   tournament entry without validation.
4. Integrate reconciliation with `EventEntryStatusService` confirmation and discard paths so both sides of the
   relationship transition together.
5. Integrate `CleanupExpiredCartSessionJob` with `DISCARD` reconciliation and make
   `CleanupAbandonedTournamentEntriesJob` respect team-member references.
6. Implement the pre-deadline whole-team withdrawal policy above and enforce appropriate uniqueness/reference
   constraints for teams, team members, and their event entries.
7. Add focused tests for captain-only creation, a member with no prior tournament entry, an existing unlinked event
   entry, duplicate/retried notifications, confirmed and discarded additions/removals, and deletion.

## Scheduling relationship

Team matchup scheduling stores team IDs on the matchup card. Player schedule lookup is expected to locate a player's
team through their team event entry's `teamFk`, then find matchup cards containing that team ID. Registration must
therefore guarantee that every roster member's team event entry points to the correct team before scheduling is built.
See [Team Event Scheduling SDD](../scheduling/team-event-scheduling-sdd.md) and
[Team Matchup Designation and Player Selection SDD](../matchup-selection/team-matchup-selection-sdd.md).
