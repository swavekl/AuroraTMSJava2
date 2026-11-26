# Nightly Ratings Central List Import

## Goal

Keep AuroraTMS's local Ratings Central player and club data current through a scheduled server-side import. Record rating changes with the effective dates supplied by RC so RC tournaments can calculate eligibility ratings as of a cutoff date.

## Scope

- Download and process the RC ZIP containing player rating and club CSV lists.
- Upsert `RatingsCentralPlayerRecord` with the latest RC player snapshot.
- Reconcile RC clubs into the existing AuroraTMS `ClubEntity` table and maintain `RatingsCentralClubRecord` as the RC-to-AuroraTMS ID crosswalk.
- Append rating changes to `ratingscentralratinghistory` when an existing player's rating changes.
- Record import status, counts, and failures; support scheduled nightly execution and authorized manual execution.

Tournament provider selection and the eligibility lookup contract are defined in [Tournament Rating Provider](../tournament-rating-provider/SPEC.md). Canonical club matching is defined in [Rating Provider Operations](../rating-provider-operations/SPEC.md).

## Download and schedule

1. Add a Quartz `DailyUpdateRatingsCentralJob` and its `JobDetail`/`Trigger` configuration, following `DailyUpdateRatingsJob` and `DailyUpdateRatingsJobConfig`. The trigger runs every night; its execution time and time zone are configurable. Prevent overlapping executions and provide a dedicated configuration switch to disable the job.
2. The job runs under the system principal, as the existing JustGo ratings job does, and delegates work to the RC import service. Keep downloading, parsing, reconciliation, and persistence in the service so the authorized manual refresh uses the same pipeline.
3. On the server, POST the director credentials to `https://www.ratingscentral.com/ZippedListDownload.php?Version=6` and receive the ZIP response. Keep credentials and downloaded player data server-side.
4. Parse and validate both CSVs before applying changes. Reject a missing file, malformed archive, invalid CSV structure, duplicate RC player/club IDs, or unusable dates without replacing the last successfully imported dataset.
5. Record start/end time, outcome, row counts, and error details. Expose the most recent successful import time and failure state to administrators so stale data is visible.
6. Do not call RC once per player. A list import is the source for player and club updates.

## Player snapshot processing

- Key `RatingsCentralPlayerRecord` by permanent RC player ID. Upsert the RC fields available in the rating CSV, including name, rating, standard deviation, last-played/effective date, primary RC club ID, city, state, province, postal code, country, sex, sport, cross-reference IDs, and import timestamp.
- RC rating `0` means unrated. Preserve that value and do not interpret it as a positive rating.
- RC player IDs remain provider identities. Never copy an RC ID into `UserProfileExt.membershipId`; profile-to-provider links use the source-neutral identity mapping.
- Retain records not present in a later RC list unless the import contract explicitly identifies deletions. Do not infer a player is deleted from absence alone.

## Rating change history

- Before replacing an existing player's current rating, compare the previous value with the newly imported value. When the rating changes, append a row to `ratingscentralratinghistory`.
- Store the permanent RC player ID, `initial_rating`, `initial_rating_date`, `final_rating`, and `final_rating_date`. The initial value/date come from the prior `RatingsCentralPlayerRecord`; the final value/date come from the incoming RC data. In particular, set `final_rating_date` from the date in the RC export, not the nightly job's download or processing time.
- Record numeric rating changes, including changes to or from RC's unrated value of `0`. Do not add history rows when the rating is unchanged.
- Keep `tournament_fk` optional and null when RC does not identify which tournament caused the change. The tournament association is not required to calculate eligibility.
- Prevent duplicate history rows for the same RC player and rating dates. Process a ZIP retry idempotently: reprocessing unchanged source data must not duplicate change history.
- On the first import for a player, upsert the current player snapshot without inventing a prior rating change. For an eligibility date with no qualifying history row, the RC provider returns `0` as defined in the tournament provider spec.
- RC's documented API provides current rating lists but no historical ratings or ratings-as-of-date endpoint. RC history begins when AuroraTMS starts recording nightly imports. It does not reconstruct earlier changes; if no qualifying history row exists for an eligibility date, the RC provider returns `0` as specified in the tournament provider spec.

## Club list processing

- Use the RC club CSV to reconcile clubs into the existing `ClubEntity` table. Load AuroraTMS clubs once, build in-memory lookup maps using normalized `clubName` and comma-separated `alternateClubNames`, and reuse a matching club. Create an unmatched RC club in `ClubEntity` using its RC club name.
- Persist each RC club ID to AuroraTMS club FK association in `RatingsCentralClubRecord`, including source name and import/change metadata. Rebuild an in-memory RC ID to AuroraTMS club ID map for the import and use it to resolve each player's `PrimaryClub` value.
- Never equate RC numeric club IDs with AuroraTMS club IDs. `ClubEntity` remains the only club-name master; runtime club and draw lookups continue to use `UserProfileExt.clubFk` and `ClubEntity`.
- For RC players linked to AuroraTMS profiles, resolve club affiliation through the source-neutral identity mapping and update the single `UserProfileExt.clubFk` under the reviewed profile-club update policy. Preserve an existing club during routine refresh unless an authorized change is approved; RC primary club ID `0` never clears it. Batch-load the relevant mappings and profiles.
- If matching is ambiguous, do not assign an arbitrary club or create a duplicate. Preserve the RC source row and mark the mapping for review according to the club resolution workflow.
- RC primary club ID `0` has no AuroraTMS mapping and must not clear an existing `UserProfileExt.clubFk`.

## Import consistency and failure handling

- Parse and validate the entire ZIP before changing current player/club data or writing history.
- Apply the player snapshot updates, rating history inserts, RC club crosswalk updates, and canonical club changes as one logical import. A failed download, parse, validation, or persistence operation must leave the previous successful RC dataset active; record the failed attempt separately.
- If the dataset size requires batched database writes, use staging/versioning or an equivalent publication mechanism so readers do not observe a partially imported rating list. Publish the new import only after all required rows are applied successfully.
- Repeated imports of the same source data are idempotent for player records, club mappings, and rating history.

## Acceptance scenarios

- Given valid director credentials and a valid ZIP, when the nightly job runs, then player and club data are imported and the successful import timestamp and row counts are recorded.
- Given the nightly Quartz trigger fires, when `DailyUpdateRatingsCentralJob` executes, then it runs the RC import service under the system principal and does not overlap another execution.
- Given a player's RC rating changed since the prior import, when the new list is applied, then `ratingscentralratinghistory` stores the old/new values and the source effective date as `final_rating_date`.
- Given a retry of the same ZIP, when it is processed again, then no duplicate rating history rows or club records are created.
- Given a malformed ZIP or CSV, when import validation fails, then the prior successful RC player data remains active and the failure is recorded.
- Given an RC club absent from `ClubEntity`, when the RC club list is imported, then an AuroraTMS club is created and its ID is associated with the RC ID in `RatingsCentralClubRecord`.
- Given a player with a nonzero RC primary club ID, when player and club lists are reconciled, then the in-memory RC-to-AuroraTMS map resolves the canonical club without a per-player RC club lookup.
- Given an RC rating history row on or before an event's eligibility date, when the RC provider calculates eligibility, then it returns the final rating from the latest qualifying row.
- Given no RC rating history row on or before an event's eligibility date, when the RC provider calculates eligibility, then it returns rating `0` without falling back to the current snapshot or imported tournament entry value.

## Open questions

- Confirm the exact player CSV date field and date format used for `final_rating_date`.
- Confirm RC list refresh limits and licensing terms for scheduled storage/display in AuroraTMS.
