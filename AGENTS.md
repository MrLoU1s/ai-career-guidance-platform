# AGENTS.md — AI Career Guidance Platform (code repository)

Commands below have actually been run against this repository and confirmed
working (per the documentation repo's Decision 26) — nothing aspirational.
Run from the repository root unless noted.

## Build

    docker compose build backend
    docker compose build recommender
    docker compose build frontend

First-time builds pull base images and resolve dependencies over the
network; on a slow connection `recommender`'s `pip install` can time out —
its Dockerfile already passes `--timeout=100 --retries=8` for that.

## Run

    docker compose up -d db backend recommender frontend

`ollama` is started separately — its resource measurement against Decision
29(a)'s rule is a deliberate, distinct step, not routine bring-up.

## Verify

    docker compose ps
    curl http://localhost:8080/actuator/health
    curl http://localhost:8000/health
    curl -o /dev/null -w "%{http_code}\n" http://localhost:5173/
    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance -c "\dx"

Ports above match this machine's own `.env` (5432 and 11434 were already
held by native PostgreSQL/Ollama installs, so `db`/`ollama` are remapped to
5433/11435 here) — check your own `.env` before reusing these literally.

## Regenerate the frontend lockfile

Only needed after changing `frontend/package.json`:

    docker run --rm -v "<absolute-path-to-repo>/frontend:/app" -w /app node:24-alpine npm install --package-lock-only

## Tear down

    docker compose down -v

`-v` also removes the `pgdata` volume — real data loss, use deliberately.
