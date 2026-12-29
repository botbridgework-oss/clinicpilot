# Deploying Clinisutra on AWS

Clinisutra is deployed as two Docker images. The database stays where it is (Supabase PostgreSQL).

| Image | Built from | What it does |
|---|---|---|
| `clinicpilot-api` | `backend/Dockerfile` | The Spring Boot API, on port 8080, started with the `prod` profile |
| `clinicpilot-ui` | `frontend/Dockerfile` | The built React app, served by Caddy on port 80/443. It also forwards `/api/*` to the API |

The browser only ever talks to one address (the UI). That is why no cross-origin (CORS) setup exists or is
needed: whatever you deploy on, `/api/*` must reach the API through the same address as the web pages.

> **Check before relying on this.** The images and the compose file were built and run on a development
> machine against a disposable PostgreSQL container. The AWS steps below are written from general knowledge
> of AWS and were not run against an AWS account; console names change, so treat them as a guide.

## Before the first deployment

1. **A domain name** (for example `app.yourclinic.in`). HTTPS is required: staff sign in with passwords, and
   Meta only calls a WhatsApp webhook over HTTPS.
2. **The Supabase session pooler address.** Supabase's direct host (`db.<ref>.supabase.co`) is reachable
   only over IPv6, which most AWS setups do not have. In Supabase, open Connect and copy the **Session
   pooler** details: a host like `aws-0-<region>.pooler.supabase.com`, port `5432`, and user names ending in
   `.<project-ref>`. Do not use the transaction pooler (port `6543`); the API will not work correctly on it.
3. **A separate database login for the API.** At the moment the API connects as `postgres`, which bypasses
   the row-level security that keeps clinics apart. Before real patient data, create a login in the Supabase
   SQL editor and use it as `CLINICPILOT_DB_USER`:

   ```sql
   CREATE ROLE clinicpilot_api LOGIN PASSWORD 'choose-a-long-password' IN ROLE clinicpilot_app;
   ```

4. **A new JWT secret** for production, at least 32 random characters. In PowerShell:

   ```powershell
   -join ((48..57 + 65..90 + 97..122) | Get-Random -Count 48 | ForEach-Object { [char]$_ })
   ```

5. **A new database password**, if the current one has ever been shared in a chat or an email.

## Settings

All settings are environment variables. The full list with comments is in `deploy/.env.example`.

| Variable | Required | Meaning |
|---|---|---|
| `CLINICPILOT_DB_URL` | yes | `jdbc:postgresql://<pooler-host>:5432/postgres?sslmode=require` |
| `CLINICPILOT_DB_USER` / `CLINICPILOT_DB_PASSWORD` | yes | The API's login (`clinicpilot_api.<project-ref>` through the pooler) |
| `CLINICPILOT_DB_OWNER_USER` / `CLINICPILOT_DB_OWNER_PASSWORD` | yes | The schema owner (`postgres.<project-ref>`); used only to apply new migrations at startup |
| `CLINICPILOT_JWT_SECRET` | yes | Signs sign-in tokens |
| `SITE_ADDRESS` | UI | Your domain name, or `:80` behind a load balancer |
| `API_UPSTREAM` | UI | Where the UI finds the API, as `host:port`. Default `api:8080` |
| `SIGNUP_EMAIL_PROVIDER`, `BREVO_API_KEY`, `SIGNUP_SENDER_EMAIL` | no | Set the first to `brevo` to open "Register Your Clinic"; closed otherwise |
| `CLINICPILOT_WHATSAPP_PROVIDER`, `WHATSAPP_*` | no | See [whatsapp-setup.md](whatsapp-setup.md) |

At startup the API applies any migration in `database/migrations` that the database does not have yet. It
never wipes the schema. If a required setting is missing, the API stops and names it.

Never start production with the `demo` profile: it simulates WhatsApp and loads synthetic clinics.

## Option A: one EC2 server (simplest)

One small server runs both containers. Caddy obtains and renews the HTTPS certificate by itself.

1. **Launch the server.** EC2 > Launch instance: Amazon Linux 2023, `t3.small` (2 GB memory) or larger,
   20 GB disk. Security group: allow inbound **80** and **443** from anywhere, and **22** from your own IP
   only.
2. **Give it a fixed address.** Allocate an Elastic IP and associate it with the instance.
3. **Point the domain at it.** Create a DNS `A` record for your domain with the Elastic IP. Wait until
   `nslookup app.yourclinic.in` returns that IP.
4. **Install Docker** (connect with SSH or EC2 Instance Connect):

   ```bash
   sudo dnf install -y docker git
   sudo systemctl enable --now docker
   sudo usermod -aG docker ec2-user
   sudo mkdir -p /usr/local/lib/docker/cli-plugins
   sudo curl -sSL https://github.com/docker/compose/releases/latest/download/docker-compose-linux-x86_64 \
        -o /usr/local/lib/docker/cli-plugins/docker-compose
   sudo chmod +x /usr/local/lib/docker/cli-plugins/docker-compose
   exit
   ```

   Connect again so the group change applies.
5. **Copy the project to the server.** Either `git clone` your repository, or from your PC:

   ```powershell
   scp -i your-key.pem -r backend database frontend deploy ec2-user@YOUR-ELASTIC-IP:clinicpilot/
   ```

   Leave out `node_modules`, `dist`, `target` and `local-env.ps1` if you copy by hand.
6. **Fill in the settings** on the server:

   ```bash
   cd clinicpilot/deploy
   cp .env.example .env
   nano .env          # set SITE_ADDRESS to your domain, and the database and JWT values
   chmod 600 .env
   ```

7. **Start it:**

   ```bash
   docker compose up -d --build
   docker compose logs -f api      # wait for "Started ClinicPilotApplication", then Ctrl+C
   ```

8. **Check it.** Open `https://app.yourclinic.in/actuator/health`; it should show `{"status":"UP",...}`.
   Then open `https://app.yourclinic.in` and sign in.

To deploy a new version later: copy or `git pull` the new code, then run `docker compose up -d --build`
again in `deploy/`. To stop: `docker compose down`.

## Option B: ECR + ECS Fargate behind a load balancer

For when you want AWS to replace failed containers and deploy without downtime. In outline:

1. **Push the images to ECR** (replace the account ID and region):

   ```powershell
   aws ecr create-repository --repository-name clinicpilot-api
   aws ecr create-repository --repository-name clinicpilot-ui
   aws ecr get-login-password --region ap-south-1 | docker login --username AWS --password-stdin 111122223333.dkr.ecr.ap-south-1.amazonaws.com

   docker build -f backend/Dockerfile -t 111122223333.dkr.ecr.ap-south-1.amazonaws.com/clinicpilot-api:1 .
   docker build -t 111122223333.dkr.ecr.ap-south-1.amazonaws.com/clinicpilot-ui:1 frontend
   docker push 111122223333.dkr.ecr.ap-south-1.amazonaws.com/clinicpilot-api:1
   docker push 111122223333.dkr.ecr.ap-south-1.amazonaws.com/clinicpilot-ui:1
   ```

2. **Store the secrets** (database passwords, JWT secret, WhatsApp token and app secret) in AWS Secrets
   Manager or SSM Parameter Store, and reference them from the task definition. Do not type them into the
   task definition as plain environment values.
3. **One task definition with both containers** (Fargate, 0.5 vCPU / 2 GB is a reasonable start):
   - `api`: port 8080, the settings from the table above.
   - `ui`: port 80, `SITE_ADDRESS=:80`, `API_UPSTREAM=localhost:8080` (containers in one Fargate task share
     `localhost`).
4. **An Application Load Balancer** with an HTTPS listener (certificate from AWS Certificate Manager) that
   forwards everything to the `ui` container on port 80. Health check path: `/actuator/health`.
5. **Network.** The tasks need outbound internet access to reach Supabase and Meta: public subnets with a
   public IP, or private subnets with a NAT gateway.
6. Run **one** task to begin with. Several can run side by side safely (messages are claimed before they
   are sent, so none is sent twice), but each one opens up to 10 database connections.

The UI can instead be hosted on S3 + CloudFront: run `npm run build` in `frontend/`, upload `frontend/dist`,
and add a CloudFront behaviour that sends `/api/*` to the API's load balancer. Unknown paths must return
`index.html`, or links such as `/register/<token>` will not open.

## After deployment

- **QR registration links** contain the address of the site they were opened on. Print the QR poster again
  from the deployed site; posters printed from `localhost` will not work for patients.
- **WhatsApp webhook.** The callback URL becomes `https://<your-domain>/api/v1/webhooks/whatsapp`. No tunnel
  is needed any more.
- **Test mode.** Leave `WHATSAPP_TEST_RECIPIENT` empty in production, or patients will not be messaged.
- **Backups.** Check that backups are switched on for the Supabase project.
- **Logs.** `docker compose logs api` on EC2; CloudWatch Logs on ECS.

## Troubleshooting

| What you see | Likely cause |
|---|---|
| API stops with `Could not resolve placeholder 'CLINICPILOT_...'` | That setting is missing from `.env` or the task definition |
| API stops with a connection timeout to the database | The direct Supabase host (IPv6 only) is being used; switch to the session pooler host |
| API stops with `Schema-validation` or a Flyway error | The owner login is wrong, or the database was changed by hand |
| Browser shows a certificate warning on EC2 | DNS does not point at the server yet, or ports 80/443 are closed; Caddy retries by itself |
| Pages load but sign-in fails with a network error | `/api/*` is not reaching the API: check `API_UPSTREAM` or the load balancer rule |
| `502` from the site just after starting | The API is still starting (about 20 seconds); try again |
