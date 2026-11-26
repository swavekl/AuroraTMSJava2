# Ratings Central Profile and Onboarding

## Goal

Let players use AuroraTMS with a Ratings Central identity even when they have no USATT membership. Show and manage the linked RC identity on the profile screen, and use local RC player data to help fill a profile during onboarding.

## Current behavior

- The profile editor displays USATT membership ID, expiration date, current rating, and membership tier. A Change Membership Id action opens a USATT player search/selection dialog.
- The onboarding start screen checks USATT membership-mapping availability before proceeding with a selected record. By contrast, the profile screen's Change Membership Id selector has no client-side availability check or role gate; `canChangeMembershipId` currently controls rating editability and account unlock, and the current link service may remove an existing mapping when the ID is claimed. The planned RC ID selector follows the same no-role-gate button policy, but its server-side uniqueness check must reject a claimed RC ID rather than copy the current USATT reassignment behavior.
- The profile form requires a USATT rating field and a club name in addition to the profile's personal, contact, and address fields.
- The Okta profile-completeness check is based on personal, contact, and address fields and does not require a rating identity. However, the profile editor's USATT rating control is currently required by form validation.
- Saving a profile always updates Okta fields, but `UserProfileController.update` only saves `UserProfileExt` when a USATT membership ID is present. Profile retrieval also reads USATT data by membership ID.
- Onboarding searches `UsattPlayerRecord` by first and last name. If initialization proceeds without a matching USATT record, the profile edit flow creates a USATT membership record.

Relevant existing areas include `client/src/app/profile/profile-edit`, `profile-edit-start`, `usatt-record-search`, `UserProfileController`, and the source-neutral rating identity mapping described in [Tournament Rating Provider](../tournament-rating-provider/SPEC.md).

## Profile screen

- Keep the existing USATT Information section and its behavior for players linked to USATT.
- Add a Ratings Central Information section with the linked RC player ID and the current rating read from `RatingsCentralPlayerRecord`. Show the rating as read-only provider data, not a value that can be edited in the profile form. When no RC identity is linked, show that state clearly.
- Add a Change Ratings Central ID action that opens a local RC player search/selection dialog, analogous to Change Membership Id. Search and display enough RC record fields to select the correct player, including name, RC ID, current rating, state, and primary club where available.
- Selecting an RC player links that permanent RC ID to the signed-in AuroraTMS profile through the source-neutral identity mapping. Apply the existing uniqueness rules: one RC identity per profile and one profile per RC ID. A conflict must explain that the identity is already linked and must not silently move it.
- If the profile already has an RC identity and a different ID is selected, replace the old RC mapping with the new one as one identity update. The profile must never have two RC identities, and the old mapping must not remain attached to the profile after the change succeeds. A failed update leaves the old mapping intact.
- If a profile has both USATT and RC identities, display both provider sections. Changing one identity must not change or remove the other.
- Display RC current rating from the most recently imported `RatingsCentralPlayerRecord`; refresh does not write the RC rating into a user-editable profile field.

## Save and profile completeness

- Allow a profile to save and become complete without a USATT membership ID or USATT rating. A linked RC identity is supported but is not required to save the profile; new players may have no provider identity yet.
- Keep required personal, contact, address, birth date, gender, and other non-provider profile validation in place. Make USATT membership, membership dates/tier, and USATT rating optional when no USATT identity is linked. Do not treat an absent USATT rating as a form error for an RC-only or not-yet-linked profile.
- Save profile fields, the canonical local club FK, and changes to provider identity mappings through their appropriate services. A profile save without a USATT identity must still persist the profile's club association.
- Keep RC IDs in the source-neutral identity mapping and RC rating data in `RatingsCentralPlayerRecord`; never serialize an RC ID through the legacy `UserProfile.membershipId`/`UserProfileExt.membershipId` field.
- Make profile read/update paths handle a missing USATT identity safely; do not query USATT player data with a null membership ID. Load RC information through the linked RC identity and `RatingsCentralPlayerRecord`.
- Remove the onboarding behavior that automatically creates a USATT membership solely because no USATT record was found. Preserve creation/linking of USATT records when the user explicitly follows the USATT registration path. RC onboarding must never fabricate a USATT membership.
- Carry an explicit onboarding identity path (`USATT`, `RATINGS_CENTRAL`, or no provider identity) from player discovery into profile editing. Only the USATT path may call the existing USATT record creation/linking operation; the RC and no-identity paths must bypass it.
- If no USATT or RC record is found, let the player choose between continuing without a rating identity and following the existing USATT membership flow. Keep the JustGo guidance for players who intend to join USATT.
- RC-only profile persistence depends on the provider-neutral migration: after all USATT consumers are migrated, allow `UserProfileExt.membershipId` to be nullable, or move the canonical club association to a source-neutral profile extension that can exist without a USATT identity. Do not try to persist `null` into the current non-null membership column. Keep this feature's RC-only save flow sequenced after the required schema and consumer migration.

## Onboarding player discovery

- Preserve the existing USATT-first discovery behavior: search local `UsattPlayerRecord` data by the onboarding player's first and last name.
- When no USATT record is found, search local `RatingsCentralPlayerRecord` data by first and last name. Show matching RC candidates with name, RC ID, current rating, state, and primary club when available. This is a local database lookup; do not make a per-player request to Ratings Central.
- Let the player confirm the matching RC record or search/select another RC record by name or RC ID, similar to the existing USATT selection dialog. Use candidate details to distinguish duplicate names; do not auto-link an ambiguous result.
- When a candidate is selected, use RC record fields available in the local snapshot to prefill corresponding profile values, such as first/last name, state/province, city, country, and canonical club when the club crosswalk resolves it. Normalize RC country values to AuroraTMS country codes. Do not overwrite user-entered email, phone, mailing address, or birth date with RC data; RC does not provide these profile fields.
- If no USATT or RC record is found, allow the player to continue with a profile that has no provider identity. The profile may be linked to an RC ID later from the profile screen or when a permanent RC ID becomes available.
- Carry the chosen identity path into profile editing: a selected USATT record, a selected RC record, or no identity. If no record is found, offer both continuing without an identity and the existing USATT/JustGo path. A blank USATT ID must not implicitly select USATT record creation.
- Keep the existing USATT path available when no local USATT record is found, including its JustGo guidance and any explicit USATT record-creation/linking step. The no-identity choice must not be interpreted as that USATT path.
- If a name search returns multiple candidates, require explicit selection. Before linking, check through the server-side identity service that the chosen RC ID is not mapped to another profile. If it is already claimed, show a clear conflict message and leave the existing mapping unchanged; do not reassign it or imply an RC account-recovery flow.

## Authorization and privacy

- Keep the Change Ratings Central ID button enabled whenever the profile editor is available, regardless of `canChangeMembershipId`, matching the current Change Membership Id button. Use the same authenticated profile access model as the existing profile and USATT identity endpoints; do not add a Tournament Directors/Admin-only role gate for changing an RC ID.
- Route RC identity changes through the provider-neutral server identity service defined in [Tournament Rating Provider](../tournament-rating-provider/SPEC.md). It must check that the RC ID is not mapped to another profile and that the profile has no conflicting RC mapping. Reject rather than reassign a claimed RC ID, even though the legacy USATT link service currently has reassignment behavior. Database uniqueness remains the final concurrency guard. A conflict must not leave profile fields updated while the identity change is rejected; keep the previous RC mapping.
- Only expose the RC player fields needed to identify a candidate and display the profile's own rating. Do not return unrelated RC records or contact information.
- Batch-load provider identities and player records for profile/list views where multiple profiles are displayed.

## Acceptance scenarios

- Given a profile with an RC identity and no USATT membership, when the player opens the profile, then the profile shows the RC ID and current RC rating without a USATT lookup error.
- Given an RC-only or not-yet-linked player with valid required profile fields, when the profile is saved after the provider-neutral persistence migration, then the save succeeds without a USATT ID/rating and persists the canonical club association.
- Given no USATT name match during onboarding but one unambiguous RC name match, when candidate discovery completes, then the RC record is shown and can be selected to prefill available profile fields and link the RC identity.
- Given multiple RC players with the same name, when onboarding searches, then all candidates are presented with distinguishing RC data and none is linked automatically.
- Given a player selects an RC ID already mapped to another profile, when the link is saved, then the mapping is rejected with a clear conflict and neither profile's identity is silently changed.
- Given a player changes the RC ID on the profile screen, when the new ID passes uniqueness checks, then the RC identity is updated while the USATT identity and canonical club affiliation remain intact.
- Given a user without a Tournament Directors or Admins role can access their profile, when the profile editor is displayed, then the Change Ratings Central ID button remains enabled regardless of `canChangeMembershipId`.
- Given a profile already linked to an RC ID selects a replacement ID, when the update succeeds, then the old mapping is removed/replaced and only the new RC ID remains linked to that profile.
- Given onboarding finds no USATT or RC record, when the player continues with valid profile information, then no synthetic USATT or RC identity is created.
- Given onboarding finds no USATT or RC record and the player chooses the USATT path, when the existing USATT flow creates or links a USATT record, then that USATT behavior is preserved and no RC identity is fabricated.
- Given an existing USATT player follows the current onboarding flow, when the profile is saved, then the existing USATT link and profile behavior are preserved.

## Open questions

- Should RC sex be used to prefill profile gender? Other RC fields copied during candidate selection are limited to name, state/province, city/country, and resolved club; contact details and birth date remain user-provided.
