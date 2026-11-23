# Account Email Change Request: Implementation Plan

## Purpose

Turn the [Account Email Change Request SDD](account-email-change-request-sdd.md) into ordered implementation increments for a public email-change request, account matching, and administrator-led recovery.

## Implementation boundaries

- The sign-in screen links to a public request form using the wording **Update your account email** and **UPDATE**.
- Build a new, separate request page modeled on the Create Account page's first name, last name, and email field presentation, then add phone number below email. Do not modify the existing Create Account page or registration flow. The request page has no password or account-creation fields.
- The server owns account matching and request persistence. Trim only outside whitespace from first and last names, preserve their spelling/internal spacing/punctuation, compare names without regard to letter case, and match them with the normalized phone together; never trust a client-supplied profile ID.
- Exactly one match stores the profile ID on the request. Zero or multiple matches leave it unset and require the administrator to find and associate the correct account from the authenticated review page.
- A request does not change an account by itself. The administrator conducts phone verification and authorizes the change.
- The request record stores the uniquely matched Okta profile ID. The administrator email contains one **Review Request** link with only a non-guessable request ID. After authentication, a review page shows the request and account summary with **Approve** and **Reject** actions; the server retrieves the stored profile ID.
- The administrator must call the phone number on the stored profile before approving. Email-link GET requests never change data; approval/rejection require authenticated POST actions.
- Public responses do not reveal whether an account matched.

## Phase 1 — Confirm integration points and request lifecycle

1. Confirm how the current profile service retrieves users and which persisted profile fields hold first name, last name, and phone. Define the exact phone normalization and country-code handling against the stored data.
2. Confirm the current identity-provider operation for updating the primary email/login and how partial failure can be retried safely.
3. Confirm the configured administrator notification address and existing `EmailService`/Thymeleaf email conventions.
4. Define request lifecycle transitions and how the single administrator records approval/rejection/completion. Confirm the application admin authorization and return-to-review login behavior for the notification's request link.
5. Use the specified per-account limit of two accepted requests in a rolling 24-hour period. Do not add IP-based rate limiting or require changes to the load balancer for this feature. Select request retention using existing application patterns.

**Completion gate:** the lookup fields, matching rules, email delivery path, identity-provider update behavior, and minimal admin decision-recording mechanism are known before implementation begins.

## Phase 2 — Server request, persistence, and secure account matching

1. Add a request entity/table and repository for submitted names, callback phone, proposed email, matched Okta profile ID when unique, status, timestamps, and review outcome. Do not store credentials.
2. Add a service that validates input, trims only outside whitespace from names, normalizes phone numbers and email addresses, rate-limits submissions, creates pending requests, and performs server-side account lookup using first name + last name + normalized phone as a combined match.
3. For an exactly matched account, atomically enforce at most two accepted requests in any rolling 24-hour period: the initial request and one changed-email replacement. Tie the limit to the located profile ID so changing the submitted email cannot bypass it. An identical retry for the same profile and normalized proposed email is idempotent and does not consume a slot or send another notification. A changed email uses the second slot and triggers an updated admin notification. Allow a new request when an earlier accepted request has aged out of the rolling window.
4. Return a match classification and profile ID only to the trusted notification-building path. Treat zero and multiple matches separately; never select an arbitrary account.
5. Add a public request endpoint that persists the request and returns the same generic success response for matching and non-matching submissions, including submissions at the per-account cap.
6. Restrict status/review operations to the administrator role. Record who made each decision and when; ensure retries are idempotent.
7. Ensure all input is validated, safely escaped when rendered, and excluded from unnecessary logs.

**Completion gate:** requests are persisted, lookup is deterministic and server-side, the two-per-account rolling 24-hour cap is enforced, identical retries do not create duplicate notifications, public responses reveal no match or cap result, and admin-only review state is auditable.

## Phase 3 — Administrator notification and routing links

1. Add an administrator email template using existing mail infrastructure. For one exact match, use the specified **Account email change request — exact match found** wording and include requester name, phone, current email from the matched profile, requested new email, call-before-approval instruction, and **Review Request** button. For multiple exact matches, state that multiple candidates need review; for no exact match, state that same-name candidates may be listed. Include the submitted details in both cases, but do not label a candidate email as the current email.
2. Include one **Review Request** button/link to the authenticated request review page for every request. Its URL contains only a non-guessable account email change request ID; never include the Okta profile ID or proposed email. The server loads the stored profile ID after authorization.
3. Build links from the configured public application base URL, not a hard-coded host. Do not include credentials or verification tokens in the admin message.
4. Make notification failure recoverable and visible to the administrator/operations; do not claim successful submission when persistence itself failed.
5. For zero/multiple matches, show same-first-and-last-name candidates on the admin-only review page. Search results show a concise candidate list with first name, last name, current email/login, stored phone, and city/state; do not show birthdate, full address, or rating across all candidates. If no same-name candidates exist, provide a search control and **Manage Users** fallback.
6. Let the administrator select one candidate and explicitly associate it with the request. Show one selected-account summary with its date of birth and other details needed for the call, then one set of Approve/Reject actions for the request. Show the date of birth in the account summary for an exact match as well. Do not show decision buttons beside each candidate. Validate and save the association server-side before enabling a decision.
7. Require verification of the selected account's stored phone before approval; if it cannot be verified, leave the request pending or reject it. Keep all match results in admin email/review only; the public requester always gets a generic response.

**Completion gate:** each notification contains the authenticated review link; requests with no unique match can be manually associated using minimal candidate details. Link navigation cannot mutate state until the administrator is signed in and explicitly confirms.

## Phase 4 — Client entry point and request form

1. Add **Update your account email** with an **UPDATE** action directly below **Forgot password? RESET** in the sign-in screen.
2. Add a public route and page explaining the purpose of the request.
3. Create a new component/template for the request page, modeled on the Create Account page's first name, last name, and email field styling/validation patterns. Label email as the new address and place required phone number directly below it. Omit password and account-creation controls; leave the existing registration component and template unchanged.
4. Add client-side required/format validation and prevent duplicate submissions while the request is in flight; keep all validation authoritative on the server.
5. Configure `account.email-change.admin-phone` as `630-251-8860` in every `application*.yml` file (default, dev, prod, and test), and pass it to the confirmation page as a response property. After the request is saved and the notification is accepted for delivery, show: “Your request has been sent. I’ll review the information you provided and contact you to verify the request before changing your account email. Need help sooner? If it’s before 10:00 p.m. Central Time, you can call me at [administrator phone number]. If it’s later, I’ll follow up the next day using the phone number you provided.” Keep the value environment-configurable; do not reveal whether an account matched.
6. Handle submission and notification failures with a clear retryable message that does not expose internal match data; do not show the success/phone contact message unless the request is saved and notification submission succeeds.
7. Use Angular Material controls and Angular Flex Layout attributes consistent with existing pages. Make the request and confirmation views responsive on mobile and desktop, with stacked controls and a tap-to-call administrator number on narrow screens.

**Completion gate:** an unauthenticated user can submit a request from the sign-in screen and receives the same confirmation regardless of match outcome.

## Phase 5 — Phone review, approval, and account update

1. Add an administrator-only request review page showing the request and matched account summary with Approve/Reject confirmation actions. Require sign-in and redirect back to the request after login.
2. Include only the non-guessable change request ID in the email's **Review Request** link; never expose the Okta profile ID in the link. Keep review-link GET requests read-only to avoid email link scanners triggering decisions. Require an authenticated POST and explicit confirmation for approval or rejection.
3. Before approval, require the administrator to confirm that they called the phone number stored on the matched profile and verified the request.
4. On approval, load the request by ID and use its server-stored profile ID to update the Okta primary email/login to the proposed address; do not accept a target profile ID from the browser.
5. On successful update, record the actor, timestamp, old/new email, and approved status, then redirect to `/ui/userprofile/edit/{profileId}` so the administrator can confirm the update.
6. If there was no unique match, require the administrator to associate the correct profile manually before approval. A rejection records the decision, removes the request from the pending view, retains the row for audit, and leaves the account unchanged.
7. Make retries safe across identity-provider failures. Do not mark a request approved if the update fails; do not permit repeated decisions to apply duplicate changes.
8. After a successful change, email only the new address a confirmation and tell the user to click **RESET** beside **Forgot password?** on the sign-in page if they also forgot their password. Apply session invalidation/re-authentication behavior supported by the identity provider.
9. Do not send a rejection notice to the unverified proposed email or a change notice to the old email. Show the rejection outcome in the administrator review page so the administrator can explain it during phone contact.

**Completion gate:** the account email changes only after the administrator authenticates, completes phone verification, and explicitly approves; success redirects to the updated profile.

## Phase 6 — Verification and rollout

1. Verify matching for exactly one, zero, and multiple results, including case-insensitive comparisons that preserve internal name spacing and punctuation, plus phone normalization behavior.
2. Verify the admin review page handles unique, zero, and multiple matches correctly, including manual selection and the Manage Users fallback, and confirm that public responses remain generic.
3. Verify unauthenticated request submission, input validation, duplicate-submit behavior, the two-request rolling 24-hour account cap, changed-email replacement notification, and admin authorization.
4. Verify notification failures, email-link scanner-safe read-only navigation, admin login/return flow, identity-provider update failure/retry, and request status audit history.
5. Confirm production links use the configured HTTPS host and administrator notifications reach the configured mailbox.
6. Deploy persistence before enabling the form; monitor request volume, notification delivery, matching ambiguity, and update failures.

**Completion gate:** the recovery flow works end-to-end in a non-production environment, is safe to retry, and does not disclose account existence to unauthenticated users.

## Dependencies and sequencing

- Complete Phase 1 before fixing data matching and identity-provider assumptions.
- Complete Phase 2 before composing notification links, because links depend on trusted match results and stable request state.
- Phase 3 and Phase 4 can proceed in parallel after the request API contract is agreed.
- Complete Phase 5 after request persistence and administrator review are available.
- Complete Phase 6 after server and client flows are integrated.

## Key implementation areas

- `client/src/app/user/sign-in/sign-in.component.html`
- `client/src/app/user/register/register.component.html` (read-only field presentation reference; do not modify)
- `client/src/app/app-routing.module.ts` and the appropriate user routing module
- `client/src/app/user/` (new request page/service)
- `server/src/main/java/com/auroratms/users/` (request endpoint and workflow)
- `server/src/main/java/com/auroratms/profile/UserProfileService.java` (profile lookup and identity-provider integration)
- Existing `EmailService` and Thymeleaf mail templates
- Database migration/change-log location used by the server

## Open implementation checks

- Confirm that phone exists and is consistently populated on account profiles. Decide whether to support international numbers and how a missing country code is handled.
- Confirm whether the current profile edit route exposes all needed account details and remains administrator-protected.
- Define the admin review page and email button behavior; ensure approval/rejection uses authenticated POST actions and an explicit phone-verification confirmation.
- Confirm identity-provider email update semantics, uniqueness conflicts, session behavior, and rollback/retry strategy.
- The per-account limit is two accepted requests per uniquely matched account per rolling 24 hours. This feature does not use IP-based rate limiting and does not require load balancer configuration; select request retention based on existing infrastructure.
