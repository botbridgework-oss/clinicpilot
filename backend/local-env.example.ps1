# Environment for running the backend with the `local` profile against Supabase.
#
#   1. Copy this file to local-env.ps1 (same folder). That file is ignored by git.
#   2. Fill in the values there. Never put real values in this example file.
#   3. In PowerShell, from the backend folder:   . .\local-env.ps1
#
# Use single quotes so PowerShell leaves characters such as $ and ` alone.
# The password is used as-is; it does not need URL-encoding.

# Supabase dashboard -> Connect -> Direct connection (or Session pooler, see README).
$env:SUPABASE_DB_HOST     = 'db.YOUR-PROJECT-REF.supabase.co'
$env:SUPABASE_DB_PORT     = '5432'
$env:SUPABASE_DB_NAME     = 'postgres'
$env:SUPABASE_DB_USER     = 'postgres'
$env:SUPABASE_DB_PASSWORD = 'YOUR-DATABASE-PASSWORD'

# Optional: the login the API itself uses (a member of clinicpilot_app that owns
# no tables), so row-level security applies. Leave commented out for a first
# connection test; the API then connects as SUPABASE_DB_USER.
# $env:SUPABASE_DB_APP_USER     = 'clinicpilot_api'
# $env:SUPABASE_DB_APP_PASSWORD = 'YOUR-API-USER-PASSWORD'

# Signs the access tokens. At least 32 characters; generate your own, e.g.
#   -join ((48..57 + 65..90 + 97..122) | Get-Random -Count 48 | ForEach-Object { [char]$_ })
$env:CLINICPILOT_JWT_SECRET = 'YOUR-RANDOM-SECRET-AT-LEAST-32-CHARACTERS'

# false: starting the backend never changes the database (default).
# true:  Flyway applies database/migrations as SUPABASE_DB_USER.
$env:CLINICPILOT_FLYWAY_ENABLED = 'false'

# --- Clinic registration ("Register Your Clinic") ----------------------------
# 'brevo' emails real codes. With the 'demo' profile use 'log': the code
# appears in the server log.
$env:SIGNUP_EMAIL_PROVIDER         = 'disabled'
$env:BREVO_API_KEY                 = 'YOUR-BREVO-API-KEY'
$env:SIGNUP_SENDER_EMAIL           = 'YOUR-VERIFIED-SENDER@example.com'

# --- WhatsApp (Meta Cloud API). See docs/whatsapp-setup.md -------------------
# 'disabled' (default) queues and sends nothing. Change to 'meta' once the
# values below are filled in, and start with the 'local' profile only (the
# 'demo' profile always simulates messages).
$env:WHATSAPP_PROVIDER             = 'disabled'
# Graph API version shown in the sample request on Meta's API Setup page, e.g. v23.0
$env:WHATSAPP_API_VERSION          = 'YOUR-GRAPH-API-VERSION'
$env:WHATSAPP_PHONE_NUMBER_ID      = 'YOUR-PHONE-NUMBER-ID'
$env:WHATSAPP_BUSINESS_ACCOUNT_ID  = 'YOUR-WHATSAPP-BUSINESS-ACCOUNT-ID'
$env:WHATSAPP_ACCESS_TOKEN         = 'YOUR-ACCESS-TOKEN'
# Meta app -> App settings -> Basic -> App secret. Verifies webhook calls.
$env:WHATSAPP_APP_SECRET           = 'YOUR-APP-SECRET'
# Any long random string; type the same value into Meta when registering the webhook.
$env:WHATSAPP_WEBHOOK_VERIFY_TOKEN = 'YOUR-RANDOM-VERIFY-TOKEN'
# TEST MODE: every message goes to this number, never to a patient. Use the
# test recipient you verified in Meta, with country code. Remove the line
# (or set it to '') to message real patients.
$env:WHATSAPP_TEST_RECIPIENT       = '+91XXXXXXXXXX'
