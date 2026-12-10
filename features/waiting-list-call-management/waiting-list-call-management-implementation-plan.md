# Waiting List Call Management — Implementation Plan

This plan turns the approved [functional specification](waiting-list-call-management-sdd.md) into sequenced backend and frontend work. Public waiting-list counts are an optional workstream and are not a dependency for the director screen enhancements.

## 1. Delivery outline

| Phase | Workstream | Main result | Depends on |
|---|---|---|---|
| 0 | Backend behavior and security review | Confirm cart-session deadline derivation, director authorization, and deletion/promotion event handling | None |
| 1 | Waiting-list screen read model | Existing waiting-list endpoint returns screen-ready player, queue, and pending-offer details | Phase 0 |
| 2 | Director actions, queue ordering, and selected-player offers | Safe scoped queue removal, pending-offer decline, drag reorder using `dateEntered`, and explicit offers to selected event entries | Phase 0, Phase 1 identifiers and statuses |
| 3 | Director offer email | Separate concise director email uses the configured response period and call details | Phase 0 and player/profile/event data |
| 4 | Director screen UI | Contact, queue management, pending-offer, count, refresh, and scrolling enhancements | Phases 1–3 |
| Optional | Public waiting-list counts | Unauthenticated aggregate endpoint and summary at bottom of public Event sort | Independent of core phases |

## 1.1 Persistence decisions reflected in this plan

- `dateEntered` is an existing persisted field reused for queue priority. Manual reorder overwrites it; no separate priority timestamp or queue table is added. The original waiting-list time is not separately preserved once `dateEntered` is changed.
- Do not persist or return an offer timestamp. Show only expiration and remaining response time, using the payment deadline derived from the existing cart-session record and the 30-minute expiration rule used by cleanup. Keep the configured `waiting-list.offer-response-hours` value (currently 12 hours) as the response window setting.
- Continue using existing event-entry status and event `numEntries` fields. Operational actions are logged in the application log; do not add a database audit-trail record for queue reorder.
- No schema change is needed for pending-offer timing; this plan adds no offer-time or payment-deadline column.

## 2. Implementation tasks

### Phase 0 — Backend behavior and security review

- [x] **0.1 Confirm offer timing sources.** The existing cart-session record supplies the authoritative payment deadline. Derive it using the same 30-minute expiration rule as cleanup; no offer timestamp is persisted or needed for the display.
- [ ] **0.2 Confirm the configured response duration.** Identify the single configuration value used to create offer expiration and make it available to the director email template.
- [ ] **0.3 Confirm access control.** Identify the existing staff authorization for the operational waiting-list screen and tournament-director permission check. Protect the phone-bearing read response and verify the tournament-to-event-to-entry ownership path for removal, decline, reorder, and selected-player offers.
- [ ] **0.4 Map delete notification behavior.** Confirm how `DROP_WAITING_LIST` and `DROP` publish deletion events and how the after-commit listener promotes entries. Plan an action-aware way for queue cleanup to suppress promotion while pending-offer decline retains normal promotion.
- [ ] **0.5 Confirm queue and capacity transaction strategy.** Choose how to serialize reorder, selected-player offers, concurrent promotion/removal, and capacity changes for one event; define how stale queue/capacity state will be reported as a conflict.
- [ ] **0.6 Confirm event capacity semantics.** Verify that the existing event configuration provides `maxEntries` and `numEntries`, that `numEntries` includes capacity-reserving pending confirmations, and that `maxEntries = 0` means unlimited. Use authoritative server-side entry counting when accepting offers.

### Phase 1 — Waiting-list screen read model

- [ ] **1.1 Extend `GET /api/waitinglistentries/{tournamentId}`.** Keep the existing endpoint and profile lookup. Add profile `mobilePhone`, `confirmedEventCount` for the Offer spots dialog, confirmed event IDs for the Player Name view, and per-event waiting/pending details with event-entry ID, event ID, status, and `dateEntered`.
- [ ] **1.2 Include pending-only players.** Adjust the query so the response includes tournament entries with either `ENTERED_WAITING_LIST` or `PENDING_CONFIRMATION` event entries. A player with a pending offer and no other queued event must still appear in the Event view.
- [ ] **1.3 Add pending-offer display details.** Include the associated player and event plus the payment deadline derived from the existing cart-session record for each pending offer. Return no offer timestamp and add no payment-deadline field.
- [ ] **1.4 Keep the model minimal.** Do not add a separate queue-priority field or queue table. Reuse the existing `dateEntered` column as the effective queue-order timestamp and update it on manual reorder. Before a reorder, it represents the original waiting-list entry time; after a manual reorder, its value is intentionally changed to represent the director-set position.
- [ ] **1.5 Ensure stable queue order.** Use `dateEntered` ascending with event-entry ID as a deterministic tie-breaker in screen data and promotion selection.
- [ ] **1.6 Populate confirmed-event IDs and counts in one batch.** The initial waiting-list query selects waiting and pending-confirmation statuses, so it does not contain confirmed entries. Use the existing batched confirmed-entry lookup for the displayed players to populate both `eventIds` (for Confirmed Events) and `confirmedEventCount` (for the Offer spots dialog); do not issue per-player queries or return unrelated event-entry details.

### Phase 2 — Director actions, queue ordering, and selected-player offers

- [ ] **2.1 Harden the existing status-change endpoint for director drops.** Reuse `POST /api/tournamententry/{tournamentEntryId}/eventstatus/change`; do not add separate queue-removal or pending-decline routes.
- [ ] **2.2 Implement scoped queue removal.** Accept `ENTERED_WAITING_LIST` plus `DROP_WAITING_LIST`; load the entry from the database, validate the tournament entry, event, stored status, and director permission; delete only that event entry. Suppress vacancy promotion for this director action, even if capacity is already open. Skip the normal cart-session activity update for this action.
- [ ] **2.3 Implement pending-offer decline.** Accept `PENDING_CONFIRMATION` plus `DROP`; validate ownership, event, current state, and director permission; delete the pending event entry atomically. Allow the existing promotion workflow to offer the spot to the first remaining queue entry in `dateEntered` order. If the queue is empty, leave the spot open. Skip the normal cart-session activity update for this action.
- [ ] **2.4 Return clear stale-state conflicts.** Reject requests if the entry was paid, promoted, removed, or changed after the screen loaded. Include enough error information for the UI to refresh and explain the result.
- [ ] **2.5 Add `POST /api/tournamentevent/{eventId}/waitinglist/reorder`.** Require director authorization; accept the moved event-entry ID plus the desired immediately previous and next event-entry IDs. Use `null` for a missing neighbor at the top or bottom.
- [ ] **2.6 Validate reorder placement.** Confirm the moved entry is still `ENTERED_WAITING_LIST` in the requested event. After excluding the moved row, confirm the submitted neighbor IDs are still adjacent or at the requested queue boundary. Return conflict if they are stale.
- [ ] **2.7 Calculate and persist the new `dateEntered`.** Reuse this existing column; add no priority column. Use the midpoint of adjacent timestamps; use a five-minute offset at the top or bottom. If database timestamp precision leaves no valid gap, re-space the smallest affected range in the same transaction. Never change timestamps in other event queues. The original entry time is not retained separately after this value is overridden.
- [ ] **2.8 Keep reorder side-effect free.** Do not publish an event-deleted notification or cause a promotion as part of reordering. The endpoint only needs to report success or a stale-state/error response; the client already has the intended order from the drag and must not reload the full waiting-list data after a successful reorder.
- [ ] **2.9 Log operational actions.** Log director, player/event entry, event, action, and time. Do not write these actions to the match-result audit-trail service/table.
- [ ] **2.10 Add `POST /api/tournamentevent/{eventId}/waitinglist/offer`.** Require tournament-director authorization and accept explicit `eventEntryIds`, not a requested count. Validate that every selected entry belongs to this event and is currently `ENTERED_WAITING_LIST`. For finite capacity, reject the whole request if current open spots are fewer than selected entries; when `maxEntries = 0`, apply no capacity limit beyond the selected eligible entries. Validate all selected entries before changing any so stale or invalid requests create no partial offers.
- [ ] **2.11 Offer exactly the selected entries.** Transition each selected event entry to `PENDING_CONFIRMATION`, create its normal independent cart session, and derive the payment deadline from that existing session using the 30-minute expiration rule. Issue the normal player and tournament-director notifications. Preserve `dateEntered` and the queue order. Prevent the automatic head-of-queue promotion path from also choosing unselected players as a side effect of this director action. Make selection and capacity reservation concurrency-safe, update the event's existing `numEntries` using the authoritative valid-entry count so the existing event-configuration response is fresh, then return the offered entry details including the derived deadline, plus refreshed open-capacity value (`null`/unlimited indicator for unlimited events).

### Phase 3 — Separate tournament director offer email

- [ ] **3.1 Split player and director notifications.** Keep the existing player-facing offer email. Send the tournament director a separate concise message; do not CC the director on the player email.
- [ ] **3.2 Build the director email content.** Use subject `Waiting list offer: [Event name] — [Player full name]`. Include player full name, offered event, confirmed events (or “None”), direct tournament-entry link, mobile phone (or “No phone number on file”), and a `tel:` link where supported. Retrieve confirmed event names from the player's confirmed entries.
- [ ] **3.3 Pass configured response duration.** Supply the configured offer/payment response period as a template parameter. Do not hard-code “12 hours” into the template.
- [ ] **3.4 Direct the next action.** Keep the email concise and prompt the director to call the player; do not repeat the player’s payment instructions.

### Phase 4 — Tournament director waiting-list screen

- [ ] **4.1 Connect the screen to the extended response.** Map event-entry IDs and per-event status to the correct player and event in both sort views. Preserve the existing Pending Confirmation Events display in Player Name sort.
- [ ] **4.2 Add contact details.** Add mobile phone immediately after Entry in Player Name sort. In Event sort, add a Call control that opens `tel:` and reveals the phone number on hover/focus. Disable it when no mobile number is available and show `No phone on file`.
- [ ] **4.3 Build the Event-sort columns.** Show event name, `Open spots`, Waiting count, Pending Confirmation immediately after Waiting, and the queue. Place `Open spots` before `Waiting`. Use the already-loaded event configuration's `maxEntries` and `numEntries`; show `max(0, maxEntries - numEntries)` for finite capacity and `Unlimited` when `maxEntries = 0`. Do not add these fields to the waiting-list endpoint. In Pending Confirmation, show player, Call, and confirmed delete controls. Show expiration and remaining time in the pending badge tooltip, using tournament local time. After refresh, clearly identify an offer that has expired or a player who has paid and is no longer pending.
- [ ] **4.4 Add queue badge actions.** Show drag handle, Call, player name, and queue-entry delete control. Do not display queue-order timestamps.
- [ ] **4.5 Confirm and perform queued-player removal.** Ask for confirmation that names the player and explicitly says they are being removed from this event's waiting list only. Then call the status-change endpoint with `DROP_WAITING_LIST`. On success refresh queue data and counts in place; preserve selected sort view and other event entries.
- [ ] **4.6 Confirm and perform pending-offer decline.** Name the next queued player in the confirmation when present. If none is waiting, explain that the spot stays open. On Continue call the status-change endpoint with `DROP`; on Cancel make no request. Refresh in place to show the replacement offer and its expiration/remaining time, if any.
- [ ] **4.7 Implement drag reorder.** Show a clear insertion marker between badges. Optimistically update displayed positions and submit the moved entry and adjacent entry IDs on drop. Keep the intended order on success; restore the prior order and show an error on conflict or save failure.
- [ ] **4.8 Add manual refresh.** Refresh queue and pending-offer data on demand. Do not add polling. Also refresh after successful removal, decline/replacement, or reorder while retaining the selected sort view.
- [ ] **4.9 Add waiting totals.** On desktop, put `Total Players on Waiting List` and `Total Waited Spots` on the Sort By line. On mobile, place them after the complete list in both Sort by views. Count unique players and player/event queue entries respectively; exclude pending offers.
- [ ] **4.10 Keep controls and headings visible.** On desktop, keep the Sort By line, totals, and column headings fixed while only the table body scrolls. Allow queue badges to wrap on narrow screens without hiding actions.
- [ ] **4.11 Add the selected-player Offer spots workflow.** Show the action when queued players can be offered a finite open spot or when capacity is unlimited; disable/omit it when finite open spots are zero. Open a dialog listing queued players in queue order with confirmed-event counts and selection controls. Allow selecting specific players anywhere in the queue, up to finite open spots, or any eligible subset for unlimited events. Submit selected event-entry IDs and confirm the exact selected recipients. On success, refresh waiting-list data and the existing event configuration (or apply an authoritative returned count) so open spots, queue, and Pending Confirmation update in place. On stale/invalid selection, show the error and refresh without partial UI changes. Do not alter queue order or timestamps.
- [ ] **4.12 Adapt Event sort for mobile cards.** Show each card's finite open-spot count or `Unlimited` together with the Offer spots action above its Waiting and Pending Confirmation sections. Reuse the same explicit-selection dialog and keep the count/action visible without horizontal scrolling.

### Optional workstream — Public waiting-list counts

This workstream is optional and can be deferred without blocking the director screen.

- [x] **O.1 Add the unauthenticated handler to `PublicPlayerListController`.** Implement `GET /publicapi/tournament/{tournamentId}/waitinglistcounts`; do not change existing public player or event endpoints.
- [x] **O.2 Return aggregate counts only.** Group `ENTERED_WAITING_LIST` entries by event and return `{eventId, count}` for nonzero counts. Exclude `PENDING_CONFIRMATION` and `PENDING_WAITING_LIST`. Do not return player IDs, names, or profiles.
- [x] **O.3 Display a summary after the public Event-sort list.** Match counts to already loaded events and render only nonzero counts at the bottom, after all event/player blocks, so individual event blocks do not shift as data arrives. Use a `Waiting Lists` title styled like event headings, `Event Name` and `Waiting Players` column headers, and sort rows by event ordinal number.
- [x] **O.4 Keep the public list resilient.** If the counts request fails, continue displaying the player list and omit the summary.

## 3. Completion criteria

- The director can call players, remove unavailable queue entries, reorder the queue, and decline a pending offer without leaving the screen.
- The Event view shows open spots from existing event configuration (`max(0, maxEntries - numEntries)` for finite capacity; `Unlimited` when `maxEntries = 0`) before Waiting, without adding capacity fields to the waiting-list endpoint.
- The director can select exact event-entry IDs to receive offers. Finite-capacity offers cannot exceed current open spots; unlimited-capacity offers are limited by the eligible selected entries. Invalid/stale selections are rejected atomically, and queue order remains unchanged.
- Mobile event cards show the open count or `Unlimited` and the Offer spots action together, with the same specific-player selection flow.
- On mobile, both Sort by views place the total badges after the full list; on desktop, they remain on the Sort By line while the table body scrolls.
- Queue removal does not initiate promotion; declining a pending offer uses the existing promotion workflow and refreshes the displayed pending player.
- Queue order is persisted through `dateEntered`, and that same order is used for later offers.
- Pending offer timing is authoritative, and player/director offer emails are separate.
- Optional public counts are isolated from the core work and expose aggregate counts only.

## 4. Spec references

- Functional behavior and UI: sections 4–6 of `waiting-list-call-management-sdd.md`.
- API details and payload sketches: section 7.
- Completion criteria: section 8.
