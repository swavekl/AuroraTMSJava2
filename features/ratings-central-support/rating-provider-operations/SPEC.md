# Rating Provider Data and Tournament Operations

## Goal

Import RC's player/club lists and use locally cached provider data for registration, validation, seeding, eligibility, draw display, and related tournament operations.

## RC list import

The download schedule, ZIP processing, updates to `RatingsCentralPlayerRecord` and `ratingscentralratinghistory`, RC club reconciliation, and failure handling are specified in [Nightly Ratings Central List Import](../ratings-central-import/SPEC.md). The importer uses bulk list processing; it must not query RC once per player.

## Canonical club handling

- `ClubEntity` remains the only club-name master, and `UserProfileExt.clubFk` remains the one canonical player club affiliation. Draw and runtime club lookup code uses these same tables regardless of ratings provider.
- When importing the RC club list, load `ClubEntity` records once and build in-memory lookup maps from normalized canonical names and individual comma-separated `alternateClubNames` terms. The aliases are names players use for the club. Reuse a matching AuroraTMS club; when no match exists, create an AuroraTMS `ClubEntity` using the RC club name and record its FK in the crosswalk. Populate the in-memory RC ID to AuroraTMS club ID map from the persisted crosswalk and newly reconciled rows, then use it to associate imported RC player records with canonical clubs. Do not equate numeric IDs across systems.
- If a source name matches multiple AuroraTMS clubs, apply the same deterministic matching precedence used by Omnipong where there is a clear preferred match; otherwise flag it for organizer/admin resolution instead of linking or creating a duplicate. Record the RC name and resolution state in the crosswalk so later imports can detect source name changes and reuse a prior confirmed mapping.
- When importing player records, resolve `PrimaryClub` through the RC-to-AuroraTMS crosswalk and set the player's single `UserProfileExt.clubFk` according to the reviewed update policy. RC club ID 0 never clears an existing FK. A detected change to the RC name or player primary club must be visible for review; routine refresh must not silently replace an existing profile club affiliation.
- `RatingsCentralClubRecord` is not queried as an alternate club-name table during draws, entry validation, or other runtime operations. Its purpose is import reconciliation, change detection, and audit.

## Registration and rating lookup

- Match a tournament entrant to an existing RC identity first. Candidate matching by USATT ID or normalized name/state may assist but is not authoritative when ambiguous.
- Read RC ratings and player display fields from the local `RatingsCentralPlayerRecord`. Do not silently substitute USATT ratings if RC data is missing/stale; surface import age/error and apply an explicit unrated/stale policy.
- Route seed, entry-validation, rating display, and tournament operations through the selected provider. Store current seed/eligibility values on `TournamentEntry` as existing flows require.
- RC list data provides a current rating and a source date, not a complete historical series. The documented API has no historical ratings or as-of-date query. Record old/new ratings when imports detect changes and use the RC source date as the effective date. Use the locally accumulated history for eligibility as-of dates; if no qualifying history exists, the RC provider returns `0` as specified in [Tournament Rating Provider](../tournament-rating-provider/SPEC.md).
- On each nightly ZIP import, compare imported RC ratings with the prior `RatingsCentralPlayerRecord`; when a rating changes, append an initial/final rating row to `ratingscentralratinghistory`, keyed by permanent RC player ID. Populate `final_rating_date` from the effective date in the RC export, not the download timestamp. Keep `tournament_fk` optional.
- Eligibility queries use the latest `ratingscentralratinghistory` row whose `final_rating_date` is on or before the tournament eligibility date. Keep this history separate from `usattratinghistory`; route both through the selected provider's as-of-rating service.
- RC list includes name/state, so RC-only draw and match displays can hydrate these fields through a batch profile-to-RC-identity-to-player-record query. Do not make per-player Okta REST calls.

## Performance expectations

- Existing draw paths batch-read `UserProfileExt` by profile IDs and `ClubEntity` by unique club IDs. Keeping `clubFk` there leaves club lookup unchanged.
- Draw generation uses the seed rating already stored on `TournamentEntry`; it need not fetch rating identities during placement.
- RC-only display hydration adds one indexed batch query (or join/projection) for identities/player records. Rating refresh/validation should also batch by participant IDs. For N entrants, use a small fixed number of list queries, not N lookups.
- Avoid loading the rating identity table for club-only reads. Add indexes/unique constraints on `(profileId, provider)` and `(provider, externalPlayerId)`.

## Acceptance scenarios

- Given a valid RC ZIP, when imported, then both lists become active together with a visible timestamp.
- Given a malformed ZIP/CSV, when import fails, then previous records remain available.
- Given an RC entrant with a cached player row, when ratings and draw display data are needed, then a batch local lookup returns rating/name/state without contacting RC or making per-player Okta calls.
- Given a confirmed RC primary club mapping, when the player's profile has no canonical club, then `UserProfileExt.clubFk` is backfilled; an existing club is not overwritten by routine refresh.
- Given an unambiguous matched or unmatched RC club, when its club list is imported, then its canonical AuroraTMS club is linked or created in `ClubEntity` and the RC-to-AuroraTMS association is recorded in the crosswalk.
- Given an ambiguous RC club name, when the list is imported, then it is queued for review and no duplicate club is created or assigned arbitrarily.

## Open questions

- Confirm RC list refresh cadence/limits and commercial display/cache rights.
- Confirm the exact RC export field/date format for `final_rating_date`.
- Decide who may resolve ambiguous RC club names and approve changes to an existing RC-to-AuroraTMS mapping.

