# Email Campaign Scheduling: Spec Driven Development

## Status

Proposed.

## Problem

The email sender currently resolves all recipients and sends the entire campaign in one background Java thread. Sending status is held in a controller-local in-memory map, and campaign progress is saved only as the final sent count. A server restart loses the running task and its status. The campaign cannot resume safely because it does not record the recipient list or per-recipient delivery results.

Campaigns have two different needs. Tournament notices are time-sensitive and typically go to fewer than 300 players, so they should be sent immediately. Larger campaigns should be spread across scheduled batches, with progress persisted so they can continue after application restarts.

## Goals

- Offer two campaign sending modes: **Send immediately** and **Send in batches**.
- Preserve immediate sending for time-sensitive tournament notices.
- Schedule larger campaigns in configurable batches using Quartz.
- Persist campaign state and recipient-level progress so sending can resume after a restart or deployment.
- Prevent accidental duplicate delivery when a send attempt or application process fails.
- Expose durable campaign progress and outcomes to the client.
- Keep sending within the configured email account/provider's applicable policies and limits.

## Out of scope

- Changing email providers or automating provider approval.
- Using multiple accounts to bypass a provider's sending limits or enforcement.
- Replacing the existing recipient filters, templates, personalization variables, or unsubscribe handling.
- Guaranteeing exactly-once delivery. SMTP can accept a message while the application loses the acknowledgement; this ambiguity must be represented and handled as safely as possible.
- Redesigning campaign composition or recipient consent management.

## Current implementation

`EmailSenderController.sendCampaign` starts a raw Java thread and keeps the send status in a static in-memory map. `EmailSenderService.sendCampaign` resolves recipients from the campaign filters, saves the campaign, calls the SMTP loop, then saves the final sent count. The SMTP loop sends one recipient at a time and sleeps five seconds after each successful send. It increments only in-memory sent/error totals; there is no durable recipient status or resume cursor.

`EmailCampaign` is a transport model mapped to `EmailCampaignEntity`. Campaign filters are stored as JSON, while campaign content, `dateSent`, `tournamentName`, `emailsCount`, and `htmlEmail` are regular persisted fields. Quartz is present in the application, but the storage and restart behavior of the configured Quartz job store must be confirmed during implementation.

## Google Workspace setup reference

The deployment/setup guide for the proposed `ttaurora.com` Workspace account is [Google Workspace Setup & Linode DNS Guide](google_workspace_setup_guide_for_ttaurora_com.md). It describes Workspace Business Starter setup, Linode DNS verification and Gmail MX routing, SPF/DKIM/DMARC, and basic mailbox authentication checks. Treat plan limits in that guide as planning information and verify Google's current account-specific sending limits and acceptable-use rules before enabling campaign delivery.

The guide does not configure or verify SMTP authentication from the Kubernetes application. The existing sender creates a JavaMail SMTP client from each user's configured host, port, username, and password and requires SMTP authentication with STARTTLS. **Preferred Workspace transport:** use Google Workspace SMTP Relay with SMTP authentication, provided the Workspace administrator enables and permits this configuration. Configure the relay to require SMTP authentication and TLS, and restrict allowed sender addresses to the Workspace domain/approved senders. Use a dedicated Workspace sending identity and an App Password when permitted; App Password use requires 2-Step Verification and may be disallowed by Workspace administrator policy. Store the credential in the existing secrets facility and never in campaign data or logs. A stable LKE outbound IP is not required when SMTP authentication is enabled, though IP allowlisting is an alternative or additional restriction if a stable egress IP is available. If App Passwords are prohibited, evaluate an administrator-approved OAuth 2.0 SMTP authentication implementation (or Gmail API) rather than falling back to the account's ordinary password.

Before enabling delivery, verify the SMTP relay endpoint, account configuration, sender authorization, SMTP AUTH/TLS behavior, limits, and end-to-end delivery from the Kubernetes environment. Do not assume that DNS MX/SPF/DKIM setup alone enables application SMTP sending.

The guide also advises against routing high-volume automated traffic through a personal Workspace mailbox and suggests a transactional provider for that traffic. This is a provider-selection caveat for both campaign and transactional mail; a higher published Workspace message limit alone does not establish that the intended campaign volume or type is permitted.

## User experience

When the user starts a campaign, provide a sending mode:

- **Send immediately**: enqueue the campaign for immediate processing. Send all recipients using the existing per-recipient personalized SMTP path, subject to configured safety limits and the account/provider's documented limits. Intended for time-sensitive notices, usually fewer than 300 recipients.
- **Send in batches**: let the user choose a **Send at** date and time for the first batch. Automatically divide delivery into internal work batches and schedule later batches under the fixed sending-account policy. Do not ask the user to choose a batch size or interval. Persist the selected time as a UTC instant and retain the user's timezone for display and interpretation. The policy reserves capacity for regular correspondence, account sign-up messages, and tournament registration messages. Internal batch size and later scheduling cadence are implementation details.

For a campaign with recipients in multiple time zones, **Send at** applies to the campaign as a whole; it does not attempt to optimize delivery time for each recipient. The selected time may help the campaign arrive near a time recipients check email, but inbox placement and ordering are not guaranteed.

After submission, return the persisted campaign/job identifier. The client can display status, recipient totals, sent count, failed count, pending count, last activity, and the next scheduled run. A user with campaign-management permission can pause, resume, or cancel a campaign that has not completed. Cancellation prevents future batches; it does not recall messages already handed to SMTP.

Show clear states for queued, running, paused, completed, completed with errors, failed, and cancelled campaigns. Test-email sending remains a separate one-recipient operation and must not create or advance a production campaign's recipient progress.

## Campaign state and persistence

Persist sending configuration and aggregate state with the campaign (or a dedicated campaign execution record if that gives cleaner separation from reusable campaign content):

- Sending mode: `IMMEDIATE` or `BATCHED`.
- Requested first send time for batched campaigns, represented as an instant in UTC, plus the submitting user's timezone identifier for display. For immediate mode, the first send time is the submission time.
- Next eligible run time for the campaign, represented as an instant in UTC. For the first batch, this is the requested send time. After each batch, the scheduler calculates the next eligible time from persisted delivery history and the configured sending-account policy.
- Execution state: `QUEUED`, `RUNNING`, `PAUSED`, `COMPLETED`, `COMPLETED_WITH_ERRORS`, `FAILED`, or `CANCELLED`.
- Start time, last batch time, next run time, completion time, total recipient count, sent count, failed count, and pending count.
- A version or lock field to prevent two workers from processing the same campaign concurrently.

Persist a recipient snapshot for each execution. Store the normalized email address, personalization fields needed by the current template, a stable sequence number, delivery state (`PENDING`, `IN_PROGRESS`, `SENT`, `FAILED`, or `UNKNOWN`), attempt count, last attempt time, and a concise error classification/message. Apply existing access-control rules to campaign and recipient data; avoid logging recipient personal data or SMTP credentials.

The snapshot is created once when the campaign is submitted, using the existing filters and upload handling. Later batches use that snapshot and do not re-run the filters, so a changing tournament roster or profile list cannot shift the queue. Duplicate normalized addresses in the resolved recipient set are sent once. Removed recipients and existing filter semantics are applied before the snapshot is stored.

Avoid storing a single `nextIndex` as the source of truth. Recipient states determine pending work and allow recovery after partial success. Aggregate campaign counts are derived/updated from recipient rows and must remain consistent when a batch is retried.

## Sending and recovery behavior

1. Validate the campaign and sending mode, resolve recipients, and persist the campaign execution, recipient snapshot, requested first send time, and next eligible run time before scheduling delivery.
2. For `IMMEDIATE`, enqueue the first work item promptly. For `BATCHED`, schedule the first batch for the selected **Send at** time. Do not hold an HTTP request thread or create an unmanaged Java thread for campaign execution.
3. A worker atomically claims one campaign batch and marks selected recipient rows `IN_PROGRESS`. Enforce one active worker per campaign, including when multiple application instances run.
4. Send each recipient individually using the current personalization, HTML/plain-text, and unsubscribe behavior. Persist each result promptly. Keep the existing SMTP throttle as a configurable safeguard, subject to provider policy configuration.
5. Once a batch finishes, update aggregate counts and state and calculate/persist the next eligible run time. If pending recipients remain, schedule a Quartz one-shot trigger for that next batch. Mark the campaign complete when no eligible recipients remain. Do not create all batch triggers up front; persisted campaign and recipient state determine the next work to schedule.
6. On restart, reconcile stale `RUNNING`/`IN_PROGRESS` work and ensure every queued or due campaign has a Quartz trigger. Quartz is a wake-up mechanism; persisted campaign and recipient state remain authoritative.
7. Retry transient failures with a bounded, persisted retry policy and backoff. Do not repeatedly retry permanent address failures. Record a final failure for recipients whose retry policy is exhausted and continue remaining recipients unless the whole sending account is unavailable or an operator pauses the campaign.
8. If delivery outcome is ambiguous (for example, SMTP accepted the email but the process failed before recording `SENT`), mark the attempt `UNKNOWN` or otherwise surface the ambiguity for deliberate retry handling. Do not silently claim exactly-once delivery.
9. Pause prevents new batches from being claimed. A batch already in progress may finish its claimed recipients. Resume schedules the next pending work. Cancel prevents future batches and marks unsent recipients cancelled or leaves them excluded through campaign state.

Quartz is a wake-up mechanism; persisted campaign and recipient state are authoritative. Schedule one durable Quartz one-shot trigger for the campaign's next eligible batch, identified by campaign execution ID. After a batch finishes, replace/update that trigger for the next eligible time. Do not create an upfront set of independent batch triggers: this avoids stale schedules after pause, cancellation, retry, or sending-limit changes. Use a durable Quartz job store where available, and on startup reconcile missing triggers from persisted campaign state. Enforce a database-backed claim/lock so duplicate or concurrent triggers cannot send the same recipients.

## API and status behavior

- Extend the campaign submission contract with the sending mode and, for batched mode, the requested **Send at** date/time and timezone. Keep account allowance and internal batch controls server-side. Preserve the existing test-email behavior as a distinct operation/flag and prevent it from creating a production execution.
- Return a durable campaign execution identifier for both modes.
- Add an authenticated status endpoint that loads status from persistence rather than a static map. Include aggregate counts, state, and next run time; do not expose recipient addresses in the aggregate response.
- Add authenticated pause, resume, and cancel operations with authorization consistent with existing email campaign access controls.
- Preserve an audit trail for state changes and administrative actions.
- Return validation errors for invalid sending modes, missing/invalid batched send times, invalid campaign IDs, and state transitions that are not allowed.

## Scheduling and sending limits

For batched campaigns, the application uses an administrator-configured campaign allowance for the sending account, measured over a rolling 24-hour window. The allowance reserves capacity for regular correspondence, account sign-up messages, and tournament registration messages from the same account. A conservative initial allowance of 400 campaign recipients per rolling 24 hours may be used for an individual Gmail account. A Workspace account may support a higher allowance, but only after the current limit and applicable policies are verified for that account; choose a lower allowance than the provider's ceiling to preserve operational headroom. Do not infer that Workspace's published limit is available exclusively to campaigns or that it overrides Google's acceptable-use rules.

Users cannot change the allowance, batch size, or cadence. The worker may split eligible recipients into smaller internal work batches, but it must account for all campaign deliveries across those batches when enforcing the account's rolling-window allowance. Also account for other application email categories where possible; where the application cannot observe mail sent outside itself, document that limitation in operational configuration. Do not add account rotation or distribute one campaign over newly created accounts to compress delivery time. Respect provider deferrals, rate-limit responses, and authentication failures by delaying or pausing as appropriate.

## Data migration and compatibility

- Add nullable/defaulted schema fields so existing saved campaign content remains readable.
- Existing campaigns without execution state are templates/history records, not active sends.
- Keep existing `dateSent` semantics for completed sends or replace/clarify it with execution timestamps; do not mark a campaign sent merely because it was queued.
- Keep existing `emailsCount` compatibility where required, but define whether it means successful deliveries and expose separate sent/failed/pending totals in the new execution status.
- Retain existing campaign JSON filter storage and email rendering behavior.

## Acceptance criteria

1. The user can submit a campaign in immediate or batched mode.
2. Immediate mode starts promptly and produces durable status and recipient outcomes.
3. Batched mode lets the user choose **Send at** for the first batch, but does not expose batch-size, cadence, or sending-limit controls; it enforces the configured campaign allowance for the selected sending account over a rolling 24-hour window.
4. Later batches are scheduled from persisted campaign state, one next eligible batch at a time, without an upfront set of independent Quartz triggers.
5. Restarting the application does not lose campaign state, recipient progress, or future work; pending campaigns are reconciled and resumed.
6. A partial batch failure does not cause already-recorded successful recipients to be resent.
7. A campaign's recipient snapshot remains unchanged after submission, even if profiles, entries, or filter source data later changes.
8. Concurrent triggers or application instances cannot send the same pending recipient at the same time.
9. Status survives application restarts and reports sent, failed, pending, state, requested send time, and next run accurately.
10. Pause, resume, and cancel follow the defined state transitions and do not undo already delivered mail.
11. Sending limits are configurable and enforced; the implementation does not rotate accounts to bypass provider limits.
12. Test-email sending remains independent of production campaign scheduling and progress.

## Open implementation decisions

- Confirm Quartz job-store configuration and whether deployment runs multiple application instances.
- Decide whether recipient snapshots/results belong in dedicated relational tables or a suitable existing delivery-log abstraction.
- Define administrator-configured campaign allowances per sending account/provider and how the scheduler accounts for mail sent outside this application.
- Decide whether Workspace is suitable for the expected campaign volume under Google's current sending rules, or whether it should be used only for lower-volume transactional and correspondence mail.
- Verify that Workspace administrator policy permits SMTP relay with SMTP authentication and App Password use for the dedicated sending identity; document OAuth/API alternatives if App Passwords are prohibited. The Workspace/Linode guide currently covers DNS and mailbox setup, not application SMTP configuration.
- Define exact retry classifications for the configured SMTP providers and the user interface for `UNKNOWN` delivery outcomes.
- Decide retention and cleanup rules for recipient-level delivery records and error details.
