# GalleryMind AI Backend (`:backend`)

Optional, self-hosted **Kotlin + Ktor + SQLite** backend providing:
- Anonymous device registration with signed **HMAC-SHA256 bearer tokens** (`POST /api/v1/auth/device`)
- Bidirectional last-write-wins sync for tasks & events (`POST /api/v1/sync`)
- Authenticated CRUD for `/api/v1/tasks` and `/api/v1/events`
- Consent-gated AI analysis proxy (`POST /api/v1/ai/analyze`) with **server-side ContextGuard PII redaction** (OTPs, PAN IDs, Aadhaar IDs, Luhn-valid payment cards, UPI/IFSC) and optional Google Gemini API integration — **falls back to deterministic NLP automatically when `GEMINI_API_KEY` is unset!**
- Server-side schedule conflict detection (`POST /api/v1/ai/conflicts`)
- Sliding-window per-client rate limiting, payload size cap (256 KB), security headers, parameterized SQL only

## Run Locally

```bash
# Windows
gradlew.bat :backend:run

# macOS / Linux
./gradlew :backend:run
```

Server starts on `http://0.0.0.0:8080`. From the Android emulator, connect to `http://10.0.2.2:8080` in **Profile → Settings → Cloud Sync & Optional AI Backend**.

## Run with Docker

```bash
# Build Docker image
docker build -t gallerymind-backend -f backend/Dockerfile .

# Run container
docker run -d -p 8080:8080 --name gallerymind-backend gallerymind-backend
```

## Environment Variables

See [.env.example](.env.example) (never commit real secrets or API keys).

- `PORT` (default `8080`)
- `HOST` (default `0.0.0.0`)
- `SQLITE_DB_PATH` (default `data/gallerymind_backend.db`)
- `BACKEND_TOKEN_SECRET` (recommended: 32+ random bytes; ephemeral secret generated if omitted)
- `GEMINI_API_KEY` (optional; leave empty for free local NLP fallback)
- `GEMINI_MODEL` (default `gemini-2.0-flash`)
- `RATE_LIMIT_PER_MIN` (default `60`)

## Run Backend Tests

```bash
# Windows
gradlew.bat :backend:test

# macOS / Linux
./gradlew :backend:test
```

