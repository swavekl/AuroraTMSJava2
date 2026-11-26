# Google Workspace Setup & Linode DNS Guide for `ttaurora.com`

## Overview & DNS Architecture

* **Domain Registrar:** Namecheap (`ttaurora.com`)
* **Authoritative DNS Provider:** Akamai / Linode DNS Manager (`ns1.linode.com` through `ns5.linode.com`)
* **Web Hosting:** Akamai / Linode Kubernetes Engine (LKE)
* **Email Provider:** Google Workspace (Business Starter)

> **Important Architectural Note:** Because Namecheap is already configured to delegate DNS resolution for `ttaurora.com` to Linode's nameservers (`ns1.linode.com`–`ns5.linode.com`), **no changes are required in Namecheap**. Every DNS record required by Google Workspace (`TXT` verification, `MX`, `SPF`, `DKIM`, and `DMARC`) must be entered exclusively in **Linode Cloud Manager**. Adding these email records will not affect your existing `A`, `AAAA`, or `CNAME` web records pointing to your Kubernetes cluster.

---

## Step 1: Create Your Google Workspace Account

1. Navigate to [workspace.google.com](https://workspace.google.com) and click **Get Started**.
2. Enter your organization name (e.g., **TTAurora**), select **Just you** (1 user seat), and choose **United States** as your region.
3. Provide your contact details and your existing personal email address (used for billing receipts and account recovery).
4. When prompted for a domain name, select **Yes, I have one I can use** and enter `ttaurora.com`.
5. Create your primary administrator mailbox and password (e.g., `swavek@ttaurora.com` or `director@ttaurora.com`).
   * *Tip:* You only need to pay for one user seat. Once active, you can add up to **30 free email aliases** (such as `info@ttaurora.com`, `support@ttaurora.com`, or `noreply@ttaurora.com`) to this mailbox at no extra cost.
6. Choose the **Business Starter** plan ($7.00/user/month on the Annual/Fixed-Term plan, or $8.40/user/month on the Flexible month-to-month plan), complete billing to activate your 14-day free trial, and click **Continue to Setup** to open the **Google Admin Console** (`admin.google.com`).

---

## Step 2: Verify Domain Ownership in Linode DNS Manager

During initial setup, Google requires a `TXT` record to prove you control `ttaurora.com`.

1. In the **Google Workspace Setup Wizard** (or under **Account → Domains → Manage domains** in `admin.google.com`), click **Verify Domain**.
2. When asked to select your domain host, choose **Other** / **My domain uses a different host** (do not select Namecheap, since Linode serves your DNS zone).
3. Copy the unique `TXT` verification string provided by Google, formatted as:
   ```text
   google-site-verification=xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx
   ```
4. Log into **Linode Cloud Manager** (`cloud.linode.com`), go to **Domains**, and select **`ttaurora.com`**.
5. Scroll to the **TXT Record** section and click **Add A TXT Record**:
   * **Hostname:** *(Leave blank — applies to the root domain `ttaurora.com`)*
   * **Value:** Paste the `google-site-verification=...` string
   * **TTL:** `Default` (or `300` seconds)
6. Click **Save**.
7. Wait roughly **15 minutes** for Linode's DNS zone reload to propagate, then return to the Google Admin Console and click **Verify my domain**.

---

## Step 3: Route Incoming Mail to Google (`MX` Record)

Your Linode zone currently has a legacy `MX` record pointing to `mail.ttaurora.com`. Replace it with Google's mail server so incoming mail delivers to Gmail.

1. In **Linode Cloud Manager → Domains → `ttaurora.com`**, scroll to the **MX Record** section.
2. Click the **`...`** menu on the right side of the existing `mail.ttaurora.com` entry (Preference `10`) and select **Delete**.
3. Click **Add A MX Record** and enter:
   * **Mail Server:** `smtp.google.com`
   * **Preference:** `1`
   * **Subdomain:** *(Leave blank)*
   * **TTL:** `Default`
4. Click **Save**.
5. Return to **Google Admin Console** (`admin.google.com`) → **Account → Domains → Manage domains**, click **Activate Gmail**, confirm that you have updated your MX records, and click **Activate Gmail** to finish.

---

## Step 4: Configure Email Authentication (`SPF`, `DKIM`, and `DMARC`)

Adding these three `TXT` records prevents external mail providers (Gmail, Outlook, Yahoo, iCloud) from blocking `@ttaurora.com` messages or routing them to spam.

### 4A. Publish the `SPF` Record
> **Rule:** A domain must have **only one** `v=spf1` `TXT` record. Before adding a new one, check your **TXT Record** list in Linode to ensure no `v=spf1` record already exists.

1. In **Linode Cloud Manager → Domains → `ttaurora.com`**, scroll to **TXT Record** and click **Add A TXT Record**:
   * **Hostname:** *(Leave blank)*
   * **Value:**
     ```text
     v=spf1 include:_spf.google.com ~all
     ```
   * **TTL:** `Default`
2. Click **Save**. *(If you already had an existing `v=spf1` record for another service, edit that single record and insert `include:_spf.google.com` right before `~all` or `-all` instead of creating a second record.)*

### 4B. Enable `DKIM` Signing
1. Open the **Google Admin Console** (`admin.google.com`) and go to **Apps → Google Workspace → Gmail → Authenticate email**.
2. Select `ttaurora.com` from the domain dropdown and click **Generate new record**.
3. Keep the defaults (**DKIM key bit length:** `2048`, **Prefix selector:** `google`) and click **Generate**.
4. Copy the **DNS Host name** (`google._domainkey`) and the full **`TXT` record value** (`v=DKIM1; k=rsa; p=...`).
5. In **Linode Cloud Manager → Domains → `ttaurora.com`**, click **Add A TXT Record**:
   * **Hostname:** `google._domainkey` *(Linode automatically appends `.ttaurora.com`)*
   * **Value:** Paste the entire `v=DKIM1; k=rsa; p=...` string
   * **TTL:** `Default`
6. Click **Save**, wait **15 minutes** for Linode's zone reload, then return to **Google Admin Console → Authenticate email** and click **Start authentication**.
   * *Confirmation:* The status changes to **Authenticating email with DKIM**.

### 4C. Publish the `DMARC` Policy
1. In **Linode Cloud Manager → Domains → `ttaurora.com`**, click **Add A TXT Record**:
   * **Hostname:** `_dmarc`
   * **Value:** *(Replace `yourname@ttaurora.com` with your primary Workspace address)*
     ```text
     v=DMARC1; p=none; rua=mailto:yourname@ttaurora.com
     ```
   * **TTL:** `Default`
2. Click **Save**.
   * *Note:* Starting with `p=none` allows you to safely monitor authentication reports without risking accidental rejection of legitimate mail. After a few weeks of clean delivery, you can tighten this to `p=quarantine` or `p=reject`.

---

## Step 5: Optional — Add Free Role Aliases & "Send Mail As"

If you want to receive and reply using role addresses (such as `info@ttaurora.com` or `director@ttaurora.com`) without paying for extra Google Workspace seats:

1. **Create the alias in Google Admin:**
   * Go to `admin.google.com` → **Directory → Users** → click your user account.
   * Click **User information** → **Alternate email addresses (email aliases)**.
   * Enter the desired prefix (e.g., `info` or `director`) and click **Save**.
2. **Enable sending from the alias in Gmail:**
   * Open Gmail (`mail.google.com`) logged into your `@ttaurora.com` account.
   * Click the **Gear icon (Settings) → See all settings → Accounts**.
   * Under **Send mail as**, click **Add another email address**.
   * Enter the display name and your alias address (e.g., `info@ttaurora.com`), keep **Treat as an alias** checked, and click **Next Step**.
   * You can now select the alias from the **From** dropdown whenever composing or replying to emails.

---

## Step 6: End-to-End Verification Checklist

### 1. Command-Line DNS Check
Run the following commands in a terminal to confirm Linode is serving all records publicly:

```bash
# Confirm Linode nameservers are authoritative
dig ttaurora.com NS +short

# Confirm Google MX record is active
dig ttaurora.com MX +short

# Confirm SPF and Google verification TXT records
dig ttaurora.com TXT +short

# Confirm DKIM and DMARC records
dig google._domainkey.ttaurora.com TXT +short
dig _dmarc.ttaurora.com TXT +short
```

### 2. Live Email & Header Authentication Test
1. Send a test email from your personal `@gmail.com` account to your new `@ttaurora.com` address and verify it arrives in your Workspace inbox.
2. Reply from your `@ttaurora.com` inbox back to your personal `@gmail.com` account.
3. Open that reply in your personal Gmail, click the **three dots (`⋮`)** next to the Reply button, and select **Show original**.
4. Verify that **SPF**, **DKIM**, and **DMARC** all report **`PASS`**.

---

## Note on Automated Emails from Your Kubernetes Cluster
If applications running on your Linode Kubernetes cluster send automated transactional emails (such as user registration confirmations or tournament notifications) using `@ttaurora.com`, avoid routing high-volume automated traffic through your personal Workspace mailbox. If you add a transactional email service (such as Amazon SES, Postmark, or SendGrid) later, remember to merge its `include:` mechanism into your single `v=spf1` record in Linode and add its DKIM records so cluster-generated emails also pass DMARC.