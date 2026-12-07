# Render Deployment Guide

This setup keeps telemetry collection on your MacBook (`macos` mode) and hosts the public dashboard and secure ingestion backend on Render (`ingest` mode) with in-memory storage only (no database required).

## 1. Render Service Configuration (Cloud Dashboard + Ingestion Backend)

Create a **Web Service** on Render backed by the repository [`Dockerfile`](Dockerfile):

- **Runtime / Environment:** Docker
- **Health Check Path:** `/api/health`
- **Listen Address & Port:** Render injects `PORT` at runtime; the application binds `0.0.0.0:${PORT:8080}`.

### Required Render Environment Variables

| Variable | Value | Purpose |
| --- | --- | --- |
| `TELEMETRY_SOURCE_MODE` | `ingest` | Enables `POST /api/telemetry`, disables static sample JSON and macOS collection. (Also defaulted in `Dockerfile`.) |
| `TELEMETRY_INGEST_API_KEY` | `<strong-random-secret>` | Server-side secret expected in the `X-API-Key` header for `POST /api/telemetry`. Set via Render dashboard only; never commit to Git. |

Optional Render variables (defaults already set):

- `PORT`: Set automatically by Render (defaults to `8080` locally).
- `SERVER_ADDRESS`: Defaults to `0.0.0.0`.

> Do **not** set `TELEMETRY_PUSH_ENABLED=true` or `TELEMETRY_SOURCE_MODE=macos` on Render.

### Health Check Details

Render should probe `GET /api/health` ([HealthController.java](src/main/java/com/telemetry/networkmonitor/controller/HealthController.java)).

- Returns HTTP `200 OK` without requiring `X-API-Key`.
- Reports `"status": "UP"`, `"sourceMode": "ingest"`, `"loadedDevices"`, and `"activeAlerts"`.
- Returns `200 UP` immediately on startup even when `loadedDevices` is `0` before the first MacBook push arrives.
- If no MacBook sample arrives within 45 seconds, `/api/devices` clears the active snapshot while preserving up to 60 samples in `/api/history`.

## 2. Local MacBook Configuration (Collector + HTTPS Push Sender)

Run the application locally on your MacBook on default port `8080` with `macos` mode and push enabled:

```bash
export TELEMETRY_SOURCE_MODE=macos
export TELEMETRY_PUSH_ENABLED=true
export TELEMETRY_PUSH_URL="https://<your-render-service>.onrender.com/api/telemetry"
export TELEMETRY_INGEST_API_KEY="<same-strong-random-secret>"

./mvnw spring-boot:run
```

### MacBook Environment Variables

| Variable | Value | Purpose |
| --- | --- | --- |
| `TELEMETRY_SOURCE_MODE` | `macos` | Runs local `MacOsTelemetryScheduler` every 10 seconds (default in `application.properties`). |
| `TELEMETRY_PUSH_ENABLED` | `true` | Enables asynchronous HTTPS pushing to Render (defaults to `false`). |
| `TELEMETRY_PUSH_URL` | `https://<your-render-service>.onrender.com/api/telemetry` | Remote ingest endpoint. HTTPS is required for non-localhost hosts; `http://localhost:...` is permitted only for local testing. |
| `TELEMETRY_INGEST_API_KEY` | `<same-strong-random-secret>` | Sent only in the `X-API-Key` request header (never logged). |

## 3. Local Verification (Optional)

Run the application in local `ingest` mode on port `8080`:

```bash
export TELEMETRY_SOURCE_MODE=ingest
export TELEMETRY_INGEST_API_KEY="local-dev-secret"
./mvnw spring-boot:run
```

Then verify health:

```bash
curl -i http://localhost:8080/api/health
```
