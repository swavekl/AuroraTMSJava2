# Shared Ratings Central Architecture and API Findings

These notes apply to all specs in this folder. The source document is [RatingsCentralAPI_v9.txt](RatingsCentralAPI_v9.txt), API version 9 dated April 23, 2026.

The nightly player and club list download, `RatingsCentralPlayerRecord` updates, and `ratingscentralratinghistory` change tracking are specified in [Nightly Ratings Central List Import](ratings-central-import/SPEC.md).

The profile screen, RC identity selection, profile-save behavior, and RC-aware onboarding flow are specified in [Ratings Central Profile and Onboarding](profile-onboarding/SPEC.md).

## Ratings Central API facts

- The documented ratings download is a director-authenticated HTTP POST to `https://www.ratingscentral.com/ZippedListDownload.php?Version=6` with `LoginID` and `LoginPassword`. The response ZIP contains rating and club CSVs. There is no documented per-player rating lookup endpoint.
- The documented API provides current rating lists, but no historical ratings export or as-of-date rating lookup. Its section on importing historical data describes submitting old event reports, not querying historical player ratings.
- Rating rows include permanent RC player ID, name, rating, standard deviation, last-played date, primary RC club ID, city/state/province/postal/country, sex, sport, and cross-reference IDs. A rating of 0 means unrated/no rating.
- RC club IDs are not AuroraTMS club IDs. The separate club CSV provides RC club names.
- An event is submitted as a complete version 9 report by POST to `https://www.ratingscentral.com/ResultsUTF8.php`, with `From` and `Report` form fields. `OK` means relayed, not processed. RC reports processing problems by email.
- New RC players use unique negative report IDs in an event. Once processed, `https://www.ratingscentral.com/IDs.php?EventDirector={id}&EventDate={YYYY-MM-DD}` maps temporary report IDs to permanent IDs.
- Corrections resubmit the complete report, preserving director ID, event date, and each player's report ID while updating the submission timestamp.
- The API document imposes a fee for compensated use beyond submitting one's own events, and for extracting/displaying RC data in compensated software. Confirm licensing with RC before release.
- Use documented endpoints and CSVs; the API says not to scrape RC HTML. Director credentials and player data must remain server-side and protected.

## Shared identity and data model

- CSV entry import is provider-agnostic and is available independently of the tournament's rating-source setting. The selected provider determines rating/identity lookup; CSV parsing and roster reconciliation remain reusable for USATT, RC, Canadian, and future organizer-maintained rating sources.
- `UserProfileExt` is one row per AuroraTMS/Okta profile and stores the **single canonical AuroraTMS club FK** used for draw separation. Its required USATT `membershipId` is legacy compatibility data during migration.
- Add a source-neutral profile-to-rating identity mapping: profile ID, provider (`USATT`, `RATINGS_CENTRAL`), external player ID, and audit timestamps. The server identity service checks uniqueness before create/replacement, and database constraints enforce at most one identity per profile/provider and one profile per provider/external ID. Conflicts leave existing mappings unchanged; database constraints protect against concurrent requests.
- A USATT ID and an RC ID are separate identities; never store an RC ID in `membershipId`.
- `RatingsCentralPlayerRecord` is an imported RC directory/rating snapshot keyed by permanent RC ID. It can exist before an RC player has an AuroraTMS profile. Store RC name, rating, deviation, last played, state/location, sex/country, primary RC club ID, sport, and import timestamp.
- During RC club-list import, follow the Omnipong `addNewClubs` pattern: load `ClubEntity` once, build in-memory lookup maps for canonical names and individual `alternateClubNames` terms, and reuse matching clubs or create missing clubs in `ClubEntity`. Build an in-memory RC club ID to AuroraTMS club ID map for the current import and use it to resolve player `PrimaryClub` values without per-player/per-club database lookups.
- `RatingsCentralClubRecord` is a persistent RC-ID-to-AuroraTMS-club crosswalk/audit record, keyed by RC club ID and containing source name, resolved `clubFk`, import timestamp, and resolution/change status. Rebuild the in-memory map from this crosswalk on later imports and compare source names to detect RC-side changes. It is not a second club-name master and is not used by draw/runtime club lookups. Never equate numeric IDs across systems.
- Use `UserProfileExt.clubFk` as the only player club used by draw logic. Resolve imported RC player `PrimaryClub` IDs through the crosswalk and update the profile's canonical club under the reviewed update policy. Preserve a non-null club FK on routine RC refresh; missing RC `PrimaryClub` (0) must not clear it.
- To support RC-only profiles, `UserProfileExt` must be creatable without a USATT membership or profile-level fields must move to a source-neutral profile extension. Do not make membership nullable until dependent USATT callers are migrated. Keep club data local and batch-loaded; do not add per-player Okta calls.
- Current `TournamentEntry` is keyed by AuroraTMS profile ID. The existing import wizard provisions missing profiles using a missing-profile CSV/email step and its default-password behavior. RC-only profiles must not receive synthetic USATT memberships. A confirmed new-to-RC profile has no RC mapping until RC assigns a permanent ID; it receives an event-scoped negative report ID when reporting results.

## Existing implementation findings

- `UsattPlayerRecord` and `UsattDataService` are USATT-specific; many rating-dependent paths currently read them directly.
- `TournamentEntryController.updateRatings` reads current USATT rating and USATT rating history. For RC, a nightly ZIP import records rating changes in `ratingscentralratinghistory`, using the effective date from the RC export as `final_rating_date`. When RC history has no row for the requested eligibility date, the provider returns `0`.
- Draw paths load `UserProfileExt` for participant profile IDs in batches and load unique `ClubEntity` rows in batches. Draw generation uses stored `TournamentEntry.seedRating`; an identity table should not cause per-player queries. RC-only display hydration will add a bounded batch read of RC identity/player records, while canonical club lookup remains unchanged.
- `ResultsReportService` creates the existing Excel **Match Results** report. RC needs a separate version 9 text report service and report option.
- `ImportTournamentService.extractPlayerEntriesDetails` produces maps with `playerName`, `state`, `clubName`, `ratings`, `events`, and optional `doublesPartnerNames`. `importEntriesInternal` currently accepts HTML and extracts these maps internally. Refactor its common reconciliation core to accept the extracted list so Omnipong and CSV adapters share player/event add-update-drop logic.
- Omnipong account creation is USATT-specific; CSV/RC should reuse the wizard's missing-profile email collection and profile provisioning behavior, not invoke its USATT record creation unchanged.

## Cross-cutting decisions to resolve

1. Confirm RC commercial-use terms, account ownership, director credentials, and the official password-encoding utility.
2. Confirm the exact RC export field/date format for `final_rating_date`.
3. Obtain a representative anonymized organizer CSV and confirm it can be exported in the documented six-column one-row-per-player format. CSV uploads are full roster snapshots.
4. Decide whether the default-password profile provisioning behavior needs changes for imported RC-only users.
5. Define the review role/workflow for ambiguous RC club-name matches and changes to an existing RC-to-AuroraTMS club mapping. Unmatched RC clubs are created in the existing `ClubEntity` table during RC club-list import.

