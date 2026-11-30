# TunzaCV: an AI career guidance platform for Kenyan university students

Code for a Strathmore University BSc Informatics and Computer Science capstone,
*An AI Career Guidance Platform for Personalised, Accessible Career Support for
Kenyan University Students*. The platform is live at
[careers.stream.sarl](https://careers.stream.sarl).

The documentation (proposal, design, evaluation and the final report) is kept in a
separate repository and is submitted as the project report.

## What it does

- **Guidance chat.** An assistant that answers career questions from a curated
  knowledge base, cites its sources, and falls back to labelled web search for
  questions the knowledge base does not cover.
- **Career recommendations.** Careers from a curated dataset ranked against the
  student's own profile, with a reason for each on request.
- **Interest check.** A short adaptive check that feeds the recommendations.
- **CV coaching and CV building.** Feedback on a CV against a job description, and
  a CV built from the student's own record, downloadable as PDF or Word.
- **Interview practice.** Questions drawn from the student's field, with feedback
  on each answer.
- **My record and memory.** What the platform keeps about a student is visible,
  editable and deletable by the student.

## How it is built

| Part | Technology |
| --- | --- |
| `backend` | Spring Boot 4 (Java 21), REST, JWT, Spring Data JPA, Flyway |
| `frontend` | React and Tailwind CSS (Vite); a production build served by Caddy |
| `recommender` | Python FastAPI service |
| `db` | PostgreSQL 18 with pgvector |
| `ollama` | Local embeddings only (`nomic-embed-text`) |
| `caddy` | Routes `/api` to the backend and everything else to the front end |
| `cloudflared` | Cloudflare Tunnel to the public site (deployment only) |
| `mail` | Mailpit, which catches outgoing mail in development |

Text generation goes to a hosted model through Fireworks AI (DeepSeek V4.1 Flash),
web search to Tavily, and deployed email to Resend. `datasets/` holds the curated
careers dataset and the knowledge base with the provenance of every source.

## Running it

1. Install Docker Desktop and confirm it is running: `docker info`.
2. Copy `.env.example` to `.env` and fill in every value. Pick ports that are free
   on your machine. Generation and web search need API keys of your own
   (`APP_LLM_API_KEY`, `APP_WEBSEARCH_API_KEY`).
3. Set `OLLAMA_MODELS_HOST_PATH` to an existing Ollama models directory so the
   container reuses models you have already pulled.
4. Start it:

```
docker compose up -d
docker compose ps
```

`RUNBOOK.md` describes deployment, backups and day-to-day operation, and
`AGENTS.md` lists the build and test commands that have been run against this
repository. Continuous integration (`.github/workflows/ci.yml`) builds and tests
every push.

## Branches and tags

- `main` is the release branch.
- `v2.0-evaluated` marks the commit the November 2026 evaluation was run against.
- `v1-local-gemma` is version 1, which ran a local model on the same server.

## Access and licence

This is academic work. It is public so that it can be read and assessed. It is
**not** released under an open-source licence: all rights are reserved, and
publishing it here grants no permission to reuse, redistribute or adapt it.

Third-party components keep their own licences, and the sources of the datasets are
recorded, with their terms, in `datasets/sources.csv`.
