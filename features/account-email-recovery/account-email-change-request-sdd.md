# Account Email Change Request: Spec Driven Development

## Status

Proposed.

## Problem

Some users rarely sign in and lose access to the email address they use as their account ID. The existing password reset flow depends on that email address, so these users cannot recover their account. Support currently discovers some of these problems by searching application logs.

Provide a public self-service request page reachable from the sign-in screen. The page collects enough information for the administrator to locate the account and contact the requester by phone. The administrator reviews the request and, after phone verification, changes the account email address. The request should arrive as an email notification so support does not depend on log searches.

## Goals

- Add an **Update your account email — UPDATE** action beneath the existing **Forgot password? RESET** action on the sign-in screen.
- Collect first name, last name, a callback phone number, and the new email address.
- Notify the application administrator of each request by email.
- Let the administrator approve or reject the request from an authenticated review page linked in the notification email.
- Keep the process usable without SMS services or a second support person.

## Out of scope

- Automatically changing an account email based only on submitted personal information.
- Password reset or recovery of an account when the requester cannot establish ownership.
- SMS/voice call automation, paid messaging services, or automated identity-proofing services.
- Changing the account's first name, last name, phone number, or other profile data as part of this request.
- Changing the existing forgot-password flow.

## User experience

### Sign-in screen

Keep the existing **Forgot password? RESET** link and add a second centered line immediately below it:

> Update your account email  UPDATE

The **UPDATE** action opens a public route for submitting an email change request. It must be available without signing in.

### Request form

Create a new, separate account email change request page, using the existing **Create Account** page as a visual and field-layout reference. Do not change or repurpose the existing registration page or its flow. On the new page, provide first name, last name, and email fields styled and laid out like their Create Account counterparts. Label the email field **New Email** (or otherwise make clear it is the replacement address). Add a required **Phone Number** field immediately below the email field; this is the number where the administrator can reach the requester. Collect:

- First name (required)
- Last name (required)
- New email address (required)
- Phone number (required, directly below the email field)

Use Angular Material form fields, buttons, and message components, plus the Angular Flex Layout attributes used by existing pages. Make both the request form and its confirmation view responsive for phones and desktop screens. Keep the form centered with a readable maximum width on desktop, use the available viewport width on mobile with comfortable side padding, and stack fields/actions vertically on narrow screens. The phone number in the confirmation should be a tap-to-call link on mobile.

Show field validation and prevent duplicate submission while the request is being sent. After the request is successfully saved and the administrator notification is accepted for delivery, show this confirmation:

> **Your request has been sent.** I’ll review the information you provided and contact you to verify the request before changing your account email.
>
> **Need help sooner?** If it’s before 10:00 p.m. Central Time, you can call me at **[administrator phone number]**. If it’s later, I’ll follow up the next day using the phone number you provided.

Render `[administrator phone number]` from the `account.email-change.admin-phone` application setting, configured as `630-251-8860` in every `application*.yml` file (default, dev, prod, and test) and passed into the confirmation page as a response property. Do not hard-code the number in the page template or client component. Do not reveal whether the submitted name, phone, or email matched an account. If notification delivery fails, show the existing retryable failure state rather than this success confirmation.

### Administrator notification and review

Send an email to the configured application-administrator address. Use this wording when exactly one account matches:

> **Account email change request — exact match found**
>
> **[First name] [Last name]** requested changing the account's primary email.
>
> Phone number: **[phone]**  
> Current email: **[old email]**  
> Requested new email: **[new email]**
>
> Please review the request and call the phone number on the account before approving or rejecting it.
>
> **Review Request**

Include the current email from the uniquely matched profile only when exactly one account matched. For multiple exact matches, say **Multiple exact matches found. Please review the candidate accounts.** For no exact match, say **No exact match found. Same-name accounts may be listed for manual review.** In both cases include the submitted name, phone, requested new email, request time, and **Review Request** button, but do not label any candidate email as the current email. The link contains only the non-guessable request ID; do not include the Okta profile ID or candidate account identifiers. Do not put credentials, reset links, or session tokens in the notification. Match information is for the administrator only and must never be returned to the public requester.

The request is not proof of account ownership. The administrator must review the matched account and call the phone number already stored on that account before making the change. The submitted phone number must match the account's stored phone for an automatic account match. Do not approve solely because the requester knows their name, date of birth, address, membership number, or other static personal information.

The email's **Review Request** link must contain only the account email change request ID; it must not contain an Okta profile ID, proposed email, or other account data. Use a non-guessable request identifier. The link opens an administrator-only review page. Opening the link (HTTP GET) must never change the account or request state, because email security scanners may follow links automatically. If the administrator is not signed in, require sign-in and return them to the request review page. After authorization, show the request and, if uniquely matched, the associated account summary with **Approve** and **Reject** actions. Require explicit confirmation and submit each decision using an authenticated state-changing request (POST). For a uniquely matched request, the server loads the profile ID stored with the request; do not accept a profile ID supplied by the email link or browser as authority.

If no account or multiple accounts matched automatically, the review page must show the match result and list existing users with the same first and last name as candidates. If there are no same-name candidates, provide admin-only account search and a **Manage Users** link as a fallback. Let the administrator select one candidate. The list should show only identifying fields useful for distinguishing users, such as first name, last name, current email/login, stored phone, and city/state; do not show date of birth, full address, or USATT rating across all candidates. Do not put Approve/Reject buttons beside each result. After the administrator selects a candidate, show one selected-account summary with the account's date of birth as an additional detail for the phone verification call, then show a single **Approve** and **Reject** action for that selected request/account. For an automatically matched request, show the same date of birth in its account summary. The server must validate the selected profile and persist its association with the request before allowing a decision. The administrator must call the phone number already stored on the selected account before approval; if that contact cannot be verified, do not approve through this flow. Personal details such as date of birth, address, or rating may help distinguish a record during the call but are not proof of ownership by themselves.

On confirmed approval after the administrator has called and verified the account's stored phone number, update the matched Okta account's email and sign-in login to the proposed address, persist the request outcome, and redirect the administrator to `/ui/userprofile/edit/{profileId}`. The profile screen must show the updated address so the administrator can verify the result. Handle update failure without marking the request approved; allow a safe retry. A successful rejection records the rejected status and must not change the account. Rejected requests disappear from the pending-request view but remain stored for the configured audit-retention period; do not hard-delete them as the result of clicking **Reject**.

Record the request and its outcome (pending, approved, rejected), timestamps, and administrator action. Avoid writing unnecessary personal data to ordinary application logs. Do not expose this review information publicly.

## Approval and email-change flow

1. Validate and normalize the fields, enforce the per-account request limit, and create a pending request. Store the submitted information only as long as needed for review and audit. For an account uniquely located by the combined first-name, last-name, and phone match, accept at most two requests in any rolling 24-hour period: the initial request and one replacement if the requester changes the proposed email. A request with the same matched account and same normalized proposed email is an idempotent duplicate: do not create another request, consume another account request slot, or send another admin notification. A changed proposed email may use the second account request slot and must notify the administrator of the replacement. After an account's earlier request ages out of the rolling 24-hour window, a new request may be accepted.
2. Before sending the administrator notification, search existing accounts using the submitted first name, last name, and phone number together. Trim only leading and trailing whitespace from first and last names; preserve their spelling, internal spacing, and punctuation. Compare names case-insensitively without rewriting the stored submission. Normalize phone numbers to a consistent digits-only form (including a documented country-code rule) before comparison. Require all three fields to match the same account; do not search on name alone.
3. If exactly one account matches, store its profile ID with the request. If no account or multiple accounts match, leave the profile ID unset and flag the request for manual account association on the admin review page. Do not choose an arbitrary account or expose match results to the public requester.
4. Send the administrator notification. If notification delivery fails, retain the request in a recoverable state and surface the failure to operations; do not silently report a successful request if it was not persisted.
5. The administrator follows the **Review Request** link, signs in if needed, sees whether the server found one match, multiple exact matches, or no exact match, and reviews the account summary or same-name candidate list. The administrator calls the phone number on the selected account's stored profile, associates a manually selected account if needed, then explicitly selects **Approve** or **Reject**. The link itself does not make any state change.
6. The server loads the request by request ID, verifies that it is pending and uniquely associated with the stored profile ID, then updates the account email and sign-in login to the proposed address.
7. On successful update, persist the approved outcome and redirect to `/ui/userprofile/edit/{profileId}`. The administrator visually confirms the new email on the profile. Do not mark the request approved if the identity-provider update fails; preserve a safe retry path.
8. The administrator can confirm rejection from the same authenticated review page. Record rejected status and remove the request from the pending view without hard-deleting the row. Do not change the account.
9. After the account email update succeeds, send a confirmation to the new email address. Use wording such as:

   > **Your TTAurora account email was changed**
   >
   > Your account's primary email is now **[new email]**. If you also forgot your password, go to the sign-in page and click **RESET** next to **Forgot password?** to start the password reset procedure.
   >
   > If you did not request this change, contact the TTAurora administrator at **[administrator phone number]**.

   Render the administrator phone from the `account.email-change.admin-phone` setting. Send the completion confirmation only to the new address; do not notify the old address. Invalidate existing sessions as appropriate for identity-provider behavior and require the user to sign in with the new email.
10. Do not send a rejection notice to the proposed new email, since it has not been verified and may belong to someone else. Record the rejection and show the outcome in the administrator review page so the administrator can communicate the decision during phone contact.
11. If the request is expired or already handled, show its current status and do not apply another change.

## Privacy and abuse controls

- Use a generic public response for all validly submitted requests, regardless of whether an account was found.
- Apply input validation; reject malformed email and phone values and cap field lengths. Enforce no more than two accepted requests in a rolling 24-hour period for exactly one matched account. This feature does not use IP-based rate limiting.
- Protect the public form against automated abuse using existing application mechanisms where available.
- Send notifications only to a server-configured administrator address; never accept a notification destination from the requester.
- Escape all submitted values in administrator email templates and review screens.
- Limit access to pending requests to the administrator role.
- Retain only the minimum request details needed for review and an appropriate audit period; do not retain rejected requests indefinitely.

## Acceptance criteria

1. The sign-in page displays **Update your account email** with an **UPDATE** action directly below **Forgot password? RESET**.
2. The action opens a new, separate public request page modeled on the Create Account page's first name, last name, and email fields, with a required phone number field directly below the new email field. The existing Create Account page and registration flow are unchanged. The request page does not show password or account-creation fields.
3. A valid request is persisted and triggers an email to the configured administrator with the submitted details and review context.
4. Before the notification is sent, the server searches for accounts by the combined first name, last name, and normalized phone number.
5. Exactly one match stores its profile ID with the request. Zero or multiple exact matches leave the profile ID unset and flag the request for manual association.
6. The administrator email reports whether the server found exactly one match, multiple exact matches, or no exact match. When exactly one match is found, it includes that profile's current email alongside the requested new email. For no exact match, it notes that same-name accounts may be listed for manual review; for multiple matches, it says candidates need review without labeling any candidate's email as the current email. It never exposes match results to the requester.
7. For no or multiple matches, an administrator can select and associate one same-name account from the authenticated review page. Candidate results show minimal identifying fields, offer a Manage Users fallback when there are no same-name candidates, and do not have per-row approval controls; Approve/Reject appears once for the selected account.
8. The public confirmation does not disclose whether an account matched the request.
9. After successful request and notification submission, the confirmation offers the administrator's phone number for calls before 10:00 p.m. Central Time and explains that later requests will be followed up the next day using the submitted callback number.
10. A uniquely matched account can have at most two accepted requests in a rolling 24-hour period: the initial request and one changed-email replacement. An identical repeat is idempotent and produces no additional admin notification; an accepted changed-email replacement notifies the administrator.
11. Submitting a request does not itself change an account email or password.
12. An administrator can review the request, record approval/rejection, and perform phone verification before approval.
13. The administrator email includes a **Review Request** link containing only a non-guessable change request ID. It never exposes the Okta profile ID. The link opens an admin-authenticated page; GET requests never change request or account state.
14. Approval requires an explicit authenticated action after phone verification, updates the Okta email and sign-in login, records the outcome, and redirects to the affected profile screen.
15. Rejection records the outcome without changing the account and removes the item from the pending view while retaining it for audit; repeated decisions on a handled request cannot apply another change.
16. After a successful email change, the system sends a confirmation to the new email and explains that users who also forgot their password can use the sign-in page's **RESET** action.
17. Rejection does not send a message to the unverified proposed email.
18. Notification or identity-provider failures leave enough state for safe retry and are visible to the administrator.
19. Request submission is rate-limited, and request data is accessible only to the administrator.
20. The existing password reset flow remains unchanged.
21. The request page and confirmation use Angular Material and Flex Layout consistently with existing pages and adapt to mobile and desktop layouts.

## Implementation notes

- The current sign-in template is `client/src/app/user/sign-in/sign-in.component.html`; it already has the password-reset link to `/ui/resetpasswordstart`.
- The existing Create Account fields are in `client/src/app/user/register/register.component.html`; use that file as a reference when creating the separate request page. Do not modify it for this feature. Implement the request page in new component/template files, with the phone field immediately after email.
- The current profile edit route is `/ui/userprofile/edit/:profileId`; the Manage Users route is `/ui/admin/userlist`.
- Reuse the application's existing mail service and configured administrator notification address rather than adding a new mail provider.
- Configure `account.email-change.admin-phone` as `630-251-8860` in all `application*.yml` files (default, dev, prod, and test), and expose it to the public confirmation page as a response property. Keep the value configurable by environment.
- Before implementation, confirm the current server-side identity-provider API for changing a user's primary email/login and the existing admin authorization pattern. The email update must be coordinated with that provider so the account remains recoverable if an update fails.
- The per-matched-account limit is two accepted requests in a rolling 24-hour period. This feature does not require load balancer changes or IP-based rate limiting.
