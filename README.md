# musup-processor

A Micronaut-based service that generates WhatsApp chat summaries using OpenAI and delivers them via Telegram.

## Prerequisites

- **JDK 25** (Eclipse Temurin recommended)
- **Podman** (or Docker)
- **Google Cloud SDK** (`gcloud`)
- **GCP project** with Firestore and Artifact Registry enabled

## Environment Variables

| Variable             | Required | Description                          | Source            |
|----------------------|----------|--------------------------------------|-------------------|
| `OPENAI_API_KEY`     | ✅       | OpenAI API key                       | GCP Secret Manager |
| `TELEGRAM_BOT_TOKEN` | ✅       | Telegram Bot API token               | GCP Secret Manager |
| `TELEGRAM_CHAT_ID`   | ✅       | Telegram chat ID for summary delivery | Environment        |

> Non-sensitive configuration (Firestore, chat JIDs, labels, model, etc.) is defined in `application.yml`.

## Build

```powershell
.\gradlew clean installDist
podman build -t musup-processor .
```

Verify the image:

```powershell
podman images | Select-String musup-processor
```

## Run Locally

### 1. Authenticate with GCP

```powershell
gcloud auth application-default login
```

### 2. Start the container

```powershell
podman run -p 8080:8080 `
  -v "$env:APPDATA\gcloud:/root/.config/gcloud:ro" `
  -e "OPENAI_API_KEY=<your-openai-key>" `
  -e "TELEGRAM_BOT_TOKEN=<your-telegram-token>" `
  -e "TELEGRAM_CHAT_ID=<your-chat-id>" `
  musup-processor
```

### 3. Test the endpoint

```powershell
Invoke-RestMethod -Method POST -Uri http://localhost:8080/jobs/whatsapp-summary
```

## Deploy to Cloud Run

### 1. Authenticate Podman with Artifact Registry

```powershell
gcloud auth print-access-token | podman login -u oauth2accesstoken --password-stdin https://us-central1-docker.pkg.dev
```

### 2. Tag and push the image

```powershell
podman tag localhost/musup-processor:latest `
  us-central1-docker.pkg.dev/mas-home/musup/musup-processor:latest

podman push us-central1-docker.pkg.dev/mas-home/musup/musup-processor:latest
```

### 3. Deploy

```powershell
gcloud run deploy musup-processor `
  --image us-central1-docker.pkg.dev/mas-home/musup/musup-processor:latest `
  --project=mas-home `
  --region=us-central1 `
  --platform=managed `
  --service-account=<your-sa>@<your-project>.iam.gserviceaccount.com `
  --memory=512Mi `
  --cpu=1 `
  --concurrency=1 `
  --timeout=300 `
  --min-instances=0 `
  --max-instances=1 `
  --no-allow-unauthenticated `
  --set-env-vars="TELEGRAM_CHAT_ID=<your-chat-id>" `
  --set-secrets="OPENAI_API_KEY=musup-openai-api-key:latest,TELEGRAM_BOT_TOKEN=musup-telegram-bot-token:latest"
```

> **Note:** On Cloud Run, Firestore authentication is handled automatically via the service account — no credential mounting required.

## Cloud Scheduler

### Create a scheduled job (one-time setup)

```powershell
gcloud scheduler jobs create http musup-whatsapp-summary `
  --project=mas-home `
  --location=us-central1 `
  --schedule="0 8,21 * * *" `
  --time-zone="Europe/Madrid" `
  --uri="https://<your-cloud-run-url>/jobs/whatsapp-summary" `
  --http-method=POST `
  --oidc-service-account-email=<your-scheduler-sa>@<your-project>.iam.gserviceaccount.com `
  --oidc-token-audience="https://<your-cloud-run-url>"
```

### Trigger manually

```powershell
gcloud scheduler jobs run musup-whatsapp-summary `
  --project=mas-home `
  --location=us-central1
```
