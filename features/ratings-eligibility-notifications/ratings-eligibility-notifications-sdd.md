# Ratings Eligibility Rechecks and Notifications: SDD

## Status

Proposed. This document specifies how tournament rating changes are checked against event eligibility rules, including
team-based rules that must be enforced during registration and monitored across the registration period.

## Purpose

Keep event eligibility current when player ratings change after entry. Individual and doubles entries already receive
post-rating-update checks and email notices. Team events need an event-configured roster calculation, a nightly
re-evaluation for future tournaments, and notifications sent to the team captain and active team members when their
team becomes ineligible.

This SDD covers rating inputs, team eligibility evaluation, Team Builder feedback, scheduled rechecks, notification
recipients, and deduplication. It does not replace the existing individual or doubles rating restriction rules.

## Current processing path and gap

After a ratings file is processed, `RatingsProcessingController` publishes `RatingsProcessingEndEvent`. The
`RatingsProcessingEventListener` receives it after the transaction commits, refreshes entry seed and eligibility ratings
for future ready tournaments, and checks entered individual and doubles events when an entry's eligibility rating
changes. It emails the affected player and tournament director.

The current listener evaluates `TournamentEventEntry` rows as player entries and has no team-roster qualification
calculation or team-level recipient resolution. Team events create an event entry for each active member, so applying a
player restriction independently to each row cannot represent a rule such as the JOOLA team cap. Extend the existing
post-rating-update flow to evaluate each team once per team event and avoid sending duplicate player-level notices for
that team's team-event entries. Keep individual and doubles processing unchanged.

Run the eligibility recheck as part of the nightly ratings-update flow, after the rating update commits. The current
code-level trigger is the post-import event; do not add a second independent schedule if the nightly import already
invokes that flow. Each configured rating-provider update must trigger the shared rechecker, and the recheck must be
safely rerunnable if the update process retries.

## Event-configured team eligibility checker

Each team event has one optional `teamEligibilityChecker` configuration in its General Information settings. The checker
is a shared server-side component used by Team Builder and the nightly rating-update process. Its configured type selects
one of these algorithms:

| Checker type | Purpose |
|---|---|
| `NONE` | No team rating eligibility rule is configured. |
| `COMBINED_RATING_UPPER_BOUND` | Compare the configured combined team rating with this team event's upper bound, such as U3000. |
| `JOOLA_QUALIFICATION` | Apply the JOOLA qualifying-rating and highest-player-spread rules below, with a separate seeding rating. |

Do not compose multiple checkers or place format-specific conditionals in notification code. If an event needs a new
algorithm, add a named checker type and define its inputs here. The selected tournament rating provider supplies the
ratings and as-of-date values for the configured algorithm.

The event-level configuration is separate from division team-match format and from competition divisions created in
later draw stages. A conceptual configuration is:

```json
{
  "teamEligibilityChecker": {
    "type": "COMBINED_RATING_UPPER_BOUND",
    "ratingDateSource": "TOURNAMENT_ELIGIBILITY_DATE",
    "aggregateRatingSource": "EVENT_TEAM_RATING_CALCULATION",
    "maxCombinedRating": 3000
  }
}
```

For `COMBINED_RATING_UPPER_BOUND`, use the event's existing **Team Rating Calculation** and the tournament's
eligibility rating date. Configure one inclusive `maxCombinedRating` for the team event. Each division-specific team
event (for example, U3000 Teams and U4000 Teams) has its own checker configuration and limit. Teams enter the
appropriate event; they do not select an additional registration division in Team Builder. The configured aggregate
rating passes when it is `<= maxCombinedRating`; for U3000, 3,000 passes and 3,001 fails. In the team event's General
Information tab, `maxCombinedRating` is entered in the field labeled **Maximum Combined Team Rating**; do not add a
second limit field. The value is an inclusive cap.

For `JOOLA_QUALIFICATION`, use the tournament-level eligibility rating date for qualifying ratings and store the
seeding date with the checker configuration:

```json
{
  "teamEligibilityChecker": {
    "type": "JOOLA_QUALIFICATION",
    "seedingRatingAsOfDate": "2026-11-18"
  }
}
```

The upper-bound checker deliberately uses the event's configured Team Rating Calculation so the eligibility limit and
team's combined rating use the same formula. The tournament eligibility rating date supplies its rating snapshot. The
seeding rating may use another method or date. A checker evaluation must not silently change the selected event rating
calculation or its stored result.

The **Team Rating Calculation** selector is independent of **Team Eligibility Checker**. Its options include Average
of All Players, Sum of top 3 players, Sum of top 2 players, and JOOLA algorithm. Selecting JOOLA algorithm calculates
the JOOLA qualifying and seeding values and uses the seeding value for event rating and draw seeding; it does not
enable the JOOLA eligibility checker. Conversely, selecting `JOOLA_QUALIFICATION` applies the JOOLA eligibility
formula regardless of the selected event rating calculation. Keep the Seeding Rating Date field visible beside the
checker and disable it when neither JOOLA algorithm nor JOOLA Qualification is selected.

### JOOLA qualifying and seeding strategy

For `JOOLA_QUALIFICATION`, use the team's active roster of three to five rated players. Sort each dated rating set from lowest
to highest. Do not mix rating values from the qualifying and seeding dates.

| Active roster size | Qualifying rating | Seeding rating |
|---|---|---|
| 3 players | Average of all 3 | Average of all 3 |
| 4 players | Average of the lowest 3 | Average of the highest 3 |
| 5 players | Average of the middle 3 | Average of the highest 3 |

The qualifying rating uses the tournament's configured eligibility rating date (October 7 in the JOOLA example). The
seeding rating uses the independently configured November 18 snapshot. Do not duplicate the tournament eligibility date
in each team event. Store the seeding date in event configuration rather than hard-coding calendar dates into shared
rating code. The JOOLA checker type selects these formulas; other events choose another checker type rather than
changing these formulas through arbitrary rule composition.

The highest player rating on the tournament eligibility date must be no more than the qualifying rating plus the allowed spread. Select the
spread using the unrounded qualifying average:

| Qualifying rating | Maximum spread |
|---|---:|
| `<= 1200` | 500 |
| `> 1200` and `<= 1999` | 400 |
| `> 1999` and `<= 2199` | 300 |
| `> 2199` | 200 |

Eligibility passes when `highest qualifying-date player rating - qualifying rating <= maximum spread`. Compare using
full precision; round only values shown to users. For example, qualifying rating 1,475 permits a highest player rating
of 1,875; qualifying rating 2,035 permits a highest rating of 2,335. A committee exception is an explicit audited
override tied to the team/event and rule evaluation; it must not silently modify the configured thresholds.

The method above requires at least three active players and supports at most five. A roster outside that range or
without enough dated ratings is `NOT_EVALUABLE`, not automatically eligible. Team Builder must identify the missing
data or roster requirement. Use the selected rating provider's documented as-of-date behavior; do not silently
substitute a different provider or an unrelated rating value.

### Provisional values before configured rating dates

Registration may open before the tournament eligibility date or the configured seeding date. Before either snapshot
date has passed, use the latest available rating from the configured provider as a provisional value and label it
provisional in Team Builder. After the date passes, use the provider's rating history as of that date. A correction to
a historical rating can therefore trigger a later re-evaluation. A change only to the seeding rating may change team
seeding but must not send an eligibility warning when the qualifying rule still passes.

## Team Builder eligibility requirements

Use the same server-side eligibility evaluator for registration and nightly rechecks so both paths apply identical
rating dates, formulas, precision, and roster-status rules.

- On team creation, invitation acceptance, roster change, and team-entry/cart confirmation, evaluate the projected
  committed roster using the configured team rule.
- Recalculate after each accepted member addition/removal. For `COMBINED_RATING_UPPER_BOUND`, show the event's
  combined rating and inclusive upper bound.
  For `JOOLA_QUALIFICATION`, show qualifying rating, highest qualifying-date player rating, applicable spread cap, and
  seeding rating. Show an eligible / ineligible / not-yet-evaluable result with the reason. Mark provisional
  calculations until their configured rating date(s) have passed.
- Enforce eligibility on the server when confirming a new team entry or a roster change. Do not trust a client-supplied
  team rating or eligibility result. A pending unaccepted invitation is not an active roster member; include accepted
  pending additions in the projected roster that would be committed by the current cart.
- If the projected team fails the configured checker, prevent confirmation of the invalid team state and explain which
  roster change or rating limit must be addressed. Let the captain edit the roster while
  registration remains open. A committee override follows the audited override flow above.
- For `JOOLA_QUALIFICATION`, display seeding rating separately from qualifying rating. Do not reuse the existing
  generic team rating value as the qualifying rating unless the checker explicitly defines them as the same calculation.

## Nightly re-evaluation

After ratings have been updated and committed, inspect future ready tournaments that have team events and team entries.
Use the event's configured checker type, provider, rating date(s), event limit when applicable, and current team roster
state. Evaluate each distinct active team once per event, not once per member event-entry row.
Re-evaluate when an input used by the selected checker changes or when a configured rating date becomes authoritative;
a seeding-only change updates the seeding rating but does not create an eligibility notification.

For each team/event evaluation:

1. Resolve the team event's active roster from confirmed team members whose roster status is `ENTERED`, plus accepted
   `PENDING_ADDITION` members only when they belong to the projected committed cart being evaluated. Exclude unaccepted
   invitations and members pending deletion from the committed roster.
2. Load each member's qualifying and seeding ratings from the configured provider and applicable as-of dates.
3. Invoke the configured checker and persist its result, including calculated aggregate/qualifying rating, seeding
   rating when applicable, pass/fail status, and the reason for failure.
4. Persist the evaluation result and input fingerprint before or atomically with notification enqueueing, so retries do
   not resend the same alert.
5. If eligibility changed from eligible to ineligible, notify the captain, all active confirmed team members, and the
   tournament director. Send individually addressed messages (or use BCC) so recipients' email addresses are not
   exposed to other members. Include team and event names, the rating dates, calculated values, violated constraint,
   and a link to Team Builder for the captain or team entry for other members.
6. If the team becomes eligible again, clear the active ineligible state. A later eligible-to-ineligible transition
   sends a new notice. Do not send the same notice on every nightly run while the team remains ineligible.

If a member is added to an already-ineligible team, show the current state in Team Builder. Notify the new active member
as part of their team eligibility context; do not resend the unchanged alert to every existing recipient solely because
the roster changed. If the tournament registration/roster freeze has passed, the team and director still need to see
the result; Team Builder is read-only and the notice directs roster corrections to the tournament director.

Keep notification state durable and scoped to a team, team event, and rule version. A rule change requires re-evaluation.
An email delivery failure must remain retryable without duplicating messages already delivered. Record evaluation time,
rating inputs/dates, pass/fail result, reason, and notification delivery status for audit and support.

## Notification content

For a team disqualification notice, identify:

- Tournament, team event, and team name.
- The configured rating dates and whether a displayed value is provisional or final.
- For `COMBINED_RATING_UPPER_BOUND`, the event's aggregate formula, actual combined rating, and inclusive upper bound.
- For `JOOLA_QUALIFICATION`, qualifying rating, highest qualifying-date player rating, maximum permitted spread, the
  amount exceeded, and current seeding rating clearly separated from qualification.
- The next action: review the roster in Team Builder before the registration deadline, or contact the tournament
  director after roster freeze.

Do not state that the individual player is disqualified from unrelated individual or doubles events because the team
cap failed. Existing event-level player/doubles notices retain their current event-specific wording and recipients.

## Acceptance criteria

1. Team Builder and the nightly evaluator use the same server-side rule calculation and provider/date inputs.
2. Exactly the checker type selected in Team event configuration is invoked; no separate or combined rule list is evaluated.
3. `JOOLA_QUALIFICATION` uses the specified roster-size formulas and separate qualifying / seeding
   snapshots; the highest qualifying-date rating is checked against the qualifying-rating tier cap.
4. `COMBINED_RATING_UPPER_BOUND` applies the event's Team Rating Calculation and event-level inclusive maximum during
   Team Builder and nightly re-evaluation.
5. Eligibility comparisons use full-precision averages, and displayed rounding does not alter pass/fail results.
6. A team event rating change is evaluated once per team/event even though each member has a team event entry.
7. An eligible-to-ineligible transition sends one team-level notice to the captain, active confirmed members, and
   tournament director; an unchanged ineligible result does not resend it each night.
8. Recovery to eligible clears the active alert, and a later transition to ineligible can send a new notice.
9. A seeding-only rating change updates the seeding value without sending an eligibility notice when qualification
   still passes.
10. Individual and doubles eligibility checks and notifications continue to behave as before.
11. Missing roster/rating inputs produce `NOT_EVALUABLE` with a specific reason rather than silently treating the team
   as eligible.

## Related documents

- [Team registration and Team Builder requirements](../team-tournaments/team-registration/team-registration-sdd.md)
- [Team event configuration](../team-tournaments/event-roudns-divisions-configuration/team-event-configuration-sdd.md)
- [Tournament rating provider](../ratings-central-support/tournament-rating-provider/SPEC.md)
