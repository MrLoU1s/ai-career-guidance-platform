# Runbook — operating the deployed instance

Day-to-day operation of the Oracle deployment. Written for a human, not an agent
(`AGENTS.md` holds the verified command set).

Server: Oracle Cloud, VM.Standard.A1.Flex, 4 OCPU / 24 GB, Oracle Linux 9.
Project directory on the server: `/opt/careerguidance`.

---

## Starting the instance after it has been stopped

**1. Start it in the console.** Compute → Instances → your instance → **Start**.
Wait until the state reads **Running**.

**2. Find the public IP.**

- If the IP is **reserved**, it never changes — use the one you already know.
- If it is **ephemeral**, it changes on every stop/start, so read it from the
  instance page each time.

**3. Connect, from Git Bash on the laptop:**

```
ssh -i "/c/Users/Muiyuro/Downloads/ssh-key-2026-09-20.key" opc@<PUBLIC_IP>
```

Your prompt becomes `opc@...` — everything after this runs on the server.

**4. Check whether the stack came back on its own.**

```
cd /opt/careerguidance
docker compose ps
```

Every service carries `restart: unless-stopped`, so the six containers should
already be running. If they are not:

```
docker compose up -d
```

**5. Verify.**

```
bash scripts/health-check.sh
```

Expect `Passed: 6 / 6`. Anything less, check that one service's logs:

```
docker compose logs --tail=50 <service>
```

## Stopping it

Console → your instance → **Stop**. Data survives: the boot volume, the model in
`/opt/ollama` and the `pgdata` volume all persist.

Stopping is preferable to leaving it running and idle — Oracle reclaims idle
Always Free compute, and the exact policy is worth re-checking in their current
documentation rather than assumed.

## Pulling code changes

This is the **only** thing the GitHub deploy key is used for. It plays no part in
starting or running the stack.

```
cd /opt/careerguidance
git pull
docker compose up -d
```

**Check `.env.example` after a pull.** It is version-controlled and `.env` is not,
so a change that introduces a new variable arrives with the example but not with
your live file. Compare them:

```
diff <(cut -d= -f1 .env.example | sort -u) <(cut -d= -f1 .env | sort -u)
```

Anything listed only on the left is missing from `.env`. A missing variable does
not always fail loudly — Compose substitutes an empty string, and a service may
start and then misbehave.

If the change touched a `Dockerfile`, source code or a dependency file, rebuild
first — and detach it, because builds outlive a dropped SSH session:

```
nohup docker compose build > build.log 2>&1 &
tail -f build.log
docker compose up -d
```

`Ctrl+C` stops the watching, not the build. Reattach with `tail -f build.log`.

## Sign-in secrets and the first administrator (Sprint 1a)

Three variables arrived with Sprint 1a (FR-01, Decision 41). The backend **will not
start** without `JWT_SIGNING_KEY`: it fails at startup with a message naming the
variable, rather than inventing a key of its own.

```
# on the server, in /opt/careerguidance
echo "JWT_SIGNING_KEY=$(openssl rand -base64 32)" >> .env
echo "ADMIN_EMAIL=<the administrator's address>" >> .env
echo "ADMIN_INITIAL_PASSWORD=<8-64 characters>" >> .env
docker compose up -d backend
docker compose logs backend | grep "first administrator"
```

- **`JWT_SIGNING_KEY`** signs every sign-in token. Anyone holding it can forge a
  token for any account, so it lives only in `.env`. Changing it signs everyone out.
  Use a different key on the server from the one on the laptop.
- **`ADMIN_EMAIL` / `ADMIN_INITIAL_PASSWORD`** create the first administrator, and
  only when no administrator exists yet. Look for *"Created the first administrator
  account from the environment"* in the log.
- **Then delete `ADMIN_INITIAL_PASSWORD` from `.env`.** It is used exactly once;
  leaving it there keeps a live administrator password in a file for no reason. The
  account keeps working without it. Removing the line does not remove the account.
- Administrator passwords cannot be recovered by email (FR-11 is student-only). If
  the administrator password is lost, delete that one row and let the next start
  recreate it from the variables:
  `docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance -c "DELETE FROM users WHERE role = 'ADMINISTRATOR';"`
  then set `ADMIN_INITIAL_PASSWORD` again and `docker compose up -d backend`.

## Registration and password-recovery mail (Sprint 1a)

Two more variables (FR-11, FR-12). The backend **will not start** without
`APP_BASE_URL` or `MAIL_FROM`.

```
echo "APP_BASE_URL=https://stream.sarl" >> .env
echo "REGISTRATION_EMAIL_DOMAINS=strathmore.edu" >> .env
```

- **`APP_BASE_URL`** is where every emailed link points. It is fixed here on
  purpose: links are never built from a request's `Host` header, which anyone can
  forge. Locally it is `http://localhost:<HTTP_PORT>`.
- **`REGISTRATION_EMAIL_DOMAINS`** limits who can register (comma-separated,
  exact domains). Leave it empty only if registration should be open to anyone.
- At most 3 messages per account per hour and 80 a day in total, below Resend's
  100-a-day free tier. Hitting the daily cap is logged, without any address.

**Sending through Resend (task 5.11).** Set `SMTP_HOST=smtp.resend.com`, `SMTP_PORT=587`, `SMTP_USERNAME=resend`,
`SMTP_PASSWORD` to a sending-only API key, and `MAIL_FROM` to an address at the verified sending domain
(`no-reply@send.stream.sarl`). The backend negotiates STARTTLS by itself and checks the certificate; the settings
are in `application.yml`, so no per-server property is needed.

- **Use port 587, never 465.** Port 465 expects TLS from the first byte and this mailer does not speak that. Before
  2026-09-30 a send to 465 held its connection open for ever without a word in the log (gotcha T32); every wait now
  has a limit, so the same mistake fails within seconds and logs *"An account message could not be sent"* with only the
  exception type.
- **Prove it by its effect, not by the absence of an error.** A message must appear in Resend's **Emails** page.
  From the server, this shows whether the backend is holding a connection open to the relay
  (`docker exec careerguidance-backend-1 sh -c 'cat /proc/net/tcp'`, remote port `01D1` for 465 or `024B` for 587,
  state `01`); an idle one that outlives a send is a hung send.
- **Resend accepting a message is not the same as a mailbox receiving it.** Its Emails page shows *Delivered*,
  *Delayed*, *Bounced* or *Suppressed* for each message; a brand-new sending domain may be filed as spam at first.

## The knowledge base (Sprint 1b)

The backend reads the curated datasets from the repository's `datasets/` folder,
mounted read-only at `/app/datasets` (`APP_DATASETS_DIR`), and reaches the model
server as `http://ollama:11434` (`APP_OLLAMA_BASE_URL`). Both are fixed in
`docker-compose.yml`, not `.env`, because they are the same on every machine.
The retrieval configuration - encoder, chunking, k, threshold - comes from
`datasets/curation-rules.json` and is never set anywhere else.

On start the backend brings `kb_passages` up to the documents' `kb_version`. If it
is already current it logs *"Knowledge base 0.3.3 already loaded: 333 passages"*
and does nothing. If not, it embeds every passage with `nomic-embed-text`, which
must be pulled into the Ollama store (`ollama list`), and replaces the table in
one transaction: about a minute on the development machine. A failure is logged
as *"Knowledge-base import failed; kb_passages left unchanged"* and the backend
stays up. Verify the effect, not the log line (gotcha T24):

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance \
      -c "SELECT count(*), min(provenance->>'kb_version') FROM kb_passages"

## What the knowledge base is missing: the gap log (design record item X3)

Under an answer built from documents a student can press "Helpful" or "Not helpful". The vote is kept with the answer, and a "Not helpful", like every question the knowledge base did not cover, adds one to `gap_log`: a count for each day, kind (`NOT_COVERED` or `UNHELPFUL`), topic (a document category, or `none`) and knowledge-base version. The table holds no user and no text, so nothing in it can lead to a person, and FR-10 does not touch it. No screen shows it (item J5 is not built); read it with SQL:

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance \
      -c "SELECT kind, topic, sum(count) AS total FROM gap_log GROUP BY 1, 2 ORDER BY total DESC"

A topic that keeps coming back as `NOT_COVERED`, or with many `UNHELPFUL` votes, is where to add documents next.

## The Strathmore pilot of the interest check (Decision 89)

The interest check has a second part (task cards from KeSCO-2022). Its answers are kept with the student's scores and are deleted with
them. Separately, the researcher can run an anonymous pilot. It is **off**: `INTEREST_PILOT_ENABLED` in `.env` is unset, so Compose
passes `false` (`app.interest.pilot.enabled`). To run a cohort, set `INTEREST_PILOT_ENABLED=true` and recreate the backend
(`docker compose up -d backend`). The end of the check then shows an unticked box, *"Add my answers, without my name or email, to the
Strathmore pilot of this check. Once added they cannot be withdrawn, because they cannot be linked to me."* A ticked box adds one row to
`interest_pilot_responses`: a random key, the Monday of the week, the instrument, the 30 answers and the task-card answers, and nothing
else (no user, no exact time, no career tick). No screen shows the table. When the cohort has finished, turn the setting off again, then
read the aggregate (alpha per scale with its 95% interval, the correlations of the six scales, cards asked, the Finish-now share and each
card's Not-sure rate; no row is printed):

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance --csv \
      -c "SELECT array_to_string(item_answers, ' ') AS items, card_answers::text AS cards FROM interest_pilot_responses" \
      | python -I scripts/interest-pilot-export.py

FR-10's purge of every student empties the table too; deleting one student cannot, because no row says whose it is.

## Tuning the model for the CPU (task 5.13, item B1)

Decision 50's first option. `docker-compose.yml` sets `OLLAMA_NUM_PARALLEL=1` on the `ollama` service (the backend
generates one answer at a time, so no context memory is split across idle slots), and the backend tells Ollama how many
CPU threads to use (`app.generation.num-thread`), which should equal the machine's physical cores. Compose passes
`${GENERATION_NUM_THREAD:-4}` - 4 is the deployed instance's Ampere cores, so **the server needs no line in `.env`**. A
development machine with another core count sets `GENERATION_NUM_THREAD` in its own `.env` (`0` sends nothing and
leaves the choice to Ollama). Flash attention and a q8_0 KV cache were tried on the development laptop and left out:
together with the rest they were slower on all five questions (design record, Part 16, B1). They can be tried again on
the server at the settings freeze by adding `OLLAMA_FLASH_ATTENTION=1` and `OLLAMA_KV_CACHE_TYPE=q8_0`.

The chat answers, the start-up warm-up and CV reviews all send the same thread count and context window. They must:
Ollama reloads the model when a request's load options differ from the loaded model's (82 s measured), and the first
question after that would pay it. After changing any of these settings, recreate the containers
(`docker compose up -d --build backend ollama`); the model reloads once, then stays loaded.

## Things that will catch you

- **`docker compose` only works from `/opt/careerguidance`.** Run it anywhere else
  and it reports *"no configuration file provided"* and does nothing. Easy to hit
  after reconnecting, since SSH drops you in your home directory.
- **`.env` lives only on the server.** It is git-ignored by design, so it never
  arrives with a `git pull` and never leaves in a `git push`. If the instance is
  ever rebuilt, it is recreated by hand.
- **The model is not in the container.** It sits in `/opt/ollama` on the host and
  is bind-mounted in. Removing or recreating the Ollama container does not touch
  the 9 GB download.
- **Disk.** The root filesystem was grown from 30 GB to 103 GB because the model
  plus images filled it. If it ever fills again, growing the volume needs a kernel
  rescan *before* `sudo /usr/libexec/oci-growfs -y` — growfs alone does nothing,
  because the kernel still sees the old size.

## Not yet configured

- No ports are open beyond the server itself — no VCN ingress rules, no `firewalld`
  changes. The stack answers on loopback only.
- No TLS and no domain.
- Mail is the in-stack Mailpit catcher; Oracle Email Delivery is not wired up.
