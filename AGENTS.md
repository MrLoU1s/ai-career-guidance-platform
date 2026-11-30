# AGENTS.md — AI Career Guidance Platform (code repository)

Entry point for any AI agent working in this repository (Claude Code, Codex,
Cursor, Copilot, Gemini CLI, Antigravity). This is a signpost, not the rulebook:
the rules live in the documentation repository and are linked below. Explicit
instructions from Muiyuro in chat override this file.

Every command here has actually been run against this repository and is
confirmed working — nothing aspirational (documentation repo, Decision 26).
Run from the repository root unless noted.

---

## 1. What this repository is

The implementation of a Strathmore University BSc ICS capstone: *An AI Career
Guidance Platform for Personalised, Accessible Career Support Across Kenyan
Universities*. Public for assessment, all rights reserved. Version 2 (Decision 90) is branch `v2`; version 1, with
Gemma running on the same server, is the tag `v1-local-gemma`.

The **documentation** — proposal, Chapter 4 design, Chapter 5 write-up, and
every binding decision — lives in a separate repository:

    C:\Users\Muiyuro\Documents\Strathmore_University\Year 4.1\ICS Project

Deployed at `https://careers.stream.sarl` (Oracle Cloud instance
`careerguidance-v2`, 2 OCPU / 12 GB, `/opt/careerguidance`), reached through a
Cloudflare Tunnel: no port but SSH is open, and the reserved IP
`132.145.67.147` is for SSH only. The version 1 instance (`careerguidance`)
stays stopped and is not changed.

## 2. Before writing any code

This project does **not** design as it builds. The behaviour of every feature
was specified first, and the specification is authoritative over anything an
agent would otherwise infer. Read, in the documentation repository:

1. **`Documentation/Decisions/CLAUDE.md`** — the project constitution. Locked
   stack, 38 numbered decisions, Hard Rules, known issues, environment gotchas.
   Despite the filename it binds every agent.
2. **`Documentation/Proposal/07-Chapter4-.../sources/chapter-4-system-analysis-and-design.md`**
   — §4.2 holds FR-01…FR-11, NFR-01…NFR-11, DR-01…DR-08, IR-01…IR-06, and each
   FR is specified with its **actor, trigger, inputs, rules, exact output, exact
   non-output, exceptions, non-features and acceptance test** (Decision 27).
   §4.3.1 holds the use-case descriptions with their alternate flows.
3. **`Documentation/Decisions/design-system.md`** — before any frontend work.
   Four looks, Warm (the default: sand paper tones and one deep green for what can be pressed), Plain
   (neutral greys and `#0066CC`), Cool and High contrast, each in light and dark following the device unless the
   student chooses in Settings, with twelve accents that change only what can be pressed (Decisions 128, 129, 132 and 147;
   §27 holds the redesign's values and §30 the field hues, which are content colour and never say "press", the glass
   material of the bars, the heading scale and the six newer accents; the product is **TunzaCV**); red only for errors, clay for destruction; the system
   font on Apple devices and Inter elsewhere, or the typeface the student chose; every value a token, the colours
   in `frontend/src/palettes.css` and the rest in `frontend/src/index.css`, and every pair of colours checked for
   contrast in each look. Tailwind's default palette stays removed.
4. **`Documentation/Decisions/session-state.md`** — where the work stands.
5. **`Documentation/Proposal/Working-Docs/intelligent-assistant-design.md`** —
   before any work on the chat, interview practice or the assistant's flows.
   Decision 64 makes it the design record and build checklist for the
   intelligent assistant; it stands in for FR-03's and FR-06's text where they
   differ, until Chapter 4 is rewritten after the build.
6. **`Documentation/Proposal/Working-Docs/v2-revamp-plan.md`** — version 2
   (Decision 90, 2026-10-26): the plan, design record and sprint checklist.
   Read its §0 and your sprint first for any v2 work; from the sprint that
   changes something, it wins over items 1 to 5 for that thing.

**The non-output lines are as binding as the output lines.** FR-04, for example,
forbids showing similarity scores, percentages, fit labels, match explanations,
a save control or a history view. Several of those were drawn once, caught, and
cut (Decision 21). A control added because it seems natural is scope creep
unless a requirement covers it.

## 3. Locked stack — a change needs a decision-log entry first

| Layer | Technology |
|---|---|
| Backend | Spring Boot 4 (Java 21), REST, JWT, Spring Data JPA |
| Frontend | React + Tailwind (Vite); served as a production build by Caddy |
| Model | A hosted model through Fireworks AI (Decision 90): DeepSeek V4.1 Flash pinned to its dated snapshot, chosen per use in `app.llm.models` — never a local model, never another provider without a decision |
| Embeddings | `nomic-embed-text`, local via Ollama (nothing else runs in Ollama) |
| ML service | Python FastAPI (sentence-transformers + scikit-learn) |
| Database | PostgreSQL 18 + pgvector, Flyway migrations |
| Edge | Cloudflare (DDoS, TLS, cache), reached through a Cloudflare Tunnel; Caddy is the origin's router and file server |
| Mail | Mailpit in development, Resend in deployment |
| Sign-in | The platform's own passwords and emailed six-digit codes; Google sign-in (Decision 134) as a named party **for sign-in only**: the server asks Google for `openid email profile`, reads the email and the name, and sends Google nothing about the student |

**Explicitly out of scope:** fine-tuning, multi-agent orchestration, WebSocket,
and any cloud LLM call other than Fireworks AI (Decision 90, which lifted the
earlier exclusion for that provider only). Google is used to sign a student in and for
nothing else (Decision 134): no Google model, storage or analytics. Redis is not added; Decision 64(e)
says when to revisit it (a backend of more than one instance). **Token streaming over
Server-Sent Events is in scope** (Decision 64, superseding Decision 2 and
NFR-10): plain HTTP through the same origin and Caddy. It is one assistant whose
model chooses its server-side tools in a bounded loop (Decision 92: at most four
rounds a turn), beside the flows that keep their own steps, which is not multi-agent.
Web search goes only to Tavily's search API (Decision 90(i)), trusted sites first;
Context7 and MCP are not used in the product.

---

## 4. Build

    docker compose build backend
    docker compose build recommender
    docker compose build caddy

`caddy` is the image that carries the frontend's production build (the multi-stage
`frontend/Dockerfile`, target `web`); the Vite dev server is the same file's target
`dev` and is built with `docker compose build frontend` under `COMPOSE_PROFILES=dev`.

First-time builds pull base images and resolve dependencies over the network;
on a slow connection `recommender`'s `pip install` can time out — its Dockerfile
already passes `--timeout=100 --retries=8`.

## 5. Run

    docker compose up -d

Which services run is `COMPOSE_PROFILES` in `.env` (Decision 90): `dev` on a development machine
(`db`, `backend`, `recommender`, `ollama`, `caddy`, plus the Vite `frontend` and Mailpit `mail`; set
`FRONTEND_MODE=dev` so Caddy proxies to the dev server) and `server` on the instance (the same five plus
`cloudflared`; Caddy serves the build). Use `up -d` rather than `restart` after a machine or
instance stop — `restart` only touches containers that already exist.

`SITE_ADDRESS` must never be empty. `:80` locally and on the server too, where Cloudflare
holds the certificate and the tunnel delivers plain HTTP (a hostname there makes Caddy chase
a certificate it cannot get and redirect in a loop); the domain only for a deployment
without Cloudflare. Set-but-empty makes Caddy misread its config and restart-loop (gotcha T19).

## 6. Verify

    bash scripts/health-check.sh

Seven probes (which seven depends on the profile: on the server the last are the tunnel
and the public address answering through Cloudflare), one shared deadline, non-zero exit on any failure. It fails fast
with one clear line if the Docker engine is down. `--no-wait` for a single
attempt; `HEALTHCHECK_TIMEOUT` to change the budget.

**Verify the effect, never the startup log.** A missing Spring Boot starter
produces *no* warning at all, because there is no autoconfiguration present to
complain. This has cost time twice — Flyway silently never ran, and
`spring-boot-starter-mail` was absent while the `SPRING_MAIL_*` variables sat
correctly in Compose (gotcha T24). Individual checks:

    docker compose ps
    curl http://localhost:8080/actuator/health
    curl http://localhost:8000/health
    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance -c "\dx"

The development mail inbox is at `http://localhost:${MAILPIT_UI_PORT}` — mail
sent in development lands there and goes nowhere near a real address.

Ports above match this machine's own `.env` (5432 and 11434 are held by native
PostgreSQL and Ollama installs here, so `db`/`ollama` are remapped to 5433 and
11435) — check your own `.env` before reusing them literally. `APP_LLM_API_KEY`
(a Fireworks key) must be set for the assistant to answer; the backend starts without
it and says so in the log.

## 7. Deploy

    ssh opc@132.145.67.147
    cd /opt/careerguidance && git pull && docker compose up -d --build
    bash scripts/health-check.sh

`cd` first, always: `docker compose` fails with "no configuration file provided"
from any other directory, which is easy to hit after an SSH drop (gotcha T17).
Long builds should be detached — `nohup docker compose build >
build.log 2>&1 &` — so a dropped connection cannot kill them (T18). The full
procedure each sprint deploys by (read the server, back up, pull, rebuild detached,
health check, verify by effect) is in `RUNBOOK.md`, with how the server's `.env` is
written (`scripts/server-env.sh`) and what only Muiyuro pastes into it.

**Never edit a file in place on the server.** The Vite `allowedHosts` fix was
made that way once; the repository and the deployment diverged, a fresh clone
would have answered 403 to every request, and it breaks DR-05 and Chapter 5's
reproducibility claim (known issue K10). Fix it here, commit, pull there.

## 8. Conventions that bind code

- **Secrets.** `.env` is git-ignored and exists only on each machine.
  `.env.example` carries names, never values. No key, password or token is ever
  committed, pasted into a chat, or written into a report.
- **Same origin.** The frontend calls relative paths (`/api/...`). Caddy routes
  `/api/*` to the backend and everything else to the frontend, so CORS cannot
  arise. Never compile an absolute backend URL into the frontend.
- **Migrations.** Schema changes are Flyway SQL files in
  `backend/src/main/resources/db/migration`, never `ddl-auto`.
- **Model client injectable.** CI must be able to stub it — no test calls Fireworks
  or Tavily, and none depends on a running Ollama (the encoder is stubbed too).
- **Nothing identifying leaves the server.** Every message to the hosted model passes
  `OutboundRedactor` (emails, phone numbers, identity numbers, a CV's contact lines),
  inside `ChatCompletions`, the one door text leaves through; the student's name is
  never sent. Call the model only inside `LlmCall.as(use, userId, …)` so the right
  model is chosen, the student's budget is charged and `llm_usage` is written.
- **Generation is bounded** (NFR-11, Decisions 38 and 90): one in flight per
  authenticated student, a global limit and a small bounded queue (settings, 16 and
  32 to start), a fast explicit failure when full, a per-student and a global daily
  token budget counted from `llm_usage`, and time limits of 60 s (chat) and 180 s
  (CV review). A student who has not agreed to the current consent statement
  (`User.CONSENT_VERSION`) is refused the model.
- **Answers come in tiers and never guess a Kenyan fact** (Decision 92, superseding
  FR-03's refusal): the knowledge base first; for an in-scope question it does not
  cover, a web search, trusted sites first, labelled "From the web" and cited `[Wn]`;
  a general idea from the model's own knowledge. A Kenya-specific figure (a fee, a
  grade or cut-off, pay) with no marker is taken out by `AnswerChecks`, and a pay
  question whose answer cites nothing gets the fixed reply. Distress still makes **no
  model call** (`InputScreen`).
- **Tools act only on the caller.** Every tool in `AssistantToolbox` reads the
  student the turn took from the token; no tool takes a student as an argument, a
  tool that proposes a change only shows a card, and after a web search in the same
  turn no change is proposed at all. Only a masked query the model wrote is sent to
  Tavily.
- **Personal data is runtime-only** (DR-04, DR-08): it never trains anything,
  and a purge must leave the curated artifacts intact.

## 9. A feature is done when

1. Its behaviour matches the §4.2 specification, including the non-output lines.
2. Tests cover the acceptance test named in that specification, plus the
   exceptions it lists — not only the happy path.
3. `bash scripts/health-check.sh` passes 7/7 and CI is green.
4. Anything that deviates from the approved design is written up, because
   Chapter 5 must record material deviations and justify them.
5. Any new environment variable is in `.env.example` **by name** and in the
   runbook.
6. A change a student can see updates the platform guide,
   `datasets/knowledge-base/documents/platform-guide.md`, in the same change
   (Decision 81(d)): the assistant answers questions about the platform from
   it, so a stale section tells students something false. The guide then needs
   the documentation repository's `Resources/Datasets/tools/validate_kb.py` to
   pass and a new knowledge-base version.

## 10. Regenerate the frontend lockfile

Only after changing `frontend/package.json`:

    docker run --rm -v "<absolute-path-to-repo>/frontend:/app" -w /app \
      node:24-alpine npm install --package-lock-only

## 11. Tear down

    docker compose down -v

`-v` also removes the `pgdata` volume — real data loss, use deliberately.
