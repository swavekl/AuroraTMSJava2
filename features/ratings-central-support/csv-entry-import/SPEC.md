# CSV Tournament Entry Import

## Goal

Allow organizers who collect registration and payment on their own website to import player/event entries from CSV through the existing tournament Players screen, while reusing AuroraTMS's existing entry reconciliation.

## Entry point and wizard

- Start from `/ui/tournaments/playerlistbig/{tournamentId}` using the existing **Import Entries** action.
- Extend the current import wizard with two source paths: existing Omnipong tournament selection/HTML import and CSV upload. Preserve Omnipong behavior.
- CSV import is available regardless of the tournament's configured rating provider. It must work with USATT, Ratings Central, and future Canadian or organizer-maintained providers. The selected provider controls rating and identity resolution; it does not control whether CSV import is offered.
- CSV import uses the existing asynchronous job/progress pattern (`ImportProgressInfo`) and reports added, updated, removed, and unresolved counts.

## Required CSV format

The organizer may produce the file with PHP, a spreadsheet, or any other software, but it must follow AuroraTMS's documented CSV format. AuroraTMS does not map arbitrary source headers. Provide a downloadable example/template and concise field documentation. The format follows the information shown on Omnipong's Players by Name and doubles-entry pages. Accept UTF-8 CSV with standard quoted-field escaping and these exact headers:

| Header | Required | Meaning |
| --- | --- | --- |
| `LastName` | Yes | Player family name. |
| `FirstName` | Yes | Player given name. |
| `State` | No | State/province used for profile matching and display. |
| `ClubName` | No | Player's club name; resolve to the canonical AuroraTMS club. |
| `Ratings Seed / Elig` | Yes | Current seed rating and eligibility rating separated by `/`, e.g. `2067 / 2017`. Use as matching evidence for players with the same name and as the imported entry values. A confirmed record from the configured provider takes precedence when the provider service refreshes entry ratings. |
| `Events` | Yes | Semicolon-separated configured tournament event names entered by this player. For a doubles event, append the partner in parentheses using first-name last-name order, e.g. `KY State Championship Doubles (Utku Gulbulak)`. |
 

Use exactly one row per player. Put all entered events in the `Events` field, separated by semicolons. For doubles, append the partner's first and last name in parentheses immediately after that event name. Each doubles participant's row must name the other player as partner. Omnipong's four-letter event abbreviations are not accepted in this CSV; use the full event names configured in AuroraTMS, for example `Under 1200 RR`, `Under 1800 RR`, and `KY State Championship Singles`. Every event name must exactly match a configured name, including spelling, punctuation, and spacing. Do not accept aliases, codes, case-insensitive alternatives, or silently create events during import. If the name does not match, block the import and ask the organizer to correct the CSV or configure the event in AuroraTMS first.

Quote every CSV field, including headers, using double quotes. Escape an embedded double quote by doubling it (`""`) according to standard CSV quoting rules.

The organizer should export the current seed and eligibility ratings shown on their registration roster. Use them with name, state, and club to distinguish players with the same name and to initialize the imported tournament entry. When the configured provider has a confirmed local player record, the provider service is authoritative when it refreshes ratings. AuroraTMS computes doubles-team ratings using existing tournament rules; no team-rating column is needed.

Example:

```csv
"LastName","FirstName","State","ClubName","Ratings Seed / Elig","Events"
"Gonzalez Seguel","Felipe","KY","Lexington Table Tennis Club","2067 / 2067","Under 1800 RR; KY State Championship Singles; KY State Championship Doubles (Utku Gulbulak)"
"Gulbulak","Utku","KY","Lexington TTC","1871 / 1871","Under 1200 RR; KY State Championship Singles; KY State Championship Doubles (Felipe Gonzalez Seguel)"
```

Later imports must use the same header names and meanings. A missing required header or unrecognized schema is rejected with a link to this format; there is no mapping UI, AI header matching, or saved mapping. Each CSV row represents one player and `Events` is parsed into that player's event entries. The two example rows each contain a singles entry and a doubles entry with reciprocal partner names. Because there is no external registration ID column, match repeat imports to existing tournament entries through resolved AuroraTMS profiles; use name/state/club/ratings to resolve profile candidates and flag ambiguous duplicates.

## Reuse the Omnipong reconciliation core

`extractPlayerEntriesDetails` already returns maps with the fields required by the existing entry/event reconciliation: `playerName`, `state`, `clubName`, `ratings`, `events`, and optional `doublesPartnerNames`. The CSV adapter should produce that same map structure. Refactor the common part of `importEntriesInternal` to accept the parsed list; retain the current HTML flow as an adapter that extracts the list first.

Parse each semicolon-delimited event token into an event name and, for doubles tokens, its parenthesized partner name. Normalize that information into the existing `events` list and `doublesPartnerNames` representation expected by the reconciliation helpers.

Reuse the common stages that identify/map events, add/update tournament entries, drop absent players, add/remove each player's event entries, update counts, and rebuild doubles pairs. Every CSV upload is a complete snapshot of the organizer's current registrations. Keep source parsing, profile resolution, selected-provider identity resolution, and club mapping source-aware.

Do not reuse Omnipong's `getOrCreatePlayerAccounts` unchanged: it performs USATT record and membership lookup/creation. CSV import must use the source-neutral identity model and the selected provider's account/identity rules. Preserve existing USATT temporary-membership behavior when USATT is selected; do not invent permanent provider IDs. For an RC-only tournament, do not create an RC ID or synthetic USATT membership merely to satisfy CSV import. Resolve players by confirmed profile/provider identity where available; use name, state, club, and seed/eligibility ratings to identify candidates and flag ambiguity.

Follow Omnipong's profile-update policy for CSV imports: update a matched profile's state from a nonblank `State` value and update its canonical club affiliation from `ClubName` after resolving the name to an AuroraTMS club and storing the club FK in `UserProfileExt`. A blank state or club name must not clear existing profile data. For newly provisioned profiles, use the imported state and resolved club. Do not update an existing profile's first/last name or email from the source roster; email for missing profiles is supplied through the separate email-enrichment step. Ratings update tournament entry seed/eligibility values, and `Events` updates tournament event entries, not profile fields.

`getTournamentEventsMap` currently creates unknown events using defaults. The CSV path must validate every `Events` value against the tournament's configured event names before reconciliation and reject unmatched names. Do not alias names or create events during CSV import. The organizer must correct the file or configure the event in AuroraTMS before retrying. Do not use Omnipong's club creation helper for imported external clubs; resolve clubs using the shared canonical club mapping rules in the root README. RC club imports use RC club IDs/names as described in the provider-operations spec.

Populate the existing import map's `ratings` value from the required CSV `Ratings Seed / Elig` field. Use the configured provider's confirmed local record to validate or refresh those values where available. The selected provider's as-of-rating lookup determines eligibility for the specified date. For RC, use `ratingscentralratinghistory`; when no qualifying history row exists, the provider returns `0` rather than the CSV eligibility value, current seed, or USATT rating. RC's documented API has no historical ratings lookup, so local history begins with nightly imports.

## Missing profile/email step

1. Parse the source roster and run a provider-aware check for players without AuroraTMS/Okta profiles. Match supplied provider IDs against the selected provider's identity mapping and use verified alternatives to suggest profile matches.
2. Export those players to the separate email-enrichment CSV format: `LastName, FirstName, State, Ratings Seed / Elig, Email`. This is a distinct file from the source roster; the organizer supplies the email column there.
3. The organizer downloads this list, fills/confirms real email addresses, and uploads the updated email file in the wizard.
4. If profiles are missing, keep **Start Import** disabled until the email file is uploaded and validated. Then provision missing profiles with the established default-password behavior.
5. Provider-aware provisioning follows the selected system's account/identity rules. Route any profile/provider identity association through the server-side identity service, which checks that the provider ID is not already linked to another profile and returns a conflict without changing existing mappings. For USATT, preserve the existing temporary-membership workflow. For RC, create an identity only for a confirmed existing RC player; a participant confirmed as new to RC has no permanent RC ID yet. An RC-only profile must not receive a synthetic USATT membership merely to satisfy CSV import.
6. Resolve ambiguous profile or RC matches before import. Do not attach an import to an arbitrary existing profile.

## Full-roster reconciliation

- Treat every uploaded CSV as the complete current roster; there is no incremental-import mode or mode selector.
- Players and event entries absent from the CSV are proposed for removal, matching Omnipong's current synchronization behavior. Show all affected players and events and require confirmation before applying deletions.
- Preserve AuroraTMS-managed state such as draws, scores, check-in, and notes. Reject or flag updates that conflict with played matches.
- Show preview counts for additions, updates, unchanged rows, removals, profile/identity resolutions, duplicates, and validation errors. Never silently skip invalid rows.
- Record import batch, filename, organizer, schema version, timestamp, and outcome. Payments remain external; optionally import status/reference only, never card or bank data.

## Acceptance scenarios

- Given a tournament configured for any supported rating provider, when the organizer chooses **Import Entries**, then both Omnipong and CSV source paths are available.
- Given a CSV with the documented headers, when uploaded, then AuroraTMS parses it without requiring column mapping.
- Given an organizer uses PHP or another tool to produce a CSV following the documented format, when uploaded, then it imports without requiring source-specific integration code in AuroraTMS.
- Given a player enters multiple events, when the CSV has one row for that player with a semicolon-separated `Events` field, then the importer creates the corresponding event entries while retaining one tournament entry for that player.
- Given a doubles event, when each player's `Events` field names the same doubles event with the other player's first and last name in parentheses, then the importer creates the correct doubles pairing.
- Given a CSV contains ratings that disagree with the configured provider, when imported, then the provider's ratings are used for seed and eligibility values.
- Given a CSV with a missing required header or incompatible schema, when uploaded, then the import is rejected with instructions for the required format.
- Given a missing AuroraTMS profile, when the roster check completes, then that player appears in the email-enrichment CSV; import cannot start until the completed email file is uploaded and validated.
- Given an imported player with a confirmed profile and identity only in the selected non-USATT provider, when entries are applied, then tournament/event entries use the profile ID without requiring a USATT membership.
- Given a CSV omits an existing player or event entry, when previewed, then each removal is shown and requires confirmation before applying the full-roster reconciliation.
- Given an event name does not exactly match a configured AuroraTMS event name, when previewed, then the import is blocked and identifies the unmatched value; the organizer must correct the CSV or configure the event before retrying.

## Open questions


