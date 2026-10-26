# AI Career Guidance Platform

Capstone project code (backend, frontend, ML recommender). Project
documentation lives in a separate repository; see its `CLAUDE.md` and
`implementation-plan.md` for the full context this code serves.

Version 2 (Decision 90): text is written by a hosted model through Fireworks AI, and the platform runs on its own subdomain behind a
Cloudflare Tunnel. Version 1, with Gemma running on the same server, is the git tag `v1-local-gemma`.

## Services

Which of these run is chosen by `COMPOSE_PROFILES` in `.env`: `dev` on a development machine, `server` on the deployed instance.

| Service | Technology | Health check |
| --- | --- | --- |
| `db` | PostgreSQL 18 + pgvector | `pg_isready` |
| `backend` | Spring Boot, Java 21 | `GET /actuator/health` |
| `recommender` | FastAPI, Python | `GET /health` |
| `frontend` (profile `dev`) | React + Tailwind CSS (Vite dev server) | `GET /` |
| `ollama` | Ollama - serves the embedding model, nomic-embed-text, only | `ollama list` |
| `mail` (profile `dev`) | Mailpit - catches outgoing mail, web inbox | `GET /` on the UI port |
| `caddy` | Caddy - routes `/api` to the backend and serves the frontend (the production build, or the dev server when `FRONTEND_MODE=dev`) | `GET /` |
| `cloudflared` (profile `server`) | The tunnel to Cloudflare, the only way in on the server | `cloudflared tunnel ready` |

In development mail stays inside the deployment, so no message leaves the
machine. Point `SMTP_HOST` and `SMTP_PORT` at a real relay to send
externally; no code change is needed. Answers come from the hosted model, so
`APP_LLM_API_KEY` must be set for the assistant to work.

## Setup

1. Install Docker Desktop and confirm it is running: `docker info`.
2. Copy `.env.example` to `.env` and fill in real values for every variable.
   Pick ports that are actually free on your machine - a native PostgreSQL
   or Ollama install commonly already holds 5432 and 11434.
3. Set `OLLAMA_MODELS_HOST_PATH` to an existing Ollama models directory
   (e.g. `C:\Users\<you>\.ollama` on Windows, `~/.ollama` on Linux/macOS) so
   the container reuses an already-pulled `nomic-embed-text`; otherwise pull it
   once with `docker compose exec ollama ollama pull nomic-embed-text`.
4. On a development machine set `COMPOSE_PROFILES=dev` and `FRONTEND_MODE=dev`,
   and put a Fireworks key in `APP_LLM_API_KEY` (`.env.example` explains each).

## Run

```
docker compose up -d
docker compose ps
```

## Verify

```
curl http://localhost:<BACKEND_PORT>/actuator/health
curl http://localhost:<RECOMMENDER_PORT>/health
curl http://localhost:<FRONTEND_PORT>/
docker exec <db-container-name> psql -U <POSTGRES_USER> -d <POSTGRES_DB> -c "\dx"
```

The last command should list `vector` among the installed extensions -
confirming the backend's baseline Flyway migration ran.

## Notes

- No application features are implemented yet; Sprint 1 (conversational
  interface + retrieval pipeline) is the next task.
- `.env` is git-ignored. Never commit real credentials.
- The `db` service's data volume mounts at `/var/lib/postgresql`, not
  `/var/lib/postgresql/data` - the PostgreSQL 18 image manages its own
  version-specific subdirectory beneath that mount.

## Access and licence

This is private academic work: a Strathmore University BSc Informatics and
Computer Science capstone. It is **not** released under an open-source
licence, and hosting it here grants no permission to reuse, redistribute or
adapt it.

Access is granted on request to the supervisor and examiners. This statement
is the access statement the Semester II guide accepts in place of a licence
for a private repository.

Third-party components keep their own licences. When the curated careers
dataset moves here at Sprint 1, O\*NET-derived content carries an attribution
and modification-statement requirement, which will be recorded in a `NOTICE`
file beside the data.
