# Tournament Rating Provider Configuration and Identity Migration

## Goal

Let each tournament select USATT or Ratings Central while preserving existing USATT behavior and supporting RC-only AuroraTMS profiles.

## Requirements

1. Add a tournament rating-source setting with values `USATT` and `RATINGS_CENTRAL`. Existing tournaments default to `USATT`.
2. Tournament entries remain keyed by AuroraTMS profile ID. Provider-specific IDs are stored separately and never substituted into `UserProfileExt.membershipId`.
3. Introduce a source-neutral identity mapping with profile ID, provider, external player ID, and audit timestamps. A profile may have at most one identity per provider, and an external identity may belong to at most one profile. Before every identity create or replacement, the server-side identity service must check that the external ID is not linked to another profile and that the target profile has no other identity for that provider. A replacement may replace that profile's existing mapping atomically. Enforce database uniqueness of `(profileId, provider)` and `(provider, externalPlayerId)` as a final guard against concurrent requests; return a conflict without changing either mapping when a check fails.
4. An RC-only profile has a profile ID and RC identity but no USATT identity. A profile may have USATT, RC, both, or neither.
5. `UserProfileExt.clubFk` remains the one canonical local club affiliation used by draw logic. Keep it on the one-row-per-profile extension, not repeated on rating identity rows.
6. USATT membership operations remain USATT-specific. Existing USATT account linking, membership checks, reports, and JustGo enrichment retain their current behavior during rollout.

## Rating provider contract

Tournament services request both a player's current rating and the player's rating as of a supplied eligibility date through a source-aware provider selected by tournament configuration. The as-of result comes from the selected provider's history data, never another provider's history. A rating result should include value, rated/unrated state, source player ID, and data/import timestamp.

### Eligibility and rating-change history

- Preserve the existing USATT eligibility behavior based on `usattratinghistory`: each recorded change captures the initial and final rating and their dates. `tournament_fk` may remain null when the source import does not identify a tournament; eligibility needs the rating and date change, not the tournament association.
- The nightly ZIP import and `ratingscentralratinghistory` schema/change detection are specified in [Nightly Ratings Central List Import](../ratings-central-import/SPEC.md). Use the latest RC history row with `final_rating_date` on or before the tournament's eligibility date. Do not query USATT history for RC tournaments.
- The documented RC API provides a current player/club ZIP list, not historical ratings or an as-of-date ratings query. RC history in AuroraTMS is built from nightly imports. If there is no qualifying `ratingscentralratinghistory` row for the eligibility date, the RC provider returns rating `0`; it does not substitute the current rating, CSV value, stored seed/eligibility value, or USATT history.

## Migration preserving USATT behavior

1. Add the identity table without changing `UserProfileExt` constraints.
2. Backfill `(profileId, USATT, membershipId)` rows from existing `UserProfileExt`. Detect duplicates/conflicts; do not silently select a profile.
3. Add compatibility service methods that read the new mapping first and fall back to `UserProfileExt`; temporarily dual-write from one transaction-aware service.
4. Route all identity creation and replacement through the server-side identity service and its uniqueness checks. Migrate account linking, profile, tournament entry, draw/seeding, eligibility, reports, and membership consumers incrementally. Keep membership-only operations on compatibility APIs as needed.
5. To enable RC-only profiles, make profile extension rows creatable without USATT membership only after consumers are migrated, or move profile-level fields to a source-neutral extension. Retain `clubFk` once per profile. Do not create a fake USATT membership for RC-only players. `UserProfileExt.membershipId` becomes nullable only after the application has moved completely to the provider-neutral identity model and all USATT consumers have been migrated off the legacy field.
6. Preserve existing `usattratinghistory` data and its USATT membership associations. Add `ratingscentralratinghistory` separately, keyed by RC player ID, and populate it through the nightly RC ZIP import described in [Nightly Ratings Central List Import](../ratings-central-import/SPEC.md). Keep rating history provider-specific while exposing a common as-of-rating service to tournament operations.
7. Make the identity table authoritative after reconciliation. Keep old compatibility reads/writes until usage confirms no remaining consumers; remove them in a later cleanup.
8. Validate counts and uniqueness of legacy mappings, USATT profile/membership lookup, account linking, draw/report behavior, and rollback with original USATT data untouched.

## Acceptance scenarios

- Given an existing tournament without a rating source, when it is loaded, then USATT remains selected and behavior is unchanged.
- Given an RC tournament and a linked RC identity, when a rating is requested, then the RC provider is used and the RC ID is never treated as USATT membership.
- Given a client attempts to link an external ID already assigned to another profile, when the identity service processes the request, then it rejects the change without reassigning the identity or changing either profile's mapping.
- Given concurrent requests attempt to link the same provider ID to different profiles, when both are processed, then database uniqueness allows only one mapping and the losing request receives a conflict without partial changes.
- Given an RC-only user, when their profile and tournament entry are provisioned, then no USATT membership is required and club data remains available locally.
- Given the nightly RC ZIP import detects a player's rating changed, when the import is processed, then `ratingscentralratinghistory` records old/new ratings and the RC effective date as `final_rating_date`, without requiring a tournament FK.
- Given an RC tournament, when the provider is asked for a current rating or a rating as of its eligibility date, then each value is resolved from RC data and `ratingscentralratinghistory` respectively.
- Given no RC history row on or before an eligibility date, when the RC provider calculates the as-of rating, then it returns `0` and does not fall back to the entry snapshot, seed, or another provider.
- Given migration completes, when existing USATT identity mappings are compared, then every prior profile/membership mapping remains equivalent and unique.

## Open questions

- Confirm the exact RC export field and date format that maps to `final_rating_date`.

