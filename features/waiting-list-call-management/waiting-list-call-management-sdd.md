# Waiting List Call Management — Functional Specification

## 1. Purpose

Improve the tournament director's waiting-list screen so they can work through one event's queue, contact players, handle players who decline, and see who currently has an open spot awaiting confirmation.

## 2. Current behavior

- The screen has Player Name and Event views. The Event view groups names by event and orders each queue by the event-entry waiting-list timestamp.
- Player rows include profile and tournament-entry links, but no phone number.
- The Player Name view already lists players placed into an open spot and awaiting payment in the `Pending Confirmation Events` column.
- Entries with `ENTERED_WAITING_LIST` are still waiting for a spot. `PENDING_WAITING_LIST` is the transitional state for joining the wait list.
- When a spot opens, the system takes the oldest `ENTERED_WAITING_LIST` entry, changes it to `PENDING_CONFIRMATION`, emails the player, and starts a 12-hour cart session. This is the offered spot awaiting payment. Expiration cleanup removes entries that do not confirm before the session expires.
- The Player Name view identifies which players have `PENDING_CONFIRMATION` events. The Event view does not identify pending players today, and the waiting-list response does not include the pending transition time or cart-session expiration time.

## 3. Goals

1. Let a tournament director call a queued player without leaving the waiting-list screen.
2. Make queue position and waiting-list age easy to understand for a selected event.
3. Let the director remove a player from a specific event's waiting list after the player declines.
4. Show pending offers, including the player, event, expiration time, and remaining response time, so the director can judge how long the player has to respond.
5. Send the tournament director a concise, separate notification when a player is offered a spot, with the details needed to call them immediately.
6. Let the director deliberately offer newly opened event spots to specifically selected waiting-list players, including players who are not at the front of the queue.

## 3.1 Optional enhancement: public event waiting-list counts

The public tournament player list may optionally show a `Waiting Lists` summary table at the very bottom of the Sort by Event view, after all event/player blocks have rendered. Give the summary title the same font and weight as the event headings, and use `Event Name` and `Waiting Players` column headers. List each event with a nonzero queue count, ordered by the event's ordinal number; omit events with zero waiting players. This gives prospective entrants a rough indication of demand without changing the height of individual event blocks as counts load.

Implement this as a separate unauthenticated request that returns only event IDs and counts, for example:

```json
[
  { "eventId": 456, "count": 3 },
  { "eventId": 789, "count": 1 }
]
```

Count event entries still on the waiting list; exclude `PENDING_CONFIRMATION` players who have already been offered a spot. Return no player names, profiles, or other personal data. The existing player and event endpoints remain unchanged. The public player-list screen makes this separate request, matches counts to already loaded events by ID, and sorts the displayed rows by event ordinal number. If the optional request fails, the player list still loads and simply omits the waiting-list summary.

## 4. Proposed user experience

### Event view

Keep the existing Event sort toggle. For each event show:

| Column | Content |
|---|---|
| Event | Event name |
| Open spots | Finite available places, or `Unlimited`; show the `Offer spots` action when there are queued players |
| Waiting | Count of entries still waiting |
| Pending Confirmation | Player(s) offered a spot and awaiting payment; show a `Decline & Offer Next` (`x`) action. Hover/focus on the badge reveals offer and expiration times |
| Queue | Players in `dateEntered` order; each player appears as a compact badge with a drag handle, `Call` icon, player name, and delete (`x`) button |

On narrow screens, allow the queue badges to wrap without hiding the call and removal actions. The `Call` icon uses a `tel:` link so a device capable of placing calls can open its phone application. Hovering or keyboard-focusing the icon reveals the phone number; on touch screens, tapping the icon opens the phone application, and the number is also available in the Player Name view's phone column. If no number is on file, disable the call action and show `No phone on file` on hover/focus.

The `Open spots` column appears immediately before `Waiting`. Use the already-loaded event configuration fields `maxEntries` and `numEntries`; do not add capacity fields to the waiting-list response. For a finite capacity, show `max(0, maxEntries - numEntries)`. `numEntries` represents event entries occupying or reserving a place, including `PENDING_CONFIRMATION`; waiting-list and dropped entries do not consume capacity. If `maxEntries` is `0` (unlimited capacity), show `Unlimited` instead of a numeric count. The server must still validate current capacity using its authoritative entry-counting rules when processing an offer. Increasing event capacity does not itself trigger offers; the director chooses when to use `Offer spots` after the additional table time is ready. If finite capacity has no open spots, disable or omit the action; if the event has no queued players, also disable or omit it with a clear reason.

Clicking `Offer spots` opens a confirmation dialog listing waiting players in queue order, with their confirmed-event counts, and lets the director select the specific players to receive offers. Send the selected event-entry IDs to the server. The director may select players from anywhere in the queue; this deliberately allows a selected player to receive an offer before unselected players, without changing queue order or their timestamps. For finite capacity, selection cannot exceed the currently displayed open-spot count; for unlimited capacity, selection is limited only by the number of eligible waiting entries. On confirmation, transition exactly the selected entries to `PENDING_CONFIRMATION` and start an independent configured response/payment window for each. Offers reserve their spots while pending. This action does not directly confirm entries. After success, refresh the event's open count, queue, and Pending Confirmation column in place. If any selected entry is no longer waiting for this event, or finite capacity has changed so the selection no longer fits, reject the whole request without partial offers and refresh the screen.

On mobile, each event card shows an `Open spots` count (or `Unlimited`) and its `Offer spots` button together in a compact row above the Waiting and Pending Confirmation sections. The button opens the same player-selection dialog, listing names in queue order with confirmed-event counts and selection controls; keep the count and action visible without horizontal scrolling.

The delete (`x`) button appears after the name in each queued player's badge and removes that player's entry from this event's waiting list only. Always require confirmation before applying it, with wording that makes the scope explicit. After success, refresh the event queue and counts and show a brief success message. Do not remove their other event entries or delete their tournament entry/profile.

The queue defaults to oldest `dateEntered` first. A tournament director can drag a player badge directly to a new position in that event's queue. While dragging, show a clear insertion marker between the badges at the proposed drop point. Save automatically when the badge is dropped; no extra dialog or save action is needed. Reuse the existing `dateEntered` field as the queue-order timestamp: normally update only the moved player's timestamp. For insertion between two players, use the midpoint between their `dateEntered` values. At the top or bottom, use a five-minute offset from the adjacent player's value. If timestamp precision leaves no representable value between neighbors, re-space only the smallest affected range needed to preserve the requested order. Do not show these queue-order timestamps in the UI or to players. Reordering does not trigger an offer. Update positions immediately and show save feedback; if saving fails, restore the previous order and show an error.

While a player is in `PENDING_CONFIRMATION`, the director can call other players in the queue, remove those who say they cannot play, and reorder the remaining players. Once the queue is ready, clicking the pending player's `x` declines that offer and the existing workflow offers the spot to the first player in the current queue order. No separate Offer column is needed.

### Player view

Add a phone number column immediately after the `Entry` column for quick reference across all events. Keep this view's existing profile and entry navigation. The event view is the primary call workflow.

On desktop, show `Total Players on Waiting List` and `Total Waited Spots` as compact badges on the same line as the `Sort By` toggle, aligned to the upper right, and keep them visible while the table body scrolls. On mobile, place these totals after the full list of event cards or player rows in both Sort by views. The player count is the number of unique players with at least one event still in the waiting queue; waited spots count each queued player/event entry. Pending-confirmation offers are excluded from both counts.

### Pending confirmation in the Event view

Preserve the existing Player Name display of `PENDING_CONFIRMATION` event names in its `Pending Confirmation Events` column. In the Event view, show pending confirmation players in their own column immediately after `Waiting`, separate from the still-waiting queue. Include the player, a `Call` icon, and a delete (`x`) action. Keep the layout compact by showing timing details in tooltips on the badges:

- Player name, phone number / call action, and delete (`x`) button after the name.
- Pending badge tooltip: `Expires at: 9:14 PM (11h 42m left)`, using the tournament's local time zone.
- A clear status when the offer has expired or the player has paid, once the data refreshes.

On desktop, keep the badges on the shared `Sort By` line in both views. In both desktop sort views, only the table body scrolls vertically; keep the sort line, total badges, and column headings visible. On mobile, place the total badges after the complete list in both sort views.

Show only the expiration time and remaining response time for pending offers; do not persist or return an offer timestamp. Return the payment deadline derived from the associated existing cart-session record, using the same 30-minute expiration rule as cart-session cleanup. The configured response duration (`waiting-list.offer-response-hours`, currently 12 hours) remains the offer-window setting and is passed to the director email as a parameter.

The pending player's delete (`x`) opens a confirmation dialog. If a player remains in the queue, name both players: `Remove [current player] from [event] and offer the spot to [next player]?` If the queue is empty, omit the replacement clause and say that no players are waiting and the spot will remain open. `Continue` applies the action; `Cancel` changes nothing. The next player is the first remaining queue entry in the current order, after the director has removed or reordered anyone needed. Do not affect any player's other event entries or profile.

### Tournament director offer email

When a player is moved to `PENDING_CONFIRMATION`, continue sending that player the existing offer email. Send the tournament director a separate, shorter email instead of copying the player's full email to the director. Include:

- Player's full name.
- Event being offered.
- The player's confirmed events in this tournament.
- A direct link to the player's tournament entry.
- The player's mobile phone number, preferably as a clickable `tel:` link as well as readable text.

Use this concise director email template:

```text
Subject: Waiting list offer: [Event name] — [Player full name]

A spot in [Event name] has been offered to [Player full name].

Confirmed events: [Confirmed event names, or “None”]
Phone: [Mobile number, clickable to call]
Tournament entry: [Open player’s tournament entry]

Please call the player to confirm they can take the spot. They have [response window] to complete payment.
```

If no mobile number is on file, show `Phone: No phone number on file`. The response-window value must be passed to the email template as a parameter from the configured offer/payment duration; do not hard-code `12 hours` in the template. The current configured duration is 12 hours. Keep the director email focused on calling the player and avoid duplicating the full player-facing payment instructions.


## 5. Functional requirements

- **FR-1 Queue ordering:** For each event, order `ENTERED_WAITING_LIST` entries by `dateEntered`, oldest first, using event-entry ID as a stable tie-breaker. Directors may adjust `dateEntered` when reordering. `PENDING_WAITING_LIST` is a transitional state while joining the queue.
- **FR-2 Contact details and timing:** Return the player's mobile phone number and pending-offer payment deadline needed for display. Show a phone number column immediately after `Entry` in Player Name sort. In Event sort, reveal the number from the call icon on hover/focus and expiration/remaining time from the pending badge tooltip. Do not display queue-order timestamps. Missing numbers show `No phone on file` and do not render an active `tel:` link.
- **FR-3 Scoped removal:** A director can remove one player's `ENTERED_WAITING_LIST` entry for one selected event. The operation must validate that the entry is still waiting for that event and must not remove pending-confirmation, confirmed, or other-event entries.
- **FR-4 Queue cleanup:** Removing an `ENTERED_WAITING_LIST` entry cleans up that player's place in the queue; it does not itself free an event spot or trigger promotion.
- **FR-5 Pending-offer visibility:** Return `PENDING_CONFIRMATION` entries with their event, player, and authoritative payment deadline. Show expiration and remaining time in a dedicated Event view column immediately after `Waiting`; order badges by earliest payment deadline first, with entries lacking a deadline last. Do not store or display offer time. These players are not counted in the waiting queue.
- **FR-6 Pending-offer decline:** A director can decline a `PENDING_CONFIRMATION` entry for its event after confirmation. If the queue has a player, the existing promotion workflow offers the spot to the first remaining player in current queue priority order. If the queue is empty, remove the pending entry and leave the spot open. The director can first remove unavailable players or reorder the queue.
- **FR-7 Freshness:** Provide a manual refresh action for waiting-list and pending-offer data. After a pending offer is declined and the server offers the spot to the next queued player, refresh the waiting-list data in place so the Pending Confirmation column shows the new player and current expiration/remaining time. Also refresh after queue removal or reorder; preserve the selected sort view. Do not require automatic polling.
- **FR-8 Director offer notification:** For each new `PENDING_CONFIRMATION` offer, send the player the existing offer email and send the tournament director a separate concise email containing the player's full name, offered event, confirmed events, direct tournament-entry link, and mobile phone number. Do not CC the director on the full player email.
- **FR-9 Summary and scrolling:** Show unique waiting-list player count and total waited player/event entries as fixed badges on the same line as the `Sort By` toggle. Keep that line and the table column headings visible while the table body scrolls.
- **FR-10 Authorization and logging:** Restrict removal, decline, reorder, and selected-player offer actions to authorized tournament staff. Write the actor, affected player/entry, event, time, and action to the application log for operational troubleshooting. Do not add records to the database audit-trail service/table used for match-result integrity.
- **FR-11 Concurrency:** If a player is promoted, paid, or removed after the screen loads, reject stale action safely and refresh the displayed queue and pending offers.
- **FR-12 Manual queue ordering:** Authorized tournament directors can drag a player badge directly within one event's queue. Reuse `dateEntered` as the ordering timestamp. Normally update only the moved player's timestamp: use the midpoint between neighbors, or a five-minute offset at either end. If timestamp precision leaves no gap, re-space the smallest affected range needed to preserve the requested order. The promotion workflow uses this same field, so reordering changes future offer order. Reordering alone must not promote anyone, change other event queues, or display queue-order timestamps. On save failure, restore the prior order and report the error.
- **Optional FR-13 Public waiting-list counts:** The public player list can request per-event waiting-list counts from a separate unauthenticated endpoint and show nonzero counts in a `Waiting List` summary at the bottom of Sort by Event. The response includes only event IDs and counts. Failure to retrieve counts must not block or fail the player list.
- **FR-14 Deliberate selected-player offers:** An authorized director can explicitly offer spots to selected waiting-list event entries, identified by event-entry IDs. Show `max(0, maxEntries - numEntries)` from the existing event configuration before the Waiting column, or `Unlimited` when `maxEntries` is zero. Do not offer automatically when capacity is increased. For finite capacity, the selected count cannot exceed current open spots; for unlimited capacity, it cannot exceed the eligible selected queue entries. Pending offers reserve places and receive independent configured deadlines. Refresh the Event view after the action.

## 6. Business rules and defaults

- Removal means withdrawal from **this event's waiting list only**. The player remains in the tournament and on any other event waiting lists.
- Removing a pending offer declines the spot for **this event only**. After the director cleans unavailable players from the queue, the existing promotion workflow offers the spot to the first remaining player. That player still completes the existing payment flow.
- The existing `dateEntered` field is the queue-order timestamp and is changed when a director reorders a player. Do not add a separate queue-priority timestamp. Queue-order timestamps are not displayed in the UI or to players.
- The code currently starts a 12-hour cart session for an offer. Show the actual payment deadline from the authoritative server-side record; do not hard-code a displayed deadline independently of backend expiration behavior.
- Keep the current 12-hour response window. Tournament directors will call players after an offer because players may not see email promptly.
- Event capacity changes do not automatically promote waiting-list players. The director uses `Offer spots` once the additional places are ready. Display finite open spots from the event configuration's existing `maxEntries` and `numEntries` fields; `maxEntries = 0` means unlimited capacity. The server validates finite capacity authoritatively when offering; pending confirmations reserve places until paid, declined, or expired.
- The director selects exact waiting-list event entries for offers. Selected players may be ahead of unselected players for these offers, but this action does not change queue order or timestamps. Each selected player receives the normal pending-confirmation offer and independent payment deadline; no player is placed directly into a confirmed state by this action.
- Refresh waiting-list and pending-offer data manually; automatic polling is not required.
- A player given a spot is no longer in the waiting queue for that event. If they do not pay by the deadline, existing expiration/cleanup behavior applies and the next eligible player is offered the spot.
- Phone number means the profile's mobile phone field. It is contact information visible only to authorized tournament staff viewing this operational screen.

## 7. Data/API requirements

| Tournament director operation | Existing API | Enhancement | Example payload |
|---|---|---|---|
| Load and manually refresh the waiting-list screen; display queues and pending offers, call players, show expiration timing, and target actions safely. | `GET /api/waitinglistentries/{tournamentId}` | **Extend response.** It already fetches player profiles and supplies names, event IDs, and `dateEntered` values. Add mobile phone and `confirmedEventCount` for the selected-player Offer spots dialog. Populate confirmed `eventIds` and the count from one batched lookup of confirmed entries for the displayed players; do not query once per player. Add event-entry IDs and per-event waiting/pending status/details. Return the authoritative `paymentDeadline` derived from the existing cart-session record for pending offers; do not add or return an offer timestamp. Reuse `dateEntered` for queue order; no separate priority field is added. | GET has no request body. Response sketch: `[{"entryId":9001,"profileId":"p-123","firstName":"Alex","lastName":"Rivera","mobilePhone":"555-0100","eventIds":[458,459],"confirmedEventCount":2,"eventEntries":[{"eventEntryId":789,"eventId":456,"status":"ENTERED_WAITING_LIST","dateEntered":"2026-12-06T18:30:00Z"},{"eventEntryId":790,"eventId":457,"status":"PENDING_CONFIRMATION","paymentDeadline":"2026-12-07T07:00:00Z"}]}]` |
| Show each event's available capacity. | `GET /api/tournament/{tournamentId}/tournamentevents` (already loaded by this screen) | **No enhancement.** The existing event configuration response supplies `maxEntries` and `numEntries`. Display `max(0, maxEntries - numEntries)` for finite capacity and `Unlimited` when `maxEntries` is zero. Do not add these values to the waiting-list response. The offer operation must recheck capacity on the server. | Existing event fields: `{"id":456,"maxEntries":32,"numEntries":28}`; display `4` open spots. For `maxEntries: 0`, display `Unlimited`. |
| Remove one player from one event's waiting queue. | `POST /api/tournamententry/{tournamentEntryId}/eventstatus/change` | **Reuse and harden.** Send current status `ENTERED_WAITING_LIST` with command `DROP_WAITING_LIST`. The logical next status is `NOT_ENTERED`, and the event-entry row is deleted. Verify ownership and current status from the database, require director authorization, and keep the action atomic. Queue removal must not promote anyone on its own, even when capacity is already open. Skip ordinary cart-session activity updates for this director action. | `{"eventFk":456,"eventEntryFk":789,"status":"ENTERED_WAITING_LIST","eventEntryCommand":"DROP_WAITING_LIST"}` |
| Decline the player currently holding a pending offer. | `POST /api/tournamententry/{tournamentEntryId}/eventstatus/change` | **Reuse and harden.** Send current status `PENDING_CONFIRMATION` with command `DROP`. The logical next status is `NOT_ENTERED`, and the event-entry row is deleted. Verify ownership and current status from the database, require director authorization, and keep the action atomic. Invoke promotion for the first remaining player in effective queue order. Skip ordinary cart-session activity updates for this director action. | `{"eventFk":456,"eventEntryFk":790,"status":"PENDING_CONFIRMATION","eventEntryCommand":"DROP"}` |
| Drag a player to a new position in one event's queue. | `POST /api/tournamentevent/{eventId}/waitinglist/reorder` (proposed) | **Add.** Accept a narrow move request, validate the event entry and adjacent queue positions, then atomically update the moved entry's `dateEntered` value. | `{"eventEntryId":789,"previousEntryId":271,"nextEntryId":322}`. Use `null` for the missing neighbor at the top or bottom. |
| Offer spots to specifically selected waiting-list players. | `POST /api/tournamentevent/{eventId}/waitinglist/offer` (proposed) | **Add.** Require director authorization. Accept the selected event-entry IDs, validate every entry is still `ENTERED_WAITING_LIST` for this event, and validate that a finite capacity has enough open places for the full selection. For unlimited capacity (`maxEntries = 0`), impose no capacity limit beyond requiring each selected entry to be eligible. Process the full selection atomically; reject stale/invalid selections without partial offers. Transition exactly the selected entries to `PENDING_CONFIRMATION`, create normal independent cart sessions, and reserve the corresponding spots. Preserve queue timestamps and order. | Request: `{"eventEntryIds":[789,271,322]}`. Finite-capacity response sketch: `{"eventId":456,"offered":[{"eventEntryId":789,"profileId":"p-123","playerName":"Alex Rivera","paymentDeadline":"2026-12-07T07:00:00Z"}],"openSpots":1}`. Unlimited-capacity response sketch: `{"eventId":456,"offered":[...],"openSpots":null,"unlimited":true}`. |
| Show public waiting-list counts at the bottom of the Sort by Event player list. | `GET /publicapi/tournament/{tournamentId}/waitinglistcounts` (unauthenticated, no request body) | **Optional; implemented as a separate endpoint in `PublicPlayerListController`.** Group `ENTERED_WAITING_LIST` entries by event and return only event IDs and counts for events with a nonzero count. Exclude `PENDING_CONFIRMATION` and `PENDING_WAITING_LIST`; expose no player identifiers, names, or profiles. Match event IDs to already loaded event data. Render a `Waiting Lists` summary table after the full Event-sort list, with `Event Name` and `Waiting Players` columns, sorted by event ordinal number. If this request fails, keep the player list working and omit the summary. Do not change existing player or event endpoint contracts. | Response sketch: `[{"eventId":456,"count":3},{"eventId":457,"count":1}]` |

For reorder requests, send the moved event-entry ID and the IDs of the entries that should immediately precede and follow it after the move. Use `null` for the missing neighbor at the top or bottom. After removing the moved entry from the current effective queue, verify that the requested neighbors are still adjacent (or that the requested boundary is still the boundary); otherwise return a conflict and let the client refresh. Require tournament-director authorization, and verify the moved entry is still `ENTERED_WAITING_LIST` in the route's event.

Between two neighbors, assign `dateEntered` the midpoint of their timestamps; at the top or bottom, use a five-minute offset from the adjacent timestamp. If storage precision leaves no timestamp that preserves the order, re-space only the smallest affected range in the same transaction. The client updates the displayed order optimistically from the drag result and keeps it on success; the reorder endpoint does not need to return the queue or trigger a full waiting-list reload. On a stale-state conflict or save failure, restore the prior order and report the error. Reordering must not publish an event-deleted notification or cause promotion. Log the director, affected player/entry, event, and change time in the application log for operational troubleshooting. Do not write to the database audit-trail service/table or expose queue-order timestamps in the UI or to players.

### Persistence behavior

- Do not add an offer-time field. Return only the payment deadline derived from the existing cart-session record; the client calculates remaining time from that deadline.
- Reuse the existing `dateEntered` column as the queue-priority timestamp. A manual reorder updates the moved entry's `dateEntered`; if timestamp precision leaves no usable gap, re-space only the smallest affected range. Do not add a separate priority column or queue table. Before manual reorder, this value is the original waiting-list timestamp; after reorder, that original value is overwritten and is not retained separately.
- Do not add a payment-deadline column. Derive the authoritative payment deadline from the existing cart-session record and its 30-minute expiration rule, matching cleanup behavior. Keep the configured `waiting-list.offer-response-hours` value (currently 12) for the offer response window and email parameter.
- Offers continue to use the existing event-entry status (`PENDING_CONFIRMATION`) and event `numEntries` capacity count. Reordering and offer operations are logged in the application log; do not add a queue table or use the match-result audit-trail table.
- No schema change is needed for offer timing or deadline display. The existing cart-session record supplies the deadline, and no offer-time column is added.

Send the tournament director a separate concise offer email using the existing entry URL and confirmed-event details, the player's mobile number where available, and the configured response duration as a template parameter.

## 8. Acceptance criteria

1. A director can see each event's queue in saved priority order (oldest-first by default) as badges with a drag handle, call icon, name, position, and delete (`x`) button; the phone number is available from the call icon on hover/focus.
2. Activating Call uses the device's `tel:` handler and leaves the waiting-list page state available when the user returns.
3. A director can remove a declining player using the badge's delete (`x`) button after confirming the scoped action; other event registrations and wait-list entries remain untouched.
4. Removing an unavailable queued player updates the queue without affecting the pending offer or other event entries.
5. The existing Player Name view continues to show pending-confirmation event names. In Event sort, a dedicated `Pending Confirmation` column appears immediately after `Waiting`, identifies the player awaiting payment with Call and confirmed delete actions, reveals the expiration time and remaining response time on badge hover/focus, and does not include pending offers in waiting totals. Queue-order timestamps are not displayed.
6. The director can remove unavailable players from the queue while an offer is pending. Clicking the pending player's `x` names the current and next player in the confirmation when a next player exists. When the queue is empty, the dialog omits the replacement clause and explains the spot will remain open. Cancel changes nothing; Continue removes the current pending entry and offers the spot to the next player if one exists.
7. After the server completes a replacement offer, refresh the screen data in place; the new player appears in Pending Confirmation, is removed from the queue, and the waiting count and expiration/remaining time are current.
8. The player receives the existing offer email. The director receives a separate concise email with the player's full name, offered event, confirmed events, direct entry link, and phone number; the director is not copied on the full player email.
9. Entries without a phone number or with stale status are handled clearly and safely.
10. Unauthorized users cannot perform removal, decline, reorder, or Offer spots actions.
11. A director can drag a player directly within an event queue. A visible insertion marker shows the proposed position; the new order saves automatically by adjusting `dateEntered`, updates displayed positions, determines future offers, and leaves other event queues unchanged. Queue-order timestamps are not displayed in the UI or to players.
12. The optional public count feature uses a separate unauthenticated request containing only event IDs and counts, excludes pending-confirmation offers, and can fail without preventing the player list from loading. At the bottom of Sort by Event, show a `Waiting Lists` summary table with `Event Name` and `Waiting Players` columns, using the event-heading font and weight and sorting rows by event ordinal number. Include only events with waiting entries.
13. In Event sort, `Open spots` appears before `Waiting`; for finite capacity it shows `max(0, maxEntries - numEntries)` from existing event configuration. When `maxEntries` is zero, it shows `Unlimited`. Increasing capacity alone creates no offers.
14. The director can select specific waiting-list event entries by name and confirm **Offer spots**. The request contains those event-entry IDs; selections need not be at the queue head and must not alter queue order. Finite offers are limited by the current number of open spots; unlimited-capacity offers are limited by the selected eligible entries. The server validates and offers the full selection atomically, then the Event view refreshes. Mobile cards show the open count or `Unlimited` and action together without horizontal scrolling.

## 9. Out of scope for this proposal

- Sending SMS messages from the system.
- Changing the 12-hour confirmation policy or cleanup schedule.
- Automatically skipping a player based on a phone call outcome.
- Removing a player from all tournament events or deleting their profile.

## 10. Decisions

- Use manual refresh for waiting-list and pending-offer data.
- Keep the existing 12-hour payment response window.
