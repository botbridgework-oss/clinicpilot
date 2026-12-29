# WhatsApp setup

How to connect Clinisutra to the Meta WhatsApp Cloud API, and how to run it without Meta for demos.

> **Check before relying on this.** The Clinisutra side of this document (settings, endpoints, template
> parameters) describes the code as written. The steps inside Meta's own screens are written from general
> knowledge of the platform; Meta renames and moves things often, so treat menu names as approximate and
> follow Meta's current documentation where they differ. The integration has been tested against a stub of
> the Cloud API, not against Meta itself.

## What Clinisutra sends

| Message | When it is sent | Template |
|---|---|---|
| Appointment confirmation | As soon as a time is booked | `appointment_confirmation` |
| Appointment reminder | 24 hours before the appointment | `appointment_reminder` |
| Follow-up reminder | 10:00 on the day before the follow-up date set when a visit is completed | `follow_up_reminder` |
| Treatment check | 10:00 on the day after the longest course of 14 days or less on a signed prescription ends. Only for clinics whose owner switched it on (Patient Recall page) | `treatment_check` |

Rules that always apply:

- A message is only queued for a patient whose record has **"Patient agrees to WhatsApp reminders"** ticked,
  and consent is checked again at the moment of sending.
- Walk-ins get no confirmation or reminder.
- An appointment booked less than 24 hours ahead gets a confirmation only.
- Cancelling an appointment, or marking it no-show, cancels its unsent messages.
- Messages contain only the patient's name, the clinic's name, a date, a time and (for follow-ups) the
  clinic's phone number. They never contain the reason for the visit, a diagnosis, a prescription, notes or
  the doctor's name or speciality.
- All clinics send from **one Clinisutra WhatsApp number**; the clinic's name appears in the message text.

## Modes

Set with the environment variable `WHATSAPP_PROVIDER`.

| Value | Behaviour |
|---|---|
| `disabled` (default) | Nothing is queued or sent. The Messages screen says WhatsApp is not set up. |
| `mock` | Demo profile only. Messages go through the whole workflow but never leave the server. |
| `meta` | Real messages through the Meta WhatsApp Cloud API. Needs all the settings below. |

### Mock mode

Mock mode exists only in the `demo` Spring profile, which turns it on by itself. Setting
`WHATSAPP_PROVIDER=mock` without that profile stops the server from starting, so a
production clinic can never be left on simulated messaging by mistake.

- Each "sent" message is marked delivered a few seconds later.
- To see a failure, use a patient phone number ending in `999` (rejected for good, as undeliverable).
- To see retries, use a number ending in `998` (temporarily unavailable every time; it is retried and then
  marked failed).
- The Messages screen shows a "Demo mode" banner, and the server log says `MOCK` at startup.

## Settings for Meta

All of these are environment variables on the server. None is ever sent to the browser: the frontend can
only learn whether the mode is disabled, mock or meta.

| Variable | What it is | Where it comes from |
|---|---|---|
| `WHATSAPP_PROVIDER` | `meta` | You |
| `WHATSAPP_API_VERSION` | Graph API version, for example `v23.0` | The sample request on the API Setup page shows the current one. There is deliberately no default. |
| `WHATSAPP_PHONE_NUMBER_ID` | The ID of the sending number (not the phone number itself) | WhatsApp > API Setup in the Meta app |
| `WHATSAPP_BUSINESS_ACCOUNT_ID` | The WhatsApp Business Account ID. Optional but recommended | WhatsApp > API Setup |
| `WHATSAPP_ACCESS_TOKEN` | A temporary token for the first test, later a permanent system-user token | API Setup; later Business settings > System users |
| `WHATSAPP_APP_SECRET` | The Meta app's secret; used to verify webhook calls | App settings > Basic |
| `WHATSAPP_WEBHOOK_VERIFY_TOKEN` | Any long random string you invent | You; you type the same value into Meta when registering the webhook |
| `WHATSAPP_TEST_RECIPIENT` | Test mode: the only number messages are sent to | Your verified test recipient, with country code |
| `WHATSAPP_TEMPLATE_LANGUAGE` | Template language code, default `en` | Only if your templates use `en_US`, `en_GB`, ... |

Each variable is also accepted with a `CLINICPILOT_` prefix (the older name). On a development machine they
live in `backend/local-env.ps1`, which git ignores.

If the mode is `meta` and the API version, phone number ID, access token, app secret or verify token is
missing, the server refuses to start and names the missing ones.

When `WHATSAPP_BUSINESS_ACCOUNT_ID` is set:

- webhook calls about any other WhatsApp Business Account are ignored;
- at startup the server asks Meta for the account's templates and logs a line starting `WhatsApp templates:`
  saying whether all three are approved, or which one is missing, pending or in a different language.

### Test mode

Set `WHATSAPP_TEST_RECIPIENT` to the number you verified as a test recipient in Meta (for example
`+919812345678`). While it is set:

- every message is sent to that number, **never to the patient**, whatever number is on the patient record;
- consent, scheduling, retries, duplicate prevention and the webhook all work exactly as in live use;
- the Messages screen shows a "Test mode" warning, and the server log says `TEST MODE` at startup;
- the history still shows the patient's own number, so you can see who the message was meant for.

Remove the variable to message real patients.

Keep the access token and app secret in your host's secret store. Do not put them in `application.yml`, in
the repository, or in any `VITE_` variable.

## Meta configuration steps

### 1. Accounts and app

1. Create or use a **Meta Business portfolio** for Clinisutra and complete **business verification**.
   Unverified businesses are limited to a small number of recipients.
2. At developers.facebook.com, create an app of type **Business** and add the **WhatsApp** product.
3. This creates a WhatsApp Business Account (WABA) and a test phone number. The test number can only message
   numbers you add by hand; it is fine for the first end-to-end check.

### 2. The sending number

1. In WhatsApp > API Setup, add Clinisutra's real phone number and verify it by SMS or call. The number must
   not be in use on the WhatsApp or WhatsApp Business mobile apps.
2. Set the **display name** patients will see, and wait for its approval.
3. Copy the **Phone number ID** into `WHATSAPP_PHONE_NUMBER_ID`.

### 3. A permanent access token

The token shown on the API Setup page expires within a day. For the server:

1. In Business settings > Users > System users, create a system user.
2. Assign it the WhatsApp app and the WhatsApp Business Account, with full control.
3. Generate a token for the app with the permissions `whatsapp_business_messaging` and
   `whatsapp_business_management`, with no expiry.
4. Put it in `WHATSAPP_ACCESS_TOKEN`.

### 4. Message templates

Clinic-initiated messages must use templates Meta has approved. In WhatsApp Manager > Message templates,
create these three. The **names, the language and the order of the variables must match exactly**, because
Clinisutra fills the variables by position.

- Category: **Utility** for all three.
- Language: **English**, whose code is `en`. If you choose "English (US)" or "English (UK)" instead, the code
  is `en_US` or `en_GB` and `clinicpilot.whatsapp.templates.language` must be changed to match.
- Body only; no header, footer or buttons are needed.

**`appointment_confirmation`**

```
Hello {{1}}, your appointment at {{2}} is confirmed for {{3}} at {{4}}. Reply STOP to stop receiving messages from us.
```

**`appointment_reminder`**

```
Hello {{1}}, this is a reminder of your appointment at {{2}} on {{3}} at {{4}}. Reply STOP to stop receiving messages from us.
```

**`follow_up_reminder`**

```
Hello {{1}}, {{2}} reminds you that your follow-up visit is due on {{3}}. To book a time, please call {{4}}. Reply STOP to stop receiving messages from us.
```

| Template | {{1}} | {{2}} | {{3}} | {{4}} |
|---|---|---|---|---|
| `appointment_confirmation` | Patient name | Clinic name | Date, e.g. `Tue, 16 Mar 2027` | Time, e.g. `9:15 AM` |
| `appointment_reminder` | Patient name | Clinic name | Date | Time |
| `follow_up_reminder` | Patient name | Clinic name | Follow-up date | Clinic phone |

**`treatment_check`** (optional: only needed if a clinic uses the treatment check)

```
Hello {{1}}, {{2}} would like to know how you are feeling after your recent visit. Tap to answer: https://<your-website>/feeling/{{3}} (it takes a few seconds). Reply STOP to stop receiving messages from us.
```

Replace `<your-website>` with the address patients open. `{{1}}` is the patient name, `{{2}}` the clinic name
and `{{3}}` the last part of the patient's private link. The startup check does not look for this template. Its
name can be changed with `WHATSAPP_TEMPLATE_TREATMENT_CHECK`.

When Meta asks for sample values, use the examples above with an invented name. You may reword the text, but
keep the four variables in the same order and do not add medical wording. Template names can be changed with
`clinicpilot.whatsapp.templates.confirmation`, `.reminder` and `.follow-up`.

Approval usually takes minutes to a day. A message sent before its template is approved fails with code
`132001` and shows as Failed on the Messages screen.

### 5. The webhook

Meta calls Clinisutra to report delivery and to pass on patients' replies.

1. The server must be reachable over **HTTPS** with a valid certificate.
2. Start Clinisutra in `meta` mode with the variables above set.
3. In the Meta app, go to WhatsApp > Configuration > Webhook and enter:
   - **Callback URL:** `https://<your-api-host>/api/v1/webhooks/whatsapp`
   - **Verify token:** the value of `WHATSAPP_WEBHOOK_VERIFY_TOKEN`
4. Press Verify and save. Meta makes a `GET` request and Clinisutra echoes the challenge.
5. Under Webhook fields, subscribe to **`messages`**. That one field carries both delivery reports and
   incoming replies.
6. Make sure the app is subscribed to the WhatsApp Business Account (it normally is once the system user is
   assigned).

Every webhook `POST` is checked against the `X-Hub-Signature-256` header using the app secret. A call
without a valid signature gets `401` and is ignored. If a reverse proxy sits in front of the API, it must
pass the request body through unchanged, or the signature will not match.

#### The webhook on a development machine

Meta cannot call `localhost`. Sending works without the webhook, but messages then stay on **Sent** and never
become Delivered or Read. To receive delivery reports locally, open a temporary public HTTPS address that
forwards to port 8080, for example with one of these (each is a separate download):

```powershell
cloudflared tunnel --url http://localhost:8080
# or
ngrok http 8080
```

Use the `https://...` address it prints as the callback URL, followed by `/api/v1/webhooks/whatsapp`. The
address changes each time the tunnel is restarted, so the callback URL in Meta has to be updated with it.

### 6. First live check

1. Register a patient with your own WhatsApp number and tick the consent box.
2. Book an appointment for them more than 24 hours ahead.
3. Within about a minute a confirmation should arrive. On the Messages screen it should move from Scheduled
   to Sent, then Delivered, then Read once you open it.
4. Reply `STOP`. The consent box on that patient should become unticked, and the pending reminder should
   show as Not sent.

## What is kept in the history

Each message is one row in the `notifications` table, shown on the Messages screen:

- `wa_message_id`: the message ID Meta returned (`wamid...`); delivery reports are matched on it.
- `provider_response`: Meta's answer to the latest send attempt, as received (HTTP status and body, at most
  2000 characters). It holds the message ID or the error, and never the access token.
- `status`, `sent_at`, `delivered_at`, `read_at`, `error_code`, `error_message`: kept up to date from Meta's
  delivery reports.

## How sending behaves

- **Timezone.** Appointment times, the 24-hour reminder and the 10:00 follow-up send time are all worked out
  in `Asia/Kolkata`, whatever the server's own timezone.

- **Schedule.** A job runs every 60 seconds (`clinicpilot.whatsapp.poll-interval`) and sends up to 20 due
  messages per clinic per run (`batch-size`).
- **No duplicates.** A message is marked as "being sent" before the request to Meta is made, so two server
  instances never send the same one, and an appointment can have only one live message of each type.
- **Retries.** Rate limits, outages, an expired token and "could not connect" are retried after 1, 5 and 15
  minutes, up to 4 attempts (`max-attempts`), then the message is marked Failed.
- **No blind resends.** If the outcome of a send is unknown (a timeout waiting for Meta's answer, or the
  server stopping mid-send), the message is marked Failed rather than sent again, so a patient is not
  messaged twice. Staff can press **Send again** on the Messages screen.
- **Permanent failures** such as an undeliverable number (`131026`) or a missing template (`132001`) fail at
  once.
- **Opt-out.** A reply of `STOP`, `UNSUBSCRIBE`, `OPT OUT` or `STOP ALL` withdraws consent for every patient
  record with that phone number, at every clinic, and cancels their unsent messages. Staff can also untick
  the consent box on the patient record.

## Troubleshooting

| What you see | Likely cause |
|---|---|
| Server will not start, error lists `WHATSAPP_*` variables | Mode is `meta` and those variables are missing |
| Messages screen says "WhatsApp is not set up" | Mode is `disabled`, the default |
| Nothing is queued for a booking | Patient has not agreed to messages, it was a walk-in, or the mode is `disabled` |
| Failed, code `132001` | Template name or language code does not match an approved template |
| Failed, code `132000` | The template's number of variables differs from the four Clinisutra sends |
| Failed, code `131030` | The recipient is not in the app's list of allowed test numbers; add and verify it in API Setup |
| Messages reach your phone instead of the patient | Test mode is on; remove `WHATSAPP_TEST_RECIPIENT` |
| Failed, code `131026` | The number is not on WhatsApp, or cannot receive the message |
| Failed after 4 attempts, code `190` | The access token expired or was revoked; issue a new system-user token |
| Failed, code `INTERRUPTED` or `NO_RESPONSE` | The outcome was unknown; check with the patient and use Send again |
| Stuck on Sent, never Delivered | Webhook not registered, `messages` field not subscribed, or signature failing (look for "wrong signature" in the server log) |
| Webhook verification fails in Meta | Verify token mismatch, server not in `meta` mode (the endpoint returns 404), or the URL is not reachable over HTTPS |

Error codes are Meta's; their meanings above are the commonly documented ones and should be confirmed
against Meta's current error-code reference.

## Before going live

- Record each patient's consent before ticking the box. Meta requires opt-in for business-initiated
  messages; check with a lawyer what the DPDP Act requires for using patients' numbers this way.
- Template messages are billed by Meta per message. Check current India pricing for the Utility category.
- New numbers start with a daily limit on how many different people they can message, which rises with use
  and a good quality rating.
