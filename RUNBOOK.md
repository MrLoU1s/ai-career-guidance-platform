# Runbook — operating the deployed instance

Day-to-day operation of the Oracle deployment. Written for a human, not an agent
(`AGENTS.md` holds the verified command set).

Version 2 (Decision 90). Server: Oracle Cloud, `careerguidance-v2`, VM.Standard.A1.Flex, 2 OCPU / 12 GB, Oracle Linux 9, at the
reserved address `132.145.67.147` (SSH only: no port but 22 is open). The platform is `https://careers.stream.sarl`, reached through a
Cloudflare Tunnel. Project directory on the server: `/opt/careerguidance`. Version 1 (Gemma on the same server, `stream.sarl`) is the
git tag `v1-local-gemma` and the old instance `careerguidance`, which stays stopped.

---

## Starting the instance after it has been stopped

**1. Start it in the console.** Compute → Instances → your instance → **Start**.
Wait until the state reads **Running**.

**2. Find the public IP.** It is reserved (`132.145.67.147`) and never changes. It is used for SSH only: the website is reached by
name, through the tunnel, and no DNS record names this address.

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

Every service carries `restart: unless-stopped`, so the containers should
already be running. If they are not:

```
docker compose up -d
```

**5. Verify.**

```
bash scripts/health-check.sh
```

Expect `Passed: 7 / 7`. On the server the seven are the database, backend, recommender, Ollama, Caddy serving the production build,
the tunnel connected, and `https://careers.stream.sarl` answering through Cloudflare. Anything less, check that one service's logs:

```
docker compose logs --tail=50 <service>
```

## Stopping it

Console → your instance → **Stop**. Data survives: the boot volume, the embedding model in
`/opt/ollama` and the `pgdata` volume all persist. While it is stopped the site answers Cloudflare's error page (the tunnel has no
connector).

**Idle reclamation (new in version 2).** Oracle may reclaim an Always Free instance that has been idle for 7 days: CPU below 20% at
the 95th percentile, network below 20%, and, for A1 shapes, memory use below 20%. Without Gemma the first two will be low, so keep
memory use above 20% (2.4 GB of 12 GB): read `free -m` after a quiet week, and if `used` is under about 2.4 GB set a floor on the
backend's heap (`JAVA_TOOL_OPTIONS=-Xms2g`, in `docker-compose.yml`). Record it as a gotcha once observed.

## Deploying a sprint to the server (Decision 90)

The same steps each time. Run on the server, in `/opt/careerguidance`; detach anything long (gotcha T18).

1. **Read the server first.** `git status` (it must be clean: never edit a file on the server, known issue K10), `git log --oneline -1`,
   `docker compose ps`, `free -m`, `df -h /`.
2. **Back up the database.** `mkdir -p ~/backups` once, then
   `docker exec careerguidance-db-1 pg_dump -U careerguidance careerguidance | gzip > ~/backups/before-<sprint>-$(date +%Y%m%d-%H%M).sql.gz`
   (`*.sql.gz` is git-ignored and nothing in it leaves the server). Then `bash scripts/prune-backups.sh`: backups are kept for 30
   days (Decision 112(b); the consent statement, version 7, says so), and the script deletes those older and says how many. The
   daily timer does the same between deploys (section "Backups").
3. **Pull.** `git pull` (the deploy key is read-only). Compare `.env.example` with `.env` (next section).
4. **Rebuild, detached.** `nohup docker compose build > build.log 2>&1 &` then `tail -f build.log`; then `docker compose up -d`.
5. **Health.** `bash scripts/health-check.sh` must read 7 / 7. Then free the build's leftovers: `docker image prune -f && docker builder prune -f`
   (Sprint 3: 2.5 GB of build cache on a root of 30 GB; the root cannot grow without enlarging the boot volume, ledger V-29).
6. **Verify by effect, never by the log** (AGENTS.md section 6): sign in at `https://careers.stream.sarl`; ask a question and watch it
   stream; and read what the model call recorded:
   `docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance -c "SELECT day, use, count(*), sum(tokens_in) AS read, sum(tokens_cached) AS cached, sum(tokens_out) AS written FROM llm_usage GROUP BY 1, 2 ORDER BY 1 DESC, 2"`.
7. **Read memory use against the idle rule** (`free -m`; see "Stopping it").

### The server's `.env`

`scripts/server-env.sh` writes it once: every value that is not secret, and the database password and the signing key generated in
place (never displayed). Four lines are left empty and are pasted by hand, straight after the `=`, with no quotes or spaces:

| Line | Where the value comes from |
|---|---|
| `APP_LLM_API_KEY=` | A Fireworks key made for the server (not the laptop's, so either can be revoked alone) |
| `CLOUDFLARE_TUNNEL_TOKEN=` | Cloudflare, Networking, Tunnels, `careerguidance`, Overview, "Add a replica": the long string starting `eyJ` in the command shown |
| `SMTP_PASSWORD=` | A new Resend API key with "Sending access" for `send.stream.sarl` (the old key is on the stopped instance, and Resend shows a key only once). Delete the old key in Resend once mail works |
| `ADMIN_INITIAL_PASSWORD=` | The password rule (Decision 100(a)): 12 to 64 characters with a lower-case and an upper-case letter, a number and a special character, not a common password and not containing the part of `ADMIN_EMAIL` before the @; the backend refuses to start and says what is missing otherwise. For the first administrator. **Remove the line after the first start** (below) |
| `GOOGLE_CLIENT_ID=` and `GOOGLE_CLIENT_SECRET=` | Google Auth Platform, Clients, "TunzaCV": the client ID (not secret, ends `.apps.googleusercontent.com`) and the client secret (shown in the client's page; Google lets you view it later, and you can add a new one and delete the old if it is ever shown elsewhere). Added for Sprint 8E.8 (Decision 134), which reads them. Both are set with `server-secret.sh` like the four above |

`bash scripts/server-secret.sh NAME` sets one of them from a hidden prompt (`ssh -t -i "/c/Users/Muiyuro/Downloads/ssh-key-2026-09-20.key" opc@132.145.67.147 'cd /opt/careerguidance && bash scripts/server-secret.sh NAME'`), or by hand: the same `ssh`, then `cd /opt/careerguidance && nano .env`; paste with
Shift+Insert, save with Ctrl+O then Enter, leave with Ctrl+X. Never paste a key or token into a chat. If one is ever shown
anywhere but this file, revoke it (Fireworks and Resend: delete the key; Cloudflare: Refresh token) and paste the new one.

Also pull the embedding model once, into the mounted store: `docker compose exec ollama ollama pull nomic-embed-text`.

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
echo "ADMIN_INITIAL_PASSWORD=<12-64 characters, all four types>" >> .env
docker compose up -d backend
docker compose logs backend | grep "first administrator"
```

- **`JWT_SIGNING_KEY`** signs every sign-in token. Anyone holding it can forge a
  token for any account, so it lives only in `.env`. Changing it signs everyone out.
  Use a different key on the server from the one on the laptop.
- **A rejected `ADMIN_INITIAL_PASSWORD` no longer stops the backend** (Decision 154; before that change it did, and the student site was down for ten
  minutes on 2026-11-17). When no administrator exists and the line breaks the password rule (12 to 64 characters, all four kinds, **not a common
  password** with digits, symbols and letter swaps stripped, and **not containing the part of `ADMIN_EMAIL` before the @**), the backend starts
  without an administrator and logs at error level `No administrator account was created: ADMIN_INITIAL_PASSWORD does not meet the password
  rule`, never the value. Look for that line after any change to the password, set a better one (a generated password of 16 or more characters),
  and recreate the backend. To try a password without touching the live backend, start a throwaway copy
  (`docker compose run -d --no-deps --name admin-bootstrap-test backend`), read its log for *Created the first administrator*, then
  `docker rm -f admin-bootstrap-test`. Do not delete the administrator row before the new line is known good.
- **`ADMIN_EMAIL` / `ADMIN_INITIAL_PASSWORD`** (the second only until the first start) create the first administrator, and
  only when no administrator exists yet. Look for *"Created the first administrator
  account from the environment"* in the log.
- **Then delete `ADMIN_INITIAL_PASSWORD` from `.env`.** It is used exactly once;
  leaving it there keeps a live administrator password in a file for no reason. The
  account keeps working without it. Removing the line does not remove the account.
- Administrator passwords cannot be recovered by email (FR-11 is student-only). If
  the administrator password is lost, delete that one row and let the next start
  recreate it from the variables:
  `docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance -c "DELETE FROM users WHERE role = 'ADMINISTRATOR';"`
  then set `ADMIN_INITIAL_PASSWORD` again and `docker compose up -d backend`. Or, without deleting the account, set a new hash by hand: see
  "If the administrator cannot get in" under "The administrator's pages".

## A student's own copy of their data (Decision 154)

Settings, Privacy and data, **Download my data**: one JSON file with everything held about the student (`GET /api/account/data-export`), built
when asked and kept nowhere. It is made from the database's own foreign keys, so it holds exactly the tables a student's deletion removes
(FR-10 rule 8) and a table added for a later feature joins it by itself; `PersonalDataSchemaTest` fails if the two ever differ, and runs every
statement of the copy. Left out of it: the table of hashes of one-time tokens and, in every table, any column that is a hash, a token version or
a vector computed from the student's words. The usage tables are in it as counts. It needs a sign-in from the last 15 minutes (403 with the
words "sign in again first" otherwise) and may be asked for once an hour per student (429; kept in memory, so a restart forgives it). Only the
fact that a copy was made, and its size, is logged. The administrator cannot see or fetch it.

## Backups (Decision 112(b))

Database backups live in `~/backups` on the server and are kept for 30 days: the consent statement (version 7) tells students that a
deleted account's data can remain in one for up to 30 days. `scripts/prune-backups.sh` deletes every file there last changed more
than 30 × 24 hours ago. It runs at each deploy (step 2 above) and every day at 03:30 (server time) from a systemd timer installed
from the repository, once, after the pull that brings it (Sprint 8B):

    sudo cp scripts/systemd/careerguidance-prune-backups.service scripts/systemd/careerguidance-prune-backups.timer /etc/systemd/system/
    sudo systemctl daemon-reload && sudo systemctl enable --now careerguidance-prune-backups.timer
    sudo systemctl start careerguidance-prune-backups.service && journalctl -u careerguidance-prune-backups.service -n 3 --no-pager
    systemctl list-timers careerguidance-prune-backups.timer

The journal's last line is the script's count ("Backups older than 30 days deleted: …"). After a change to either unit in the
repository, copy both again and run `sudo systemctl daemon-reload`; never edit them in `/etc/systemd/system` (known issue K10).

## A student's own account deletion (FR-14; Decision 112(a))

"Delete my account" on the Profile screen locks the account at once and records when it is due, 14 days later
(`app.account.deletion.after` in `application.yml`). While it is locked every token is refused, sign-in with the right password
answers 409 with the date and offers "Restore my account" (`POST /api/auth/restore`), the consent gate refuses the model to it, the
background jobs skip it, and the administrator's account list leaves it out (the personal-data lookup still finds it, with
`deletionDueAt`, and its delete still works at once). A daily job (`app.account.deletion.cron`, 03:00 East Africa Time) deletes every
account whose date has passed through the `users` row and its cascade, and logs only the count:

    docker compose logs backend | grep "whose own deletion was due"

Accounts waiting, without naming anyone:

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance -c "SELECT count(*), min(deletion_due_at) FROM users WHERE deletion_due_at IS NOT NULL"

The 14 days are still to be checked against the Data Protection Act, 2019 and its 2021 regulations (ledger V-27); a shorter limit
there means a shorter setting, with the consent statement's sentence changed in the same change.

## Passwords, signing out everywhere and the sign-in limit (Decision 101)

- **The password rule** (Decision 100(a)) applies whenever a password is set, the administrator's first one included:
  12 to 64 characters and at most 72 bytes, a lower-case and an upper-case letter, a number and a special character
  (spaces allowed), not on the bundled common list (`backend/src/main/resources/passwords/`) and not containing the
  part of the address before the @. An account whose password was set under the old rule still signs in.
- **"Sign out of all devices"** on the Profile screen raises the account's `token_version`, which ends every token at
  once. Nothing to configure.
- **The limit on failed sign-ins** is `app.auth.sign-in-limit` in `application.yml` (8 failures for one address, or 30
  different addresses failing from one address of origin, within 15 minutes, then a 60-second wait; Decision 102(k): an
  origin counts addresses, not failures, and an address that then signs in leaves its origin's count). It lives in the backend's memory, so a restart
  forgives everyone. The address of origin is Cloudflare's `CF-Connecting-IP`, which Caddy believes only from a private
  address (the tunnel) and passes on as `X-Client-IP` (`caddy/Caddyfile`'s `servers` block). If students on one campus
  network are told to wait, one address of origin is shared by many of them: raise `per-origin`. A refused attempt is a
  429 with `Retry-After` on `/api/auth/login`, which Caddy's access log shows:

      docker compose logs caddy | grep '"/api/auth/login"' | grep -c '"status":429'

## If the site is attacked, or a crowd arrives (Decision 153)

What the code does by itself: a sign-in waits for one of 3 places for its password check (`app.auth.password-checks`; the server has two
processor cores) and, past 2 seconds, is answered 503 with `Retry-After` and **not counted as a failed sign-in**; the database pool is 20
connections with a 5-second wait, so overload shows as quick refusals and not as everything hanging; an administrator's token lasts 30
minutes whatever "Keep me signed in" says; "Delete every student's data" is off.

When something is wrong, in this order (the first two are in Cloudflare's dashboard, no deploy):

1. Security, then **Under Attack Mode**: visitors get a short check first. Turn it off when it has been quiet for an hour.
2. Security Analytics: the busiest paths and addresses. Block the address, or rate-limit the path. A shared campus address must not be
   blocked: a class signs in from one address, so a rule on `/api/auth/login` should count dozens a minute, not ten.
3. On the server: `docker stats --no-stream` (processor and memory per container) and `docker compose logs backend --tail 100`.
   Do not restart anything first; a restart forgives the sign-in limit's memory.
4. If accounts are being created in bulk, **pause sign-up** on the administrator home: the switch "Anyone can create an account" (Decision 154).
   It takes effect on the next request and needs no restart, so it is the first move, not the last. Registration, its code step and Google's
   "Create my account" answer 503 "Creating new accounts is paused"; signing in and every existing account go on. Switch it back the same
   way. The switch is kept in the database (`app_settings`, V38) and, once set there, overrides `SIGNUP_OPEN` in the server's `.env`, which is
   only the starting value. (If it is Google that is abused, empty `GOOGLE_CLIENT_ID` and restart the backend.) To find the accounts behind
   a spike, open **Usage** on the administrator pages and sort by today's tokens; deactivate one with a reason from **Accounts**.
5. Afterwards: the administrator home's "Today" (new accounts, tokens against the day's budget, account emails against the 80 a day), the
   **Admin actions** page for what was done and when, and a line in the log of what happened.

`scripts/load/` holds two k6 tests that find the limits on a laptop (`README.md` there). They are never run against the live site.

## The administrator's pages (Decisions 153 and 154)

What the administrator sees and does, all behind the administrator role, and none of it showing anything a student wrote:

- **Overview, "Today"** (the first screen; the administrator's shell has five areas: Overview, Accounts, Usage, Content and Activity). Tokens used today against the platform's daily budget, account emails in the last 24 hours against the daily limit (80),
  new accounts today, student accounts, deletions waiting (students who asked to delete themselves; they are counted, not listed), deactivated
  accounts, the knowledge-base, careers and consent versions, and the **sign-up switch** (see "If the site is attacked").
- **Accounts.** Search by part of an address, narrow by state (active, waiting for password, deactivated), 50 to a page. Each account shows its
  state, whether its consent is current (an older version means the student is asked again at their next sign-in and the assistant cannot
  answer them until they agree) and when it was made. **There is no way to create an account for someone** (Decision 154): the form saved the
  student's consent on the administrator's say-so. A student signs themselves up and agrees to the consent statement themselves.
- **Deactivating** a student takes one of four reasons (abuse, the student asked, a test, another reason), kept in the record; it works on the
  very next request. Reactivating needs none.
- **Usage.** Every student account with its tokens today, over the period and by kind of work, sortable and filterable; calls with no account
  (deleted accounts and background work) are one line. Counts only.
- **Content, What students need** (the gap log, see its section below; the other half of Content is the careers and knowledge-base import): counts by kind and topic for 7, 30 or 90 days.
- **Activity** (the record of what administrators did): the administrator's account number, the action, the account concerned as a number, a count, a reason or an
  outcome, and the time, never an address. A row stays after the student it names is deleted. It records creating nothing any more, but
  deactivating (with its reason), reactivating, looking a person up, deleting one student or all, importing the datasets (and whether it was
  applied, changed nothing or was refused), opening or pausing sign-up, and every sign-in and every **failed sign-in to an administrator's
  account**. Read it on the page, or with:

      docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance -c \
        "SELECT created_at, admin_id, action, target_id, count, reason, outcome FROM admin_actions ORDER BY id DESC LIMIT 50"

`ADMIN_PURGE_ENABLED` (default `false`) switches the "Delete all students' data" control and its endpoint on; leave it off while sign-up is
open.

### If the administrator cannot get in, and a second administrator (break-glass)

The app cannot make a second administrator and email recovery is refused for administrators (FR-11 is for students). Both are done on the
server, deliberately, and this is the rehearsal to run once on the laptop stack so it is known to work before it is needed:

1. A hash for the new password (the server's own encoder is bcrypt, cost 10; the password needs 12 to 64 characters with all four kinds):
   `docker run --rm httpd:2-alpine htpasswd -nbBC 10 "" 'THE-NEW-PASSWORD' | tr -d ':\n' | sed 's/\$2y/\$2a/'`
2. **A second administrator:**
   `docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance -c "INSERT INTO users (email, password_hash, role, active, token_version) VALUES ('second.admin@example.com', '<the hash>', 'ADMINISTRATOR', true, 0);"`
3. **A lost password**, and ending every session of that account at once:
   `docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance -c "UPDATE users SET password_hash = '<the hash>', token_version = token_version + 1 WHERE email = 'the.admin@example.com' AND role = 'ADMINISTRATOR';"`
4. Sign in with it, then see **Admin actions** for the sign-in. The hash is in your shell history: clear it, and never paste the password or
   the hash into a chat.

Also keep an offline copy of `JWT_SIGNING_KEY`: it is the one key that signs every token, so losing it signs everyone out and leaking it lets
anyone forge an administrator's token.

## Registration and password-recovery mail (Sprint 1a)

One more variable (FR-11, FR-12). The backend **will not start** without
`APP_BASE_URL` or `MAIL_FROM`.

```
echo "APP_BASE_URL=https://careers.stream.sarl" >> .env
```

- **`APP_BASE_URL`** is the platform's public address. It is fixed here on
  purpose: nothing is built from a request's `Host` header, which anyone can
  forge, and behind the tunnel the request is plain http. Google returns a sign-in to
  `APP_BASE_URL` + `/api/auth/google/callback`, which must match the redirect URI the Google
  client holds character for character (no trailing slash). Locally it is `http://localhost:<HTTP_PORT>`.
- **`REGISTRATION_EMAIL_DOMAINS` is retired (Sprint 8E.8, Decision 134).** Sign-up is open to any email
  address. Nothing reads the variable any more: it is gone from Compose, `.env.example` and
  `scripts/server-env.sh`, and the line `REGISTRATION_EMAIL_DOMAINS=strathmore.edu` still in the
  server's `.env` is ignored. Delete it there when convenient (`sed -i '/^REGISTRATION_EMAIL_DOMAINS=/d' .env`);
  leaving it does nothing.
- **Codes, not links (Decision 134).** Creating an account and choosing a new password each send a six-digit code that works
  once and for 10 minutes, stored only as a keyed hash. The limits are settings in `application.yml` (`app.account`), not
  variables: one code a minute and 5 an hour for an address, 20 an hour from one network, 5 wrong tries cancel a code, 30 wrong
  tries from one network in 15 minutes make it wait a minute, and 80 codes a day in total, below Resend's
  100-a-day free tier. Hitting the daily cap is logged, without any address. After a send, the screen makes the student wait 60
  seconds before "Send a new code" works. The wait is counted in the browser too, so it reveals nothing about whether the address exists.
- **Google sign-in (Decision 134).** Offered only when both `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET` are set; with either
  empty the button is not shown and `/api/auth/google/start` answers 404. The Google client ("TunzaCV", Google Auth Platform,
  Clients) must hold the Authorised JavaScript origin `https://careers.stream.sarl` and the redirect URI
  `https://careers.stream.sarl/api/auth/google/callback`. Its Branding names `https://careers.stream.sarl` as the home page
  (the landing page, since Decision 159) and `https://careers.stream.sarl/consent` as the privacy policy and the terms of service
  (the full consent statement, a page of its own that anyone can read without signing in; Decision 140); if either address ever changes,
  change it in Google too, which means Google verifies the app again. To prove it after a deploy: `curl -s https://careers.stream.sarl/api/auth/providers` says
  `{"google":true}`, and `curl -sI https://careers.stream.sarl/api/auth/google/start` is a 302 to `accounts.google.com` whose
  `redirect_uri` is the address above.
  If a cohort of more than about 80 ever registers on one day, move to Brevo: change `SMTP_*` in `.env` and add Brevo's SPF and DKIM
  records on `send.stream.sarl` (v2 plan 6.4).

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

A topic that keeps coming back as `NOT_COVERED`, or with many `UNHELPFUL` votes, is where to add documents next. Since Decision 92 a
third kind, `WEB`, counts each web page an answer cited, by its address (`source_url`, with no query string); see "Web search" below.

**The catalogue's growth list (`DIRECTION`, Decision 150, V36).** A fourth kind counts what students do with a career outside the
catalogue: each coaching run, practice session or CV version aimed at a direction, and each title typed under "Something else" that
became a profile, adds one to the day's count for that direction's **normalised title** (lower case, accents dropped, every run of other
characters one space, so "Data-ethics Specialist" and "data ethics specialist" are one topic), against the careers dataset's version the
catalogue lacked it in (`kb_version`). It is a count of acts, not of students: a student who coaches a CV and then practises for the same
direction adds two, and the table cannot say who. A direction handed over from Careers or chosen under "Your directions" is counted when
the run, session or version it starts is made, not when its profile is read; a title the model refused as not a career is not counted.
No row names a student, so FR-10's deletion has nothing to remove here and a purge leaves it. The careers to add to the catalogue next
are the titles students reach for most:

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance \
      -c "SELECT topic, sum(count) AS acts, count(DISTINCT day) AS days, min(day) AS first_seen FROM gap_log WHERE kind = 'DIRECTION' GROUP BY 1 ORDER BY acts DESC, days DESC LIMIT 30"

A title with many acts over several days is a career worth a catalogue record; add it through the careers import (the catalogue is
`datasets/careers.csv`), and a student who then types it is told it is in the catalogue. Its row stays in `gap_log`, as every row does.

## The interest check (Decisions 95, 102, 146 and 151)

Since Sprint 6C the check is the platform's own adaptive check (Decision 102, R-5; the Mini-IP is retired, R-6). `POST
/api/interests/next` takes the questions answered so far and gives the next one or the say-back; nothing is stored until the student
presses Finish (`PUT /api/interests`), and then only `interest_checks` (V24: the date, the question bank's version and up to two
letters of what the answers leaned towards) and the kept lines in `interest_facets` (at most sixteen, each with its `kind` of work, or
since Decision 146 its `strand`, when it is kept as offered), with a copy in `student_facts` as kept `INTEREST` items (evidence `interest-check`) when memory is on. A kept
line with a kind goes into the student's picture at once, by rule; an edited one is labelled and read as before.

The questions come from `datasets/interest-check/question-bank.json` (102 activities and the opener, each tagged with the kinds of work
of `work-kinds.json`), written for this platform and gated by the documentation repository's `tools/question_bank.py --check` (step 14
of `grow_gate.py`); the backend reads it at start-up and refuses one whose tags name a kind that is not listed, so a change needs
`docker compose up -d backend`. Which question comes next is `CheckEngine`'s rule, with the settings in `app.interest.check`
(`application.yml`; no environment variable): the opener and at least 8, at most 12 activities, each the one whose kinds best tell
apart the 8 leading careers, stopping once the five leading careers have not changed for 3 answers, then the second layer and the one
outside question below, then the model's questions (Decision 151, below); never more than 36 in all. An answer in the student's own
words is read into kinds of work by the model, without their name, after the input screen has passed it. Both are counted under the
`interest` use in `llm_usage` (`app.llm.models.interest`); a check makes 10 to 16 question calls, plus one more try each when a reply
cannot be used, about 3,000 tokens a call. To see what it costs:

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance       -c "SELECT day, count(*), sum(tokens_in) AS read, sum(tokens_cached) AS cached, sum(tokens_out) AS written FROM llm_usage WHERE use = 'interest' GROUP BY 1 ORDER BY 1 DESC"

**The second layer, strands within a field (Decision 146; V34).** The thirty kinds of work cannot narrow within computing or within
health, so once the first layer closes (from 8 questions when the five leading careers are stable for 3 answers, at 12 at the latest)
and the 8 leading careers sit in at most 2 fields (`datasets/field-strands.json`: nine fields by KeSCO code prefix, five to ten strands
each, every career tagged with one to three), 3 to 6 questions from those fields' part of `datasets/interest-check/strand-bank.json`
follow, chosen by the same spread rule over the lead, the first under a sentence naming the field; then one framed question from
outside the student's area ("One from outside your area, so we are not assuming"; the client sends it back marked `outside`); then the
model's questions. The settings are `app.interest.check` (`max-kind-questions`, `max-fields`, `strand-min`,
`strand-max`; `outside-weight` is gone). A strand answer adds to the student's strand weights, which the scorer's strand term reads
(`PictureScorer.STRAND_WEIGHT`, 0.15, centred within the field so a field as a whole never rises or falls). The say-back offers up to
three strand lines beside the eight about kinds ("Would enjoy: AI and data, within computing"); a kept one is `interest_facets.strand`
and becomes a `strand` entry of `student_picture`, shown in "The work I want" with its field and changeable there. Both files are
read at start-up and a bank whose tags name no strand, or a career tagged with none, stops the backend; the documentation repository's
`tools/field_strands.py --check` (step 15 of `grow_gate.py`, and `validate_kb.py`) is what makes them fit to read, and its `--write-*`
commands are the one-off model generation that wrote them (never run at check time). To see the strand entries students hold:

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance       -c "SELECT kind AS strand, direction, count(*) FROM student_picture WHERE entry_type = 'strand' GROUP BY 1, 2 ORDER BY 3 DESC"

**The model's questions (Decisions 151 and 152; consent version 11).** After the bank, `QuestionWriter` writes each next question for the
student taking the check: 10 to 16 of them (`model-min`, `model-max`), stopping between the two once the five leading careers hold for
`stable-for` answers. Each is written from what `CheckMaterial` gathers about the student: the student block the assistant reads
(`StudentContext.blockFor(userId, 700)`: programme, skills, interests, the work they want and would rather avoid, kept lines, last
recommendations and CV gaps), their aspiration, what they bring (the picture's facts), and, while their memory is on, the interests,
strengths, goals and decisions the assistant remembers; never the name, the email or the record. It also gets every question asked so far
with its answer, the 8 careers still close with the kinds they differ in, their fields' strands, every question already asked, **two items
of the student's own material it must build on** (`CheckFocus.pick`: those the earlier questions built on least, so twelve interests are all
asked about) and two optional everyday places (`CheckFocus.offer`: about forty, none used by an earlier question). All of it passes
`OutboundRedactor`. The model chooses an activity or a situation with 2 to 4 choices, tagged with kinds (an activity one to three, a choice
one or two; held to the real ones by the schema) and strands, so the engine counts the answer as a bank answer, and names in `based_on`
the student's own words it built on. The client sends each back as `M1`, `M2`... with its words, tags and `basedOn`. A reply is refused for
a length, a digit, a web address, a career's title, a repeat of a question asked (word for word or sharing 60 % of its longer words), two
choices with the same kinds, `based_on` that holds no words the student wrote or no item of the focus (a student with nothing on file is
not asked to quote), or for telling the careers still close apart too little (some choice must be about work they differ on, by 0.02 of
spread in closeness, or by a strand); the second try is told why. When both tries fail, or the model cannot be asked (no consent to
version 11, the budget, busy, unavailable), the bank's next activity stands in, sent back marked `fallback`, the first under "The language
model could not write this question, so it comes from our own list." The check never stops for want of the model. The screen shows each
model question's reason ("Built on: ..."). Each refused try is logged with its reason and the reply, and each question asked with the words
it built on (a student's own interests, so the log is read on the server and not kept elsewhere):

    docker compose logs backend --since 24h | grep -E "question [0-9]+ written|question try|no usable question|no question from the model"

The setting "Keep Back and Next in view" (Settings, Appearance; on the device only, `pinned` in `appearance.js` and `appearance-init.js`) pins
Back and Next above the tab bar on the check's questions and say-back, as the `scroll-edge` fade in `index.css`; off, they sit at the end of
the page.

Only an answer in the student's own words waits for the model (the screen offers Try again). A result saved from the Mini-IP before Sprint 6C stays in `interest_results`, counts weakly
in the picture and is shown with its six scores on the Profile screen, until the student takes the new check, which deletes it.

**Direction and strength (Decision 102(a), V22).** Each line in `interest_facets` has `direction` (`for` or `against`) and
`strength` (`strong` or `mild`), written as fields: since Sprint 6C the check's code sets them for a line kept as offered (or
flipped); a line the student edited, a line kept from a conversation card and every line kept before V22 are labelled by `FacetLabels`, a background job: after each keep,
and every `app.interest.labels.every` (10 minutes, first run 1 minute after start) for students on the current consent version. One
small call per student, counted under `interest`. Until a line is labelled it is neutral: it neither lifts nor pushes down a career
and is never a reason. A "for" line works as before; an "against" line pushes the careers closest to it down in both lists and is
never quoted. To see what is still unlabelled:

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance \
      -c "SELECT direction, strength, count(*) FROM interest_facets GROUP BY 1, 2 ORDER BY 1, 2"

The backend log says `Facet labels: N of M labelled`, or why a call failed. A career a student set aside (Not for me, or ruled out
by a kept decision) is left out of the interest list and the note list too (Decision 102(j)).

## Recommendations, version 2 (Decisions 94 and 96)

Since Sprint 4B the main list is ranked by `fused-v2`: the recommender holds each career's whole text (its record, its KeSCO-2022 unit
group's tasks, its O*NET work settings from `datasets/occupation-extras.csv` and its entry route's first clause) with
`nomic-embed-text`'s task labels, and the backend merges three orders by reciprocal rank fusion: the text match of a query built from
everything the student confirmed, the interest check's correlation, and closeness to the careers they marked Interested. A career
marked Not for me, or ruled out by a kept decision, is left out; a kept constraint adds a note. The rules are in
`datasets/curation-rules.json` under `recommender.v2`. Marks are decision items in `student_facts` (topics `interested:C…` and
`notfor:C…`), so they need memory on.

**Since Sprint 6B (Decisions 102 and 103) the default is `picture-v3`.** Every career has a picture: its value from 0 to 1 for each
of 30 kinds of work (`datasets/work-kinds.json`), from `datasets/career-pictures.csv`, loaded into `career_records.picture` (V23) by the
careers import, which refuses a dataset where an active career has no picture or two are identical. Each student has a picture in
`student_picture` (V23): work entries (a kind, for or against, strong or mild), facts they bring, careers a kept decision rules out or
in, and the limits a kept constraint states. `picture_sources` records which saved or kept text the model has read, by a digest of its
words. One deterministic scorer (`PictureScorer`) ranks every career: the work wanted, with what the student brings (a text match of
programme, courses, skills and the facts) deciding only between near-equals (`BRING_SHARE` 0.05). Both lists, "A different direction",
"Careers close to what you said you enjoy" and "Why this might suit you" read it. The reader (`PictureReader`) runs after each save or
keep, and sweeps students on the current consent every `app.picture.every` (10 minutes, no variable needed); it is counted under
`interest` in `llm_usage`. To see a student's picture without its words:

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance \
      -c "SELECT entry_type, kind, direction, strength, source FROM student_picture WHERE user_id = <id> ORDER BY entry_id"

And how far the reader has got across all students (counts only):

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance \
      -c "SELECT source, count(*) FROM picture_sources GROUP BY 1; SELECT entry_type, source, count(*) FROM student_picture GROUP BY 1, 2"

Two settings, both in `.env` by name only when they differ from the default:
- `APP_RECOMMENDER_METHOD` (`picture-v3`, the default; or `fused-v2` or `sealed-v1`, both kept for the freeze's comparison). The
  server's `.env` must leave it blank or say `picture-v3`. After a change, `docker compose up -d backend`; the backend refreshes the
  recommender with the method's career text at start-up (`picture-v3` uses the fused method's career text for what the student brings).
- `APP_RECOMMENDER_RERANK` (`false` by default): the hosted model re-orders the first 15 careers, kept per student in
  `recommendation_orders` (V18).

"Why this might suit you" is written on a tap by the hosted model (`POST /api/recommendations/{careerId}/explanation`, use
`recommend` in `llm_usage`, `app.llm.models.recommend`) and kept in `recommendation_explanations` (V18) until the student's data
changes. To see what it costs:

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance \
      -c "SELECT day, count(*), sum(tokens_in) AS read, sum(tokens_out) AS written FROM llm_usage WHERE use = 'recommend' GROUP BY 1 ORDER BY 1 DESC"

Since Sprint 5A (Decision 98) the career text also carries each career's distinctive knowledge areas, work activities and tools
(`occupation-extras.csv`'s `knowledge`, `activities` and `tools`), so the first refresh after a careers dataset change embeds longer
texts; `app.recommender.refresh-timeout` (300 s) covers it.

The sealed evaluation (32 personas, tag `recommender-eval-v2.0` in the documentation repository) runs once, at the freeze: the
documentation repository's `tools/run_recommender_v2.py` drives a development stack through the public API with throwaway accounts
(one run per setting, restarting the backend between them), and `tools/eval_recommender_v2.py --score` judges the lists. Its
`--check` loads the sealed set without ranking anything.

## The careers data and CV coaching (Decisions 97 and 98)

**The careers data is distinct by rule** (Sprint 5A). Each career's `required_skills` are the O*NET skills its occupation rates
important and needs more than most occupations; `occupation-extras.csv` holds its distinctive knowledge areas, tools and technology
and detailed work activities; a career whose KeSCO description another career shared takes its own O*NET occupation's description,
or a written one (`Resources/Datasets/extracts/career-descriptions.csv` in the documentation repository) where careers share an
occupation. The import loads the three extra fields into `career_records` (V19). Change any of it only through the documentation
repository's `tools/distinct_careers.py --write` and `tools/occupation_extras.py`, then `tools/grow_gate.py`, which refuses two
active careers with one description; the backend's validator refuses them too.

**CV coaching** is a background job (`/api/cv-coaching`; `coaching_runs` and `job_descriptions`, V20). Starting a run reads the CV,
stores its text and answers at once; each part (requirements, evidence, projects, rewrites, what a strong CV shows) is stored as it
is ready, so a closed tab loses nothing. One run at a time per student; each step is one call under use `coaching` in `llm_usage`,
with `app.llm.coaching-timeout` as its limit. A run still `RUNNING` when the backend restarts is closed as `FAILED` at start-up,
keeping its parts. Limits are `app.cv-coaching` in `application.yml` (no environment variables). What a run cost:

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance \
      -c "SELECT day, count(*), sum(tokens_in) AS read, sum(tokens_out) AS written FROM llm_usage WHERE use = 'coaching' GROUP BY 1 ORDER BY 1 DESC"

Its two data files are `datasets/coaching/vocabulary.json` (the ways of writing one term, added to by hand when a run marks missing
what a CV shows in other words) and `datasets/coaching/open-data.json` (the open Kenyan data a project may use, checked by the
documentation repository's `tools/open_data_catalogue.py --check`, with `--live` to ask each address). The old `cv_reviews` table
(version 1's one-call reviews) was dropped by V26 (Decision 110).

**Since Sprint 7A (Decisions 100(d) to (f) and 106)** the project step is also sent the student's programme, modules and declared
skills from the profile and up to 12 of the CV's lines (masked, as everything sent is); a project that does not name what of the
student's it builds on is not shown. A project's CV line is written in full with figures, and a rewrite that adds a fact is shown with
what it adds (`adds`), never refused; the screen carries the notice. The part `screening` ("How screening software may read this
file") is written by rule at the start of the run from the file in memory (`ScreeningRead`: side-by-side text in a PDF; tables, text
boxes, columns and header-only contact details in a Word file; headings; odd dates), with no model call; a run from before 7A shows it
as `absent`. Its findings cite the knowledge-base documents `cv-screening-software` and `cv-screening-software-kenya` (knowledge base
0.32.0), whose dated sources are in the documentation repository's `Resources/Datasets/source-copies/cv-screening-2026/`. To see that
a deployed run has the part:

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance \
      -c "SELECT coaching_run_id, parts->'screening'->>'status' FROM coaching_runs ORDER BY coaching_run_id DESC LIMIT 3"

**Direction profiles and targets (Sprint SO; Decision 149).** A career outside the catalogue (a direction from Careers' "Beyond our
catalogue", or a title the student types under "Something else" in the career picker) can be a target for CV coaching, interview
practice and a CV version. Its profile (a description, skills, knowledge areas, tools, activities, the field and the nearest catalogue
careers) is written once per title by one model call and kept in `direction_profiles` (V35), **shared by every student** who chooses
that title: no user id, nothing personal (the prompt carries the title, the direction's general entry text and the nearest catalogue
careers' checked data, never a student's). `POST /api/directions/profiles` with `{title}` reads the cache or writes the profile (422 with
the sentence the screen shows when the title is not a career, is in the catalogue, carries a figure, or no profile passed the checks
after one retry); `GET /api/directions/profiles/{id}` reads one; `GET /api/recommendations/directions` reads a student's kept
directions without writing any (the picker's "Your directions"). The call is charged to the asking student under use `recommend` in
`llm_usage`. A target travels as one prefixed id (`career:C001`, `direction:12`, `job:5`; a bare id is a career), so the old `careerId`
parameters work unchanged; `coaching_runs` and `interview_sessions` record `target_kind`, `direction_profile_id` and `target_title`, and
`cv_versions.target` holds a version's. No environment variable was added. To see the profiles:

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance \
      -c "SELECT direction_profile_id, title, field_id, nearest, prompt_version, created_at FROM direction_profiles ORDER BY 1 DESC LIMIT 20"

**To clear a bad profile** (wrong, out of date, or a title that should not have passed), delete its row by its number; the next
student who chooses that title writes it again with one model call. Runs, sessions and CVs that pointed at it keep their title (the
key is `ON DELETE SET NULL`) and can still be read, but cannot be coached or practised against again until the title is chosen anew:

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance \
      -c "DELETE FROM direction_profiles WHERE direction_profile_id = 12"

A CV version whose target was cleared keeps the prefixed id in `cv_versions.target` and shows no title; it resolves to nothing, so
its rewordings simply stop naming a career. Raising `DirectionProfiles.PROMPT_VERSION` in the code makes every profile be written again
on its next request, in place.

## The student's record and the CV (FR-13; Decisions 100(g), (h) and 108)

**Since Sprint 7B** a student keeps a record (`/api/record`; `record_entries`, V25): education, work, projects, activities, skills and
certifications, each saved only on the student's press, from the form, a split CV, the guided conversation (flow `record`, its card
`ADD_RECORD_ENTRY`), a kept story, or "Add to my CV" on a coaching project (`/api/record/from-coaching`, saved as `suggested` and added
to the job's version, made if missing). A project's status (`suggested`, `started`, `built`) changes only on the student's press. CV
versions (`/api/cv-versions`; `cv_versions`, V25) choose and order entries and hold the student's profile statement and any line
reworded on request (`.../rewrite`, use `coaching`, shown and saved only on "Use this"). The file (`.../file?format=pdf|docx`) is laid
out by code in one column of black Times New Roman (PDFBox's built-in Times; Word built from its parts) and made on each download; the
name, contact details and referees arrive in that request's body, go into the file and nowhere else: they are never stored or logged,
and nothing here should ever be added that logs a request body. "Coach this CV" (`.../coach`) lays the version out with no details and
starts an ordinary coaching run (`coaching_runs.cv_version_id` records which), whose analysis skips the contact checks. A split CV
(`/api/record/split`, use `coaching`) sends only the lines from the first recognised heading on and keeps nothing. Limits are in code
(`RecordEntries`, `CvVersions`): 60 entries and 20 versions a student. The record joins the project step, interview practice's project
questions (`includeProjects`), "What it would take" (N-8) and the assistant's tools `get_record`, `propose_record_entry` and
`propose_project_status` (cards only). Consent version 6 names the record: every account agrees again at its next sign-in. To see that
a deployment has the tables and that the routes are guarded:

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance \
      -c "SELECT (SELECT count(*) FROM record_entries) AS entries, (SELECT count(*) FROM cv_versions) AS versions"
    curl -s -o /dev/null -w "%{http_code}\n" https://careers.stream.sarl/api/record     # 401 without a token

## Interview practice (Decisions 97 and 99)

**A practice session is its own record** (`/api/interviews`; `interview_sessions`, V21), no longer a conversation. Starting one for an
active career (and, if the student chooses, a kept job description) stores it as `PREPARING` and answers at once; a background job
writes the blueprint: the job description's requirements (or the career's own, by rule), five to eight questions in the field's
formats (`datasets/interview/formats.json`), and the points a strong answer to each covers, fixed before any answer, each citing the
career's data, the job description, a knowledge-base passage or a web page found for a technical question (at most
`app.interview.web-searches` a session, counted in the web-search budgets). Then the session is `READY`. Each answer is one call
(feedback on the fixed points and the method, and the follow-up) under use `interview` in `llm_usage`, with
`app.llm.chat-timeout` as its limit; skip, move on and end make none. A session finishes with a report written by rule; with memory on,
the career's progress event is refreshed and the stories told are offered as pending memory items, by one more call. One session
prepared at a time per student; a session still `PREPARING` when the backend restarts is closed as `FAILED` at start-up. Limits are
`app.interview` in `application.yml` (no environment variables). Practice sessions of version 1 stay as conversations of kind
`INTERVIEW`: listed under "From the earlier version", readable, and refused if answered. What sessions cost:

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance \
      -c "SELECT day, count(*), sum(tokens_in) AS read, sum(tokens_out) AS written FROM llm_usage WHERE use = 'interview' GROUP BY 1 ORDER BY 1 DESC"

Since Sprint 7A (Decision 100(e)) a stronger version is never refused for adding knowledge, a figure or a name: one that goes beyond
the answer is stored with `beyond: true` and a notice, under the heading "A stronger version of your answer:". It is still refused for
quotation marks, a long or unclosed bracket, a length past its ceiling, and scores or readiness wording.

The formats catalogue is changed only after reading the sources it cites, then checked with the documentation repository's
`tools/interview_formats.py --check`; the backend reads it at start-up, so a change needs `docker compose up -d backend`.

## The Strathmore pilot of the interest check (Decision 89; retired by Decision 102(f))

The pilot is not run: the Mini-IP left the student's path in Sprint 6C, and its setting (`INTEREST_PILOT_ENABLED`) and the box at the
end of the check went with it. The rows already in `interest_pilot_responses` are kept (a random key, the Monday of the week, the
instrument and the 30 answers, and no user); no screen shows them, and FR-10's purge of every student still empties the table. The
aggregate can still be read:

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance --csv       -c "SELECT array_to_string(item_answers, ' ') AS items FROM interest_pilot_responses"       | python -I scripts/interest-pilot-export.py

A server `.env` that still sets `INTEREST_PILOT_ENABLED` or `APP_INTEREST_QUESTIONS_POOL` is harmless (Compose no longer passes either);
the lines can be removed.

## Memory (Decision 93)

What the assistant knows about a student is in `student_facts` (V16): items of nine kinds, each stated, inferred or an event, and
pending, kept or retired, with an embedding from `nomic-embed-text` for recall by meaning. A background job reads a conversation
once it has gone quiet (`app.assistant.memory.quiet-after`, 30 minutes, looked for every 5 minutes, and at once when the student
starts another): one model call under the `background` use writes the conversation's summary (`conversations.recap`), proposes items
the student must keep before they are used, and writes "Welcome back" (`student_welcome`). Only a student whose memory switch is on
and who agreed to the current consent statement is read. The backend logs one line per conversation read, with counts and never text
("Conversation read for memory: 1 proposed, summary written, greeting written").

- **Switching the job off** (it costs one call per finished conversation): `MEMORY_EXTRACTION=off` in `.env`, then
  `docker compose up -d backend`. Memory itself keeps working without it; nothing new is suggested and no greeting is written.
- **Counts only, never text** (the items are personal data):

      docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance \
        -c "SELECT kind, source, status, count(*), count(embedding) AS embedded FROM student_facts GROUP BY 1, 2, 3 ORDER BY 1, 2, 3"

- **Embeddings** are written by a background job after each change and once after start-up; an item without one is still read into
  the core of a prompt. If `embedded` stays behind `count`, check that Ollama is up (`bash scripts/health-check.sh`).

## Editing, regenerating and stopping (E3; Decision 100(i))

A conversation's messages are a tree since V27 (`messages.parent_message_id`, `conversations.head_message_id`): an edit or a
regeneration adds a version, the version arrows move the head, and every reader (the turn, the screen, the title, the rolling summary
and the memory job) reads the path to the head only. An edit, a regeneration or a switch takes back the conversation's recap, its
"Welcome back" and the memory suggestions from it that wait to be kept; the memory job then reads the path again. A message may have
at most `app.assistant.versions.max` versions (10). Stop is `POST /api/conversations/{id}/stop`: the running turn closes its stream to
Fireworks at the next line and stores what it wrote, marked stopped; its cost is recorded with `llm_usage.estimated` true, since the
provider reports usage only at a stream's end:

    docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance -c "SELECT day, count(*) FILTER (WHERE estimated) AS stopped, count(*) FROM llm_usage GROUP BY 1 ORDER BY 1 DESC LIMIT 7"

V27 dropped the rolling summaries written before it (they were stored by count, not by message); each is written again, as one
background call, when a long conversation next needs it. A student can also rename and delete a conversation (Decision 112(f)).

## Web search (Decision 92)

The assistant searches the web through Tavily's search API when the knowledge base does not cover a question about careers, courses,
skills, finding work or the platform: first the trusted sites of `datasets/web-sources.json` (one credit), then, only if those find
nothing usable, one open search (another credit). Every web answer is under "From the web", cites its pages as `[Wn]`, and lists each
page's site, title, link and the day it was read.

- **The key** is `APP_WEBSEARCH_API_KEY` in `.env` (`bash scripts/server-secret.sh APP_WEBSEARCH_API_KEY` on the server, then
  `docker compose up -d backend`). Without it the assistant answers from the knowledge base and says when it found no source.
- **What is sent:** only the query the assistant wrote, masked like every outbound text. Tavily's privacy policy (updated 24 November
  2025) says it keeps query data as long as it needs, may use it to improve its results and may pass it to other search providers, so
  the assistant is told never to put anything about the student in a query.
- **Budgets** (`app.websearch` in `application.yml`): 2 searches a turn, 15 a student a day, 150 for the platform a day. Tavily's free
  plan is 1,000 credits a month and stops when they run out. Each search is a `web_search_usage` row (no query text):

      docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance \
        -c "SELECT day, pass, count(*), sum(results) FROM web_search_usage GROUP BY day, pass ORDER BY day DESC LIMIT 14"

- **What the web keeps teaching:** the gap log counts each page a web answer cited, by the nearest knowledge-base category, with no
  user and no text. Pages that keep coming up are candidates for Decision 68's gated pipeline:

      docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance \
        -c "SELECT source_url, topic, sum(count) FROM gap_log WHERE kind = 'WEB' GROUP BY 1, 2 ORDER BY 3 DESC LIMIT 20"

- **Adding a trusted site** is a line in `datasets/web-sources.json` (its domain and the name shown) and a new version of the file.

## The hosted model (Decision 90)

Text is written by Fireworks AI through its OpenAI-compatible API; Gemma and the CPU tuning of version 1 are gone, and Ollama only
embeds. Everything about the model is in `app.llm` (`application.yml`) except the key, which is `APP_LLM_API_KEY` in `.env`.

- **The model for each use** (`chat`, `coaching`, `interview`, `background`) is pinned to a dated snapshot, today
  `accounts/fireworks/models/deepseek-v4p1-flash-1017`. To move one use to another model, change that line and recreate the backend
  (`docker compose up -d backend`). GPT-OSS 120B (`accounts/fireworks/models/gpt-oss-120b`) is the named alternative.
- **Thinking is off** (`reasoning-effort: none`): with it on, the first answer token took a median 3.1 s instead of 1.3 s, and the
  thinking used the whole output cap on a structured reply. Turning it on for a use means raising that use's cap too (gotcha T39).
- **The guidance chat chooses its tools** (Decision 92): at most `app.assistant.tools.max-rounds` (4) rounds of tool calls a turn, each
  round a model call; a round writes at most `app.assistant.answer.max-tokens` (1,200). Earlier turns are replayed as they were sent,
  tool rounds included (`messages.trace`), within `app.assistant.prompt.history-tokens` (24,000, estimated); past it the oldest go
  together, down to half, so the provider's cache holds between drops.
- **Time limits:** a chat, interview or background call 60 s, a CV review 180 s (`chat-timeout`, `coaching-timeout`). The browser waits
  a little more than twice that (`frontend/src/api.js`).
- **Places:** `app.generation.max-concurrent` 16 calls at once and `queue-depth` 32 waiting, beyond which a request is refused at once;
  one answer in flight per student.
- **Budgets:** tokens read plus tokens written, `per-student-daily-tokens` 400,000 and `global-daily-tokens` 3,000,000, counted from
  `llm_usage`. A student past theirs, or anyone once the platform's is used, is refused with a plain message until the next day (UTC).
  Fireworks' own monthly spend limit (set to $5 in its Billing page, with automatic top-up off) is the last backstop: it pauses every
  request at 100%.
- **What it cost so far:**
  `docker exec careerguidance-db-1 psql -U careerguidance -d careerguidance -c "SELECT use, count(*), sum(tokens_in - tokens_cached) AS fresh_in, sum(tokens_cached) AS cached_in, sum(tokens_out) AS out FROM llm_usage GROUP BY 1"`.
  At DeepSeek V4.1 Flash's prices (US dollars per million tokens: 0.30 read, 0.006 cached read, 1.20 written) a chat turn is about $0.001.
  Check the Fireworks dashboard against it.
- **Nothing identifying is sent.** Every message is masked (`OutboundRedactor`: email addresses, phone numbers, identity numbers, and a
  CV's contact lines) before it leaves the server, and the name is never sent. `llm_usage` holds counts, never text; deleting a
  student cuts the row's link to them and keeps the cost record.
- **A student who has not agreed to the current consent statement** (`users.consent_version` below 2) is refused the model with a 403
  and is shown the new statement at sign-in. Raise `User.CONSENT_VERSION` in the same change as any change to the statement's meaning.
- **If the provider is down,** answers say "An answer could not be produced right now" and the rest of the platform keeps working.
  Change the model setting to switch quickly.

## The home page for visitors (Decision 159; Sprint LB)

`https://careers.stream.sarl/` shows a landing page to a visitor who is not signed in; a signed-in student or administrator is sent to their home as
before. It is part of the frontend build (`frontend/src/pages/landing/`), so it deploys with the rest and needs no variable, no migration and no
change to the Content-Security-Policy. Its film, drawings and four real screens of the platform are in `frontend/public/landing/` (the film 5.4 MB, each
drawing and each screen under 50 KB) and its sources, which are never part of the build or the image, in `frontend/landing-source/`
(`frontend/.dockerignore`). The second release (Sprint LC, 25 November 2026) gave the page its look: bands with soft wave edges, a bar that stays on
screen (Sign in, and Create account while no other is in view), a split first screen, four rows with a real screen over each drawing, the film's four
chapters, and the trust part as a list; it needed no variable, no migration and no change to the Content-Security-Policy either.

- **The address stays what Google holds.** Google Auth Platform's Branding names `/` as the home page and `/consent` as the privacy policy and the terms
  of service. Both addresses must keep answering without a sign-in; changing either in Branding means Google verifies the app again.
- **Cache.** `/landing/*` is `public, max-age=86400` (`caddy/frontend.static.caddy`), so Cloudflare keeps the film at its edge; a changed file is
  renamed, never replaced under its old name (the four `hero-wide-*` files of the first release left with the split first screen; nothing refers to them).
  `index.html` is still `no-cache`. If an old redirect from `/` to sign-in lingers after a deploy,
  purge `/` and `/index.html` in Cloudflare (Caching, Purge Cache).
- **Search.** `robots.txt` and `sitemap.xml` are served as files from the build (the sitemap names `/` and `/consent`; the app's own screens and `/api/`
  are disallowed, `/assets/` and `/landing/` are not, because the page is drawn by script). To see the page indexed, Search Console needs a domain
  property for `stream.sarl` verified through Cloudflare's DNS, then the sitemap submitted: Muiyuro's, optional.
- **Prove it after a deploy.** `curl -sI https://careers.stream.sarl/landing/og.jpg` shows the day's cache; `curl -sI -H "Range: bytes=0-1"
  https://careers.stream.sarl/landing/demo.mp4` answers 206 (a phone will not play a film without ranges); `curl -s https://careers.stream.sarl/robots.txt`
  and `/sitemap.xml` answer with their own text, not the app's page.

## Things that will catch you

- **`docker compose` only works from `/opt/careerguidance`.** Run it anywhere else
  and it reports *"no configuration file provided"* and does nothing. Easy to hit
  after reconnecting, since SSH drops you in your home directory.
- **`.env` lives only on the server.** It is git-ignored by design, so it never
  arrives with a `git pull` and never leaves in a `git push`. If the instance is
  ever rebuilt, it is recreated by hand.
- **The embedding model is not in the container.** It sits in `/opt/ollama` on the host and is bind-mounted in (about 0.3 GB). Removing
  or recreating the Ollama container does not touch it; after a rebuilt instance pull it again (`ollama pull nomic-embed-text`).
- **Caddy's published ports are bound to `127.0.0.1` on the server** (`CADDY_BIND`). Nothing is open to the internet but SSH; the site is
  reached only through the tunnel. `SITE_ADDRESS` stays `:80` there: a hostname would make Caddy chase a certificate it cannot get and
  redirect the tunnel's plain HTTP in a loop.
- **Disk.** Oracle Linux's root file system is about 30 GB of the 47 GB boot volume (gotcha T16); `scripts/server-prepare.sh` runs
  `oci-growfs`. Without Gemma the images are what fill it (`docker system df`). If the volume is ever enlarged in the console,
  growing it needs a kernel rescan *before* `sudo /usr/libexec/oci-growfs -y` — growfs alone does nothing, because the kernel
  still sees the old size.
- **The icons and the manifest.** `index.html`, `manifest.webmanifest` and `appearance-init.js` are re-checked on every visit (`no-cache`); the
  hashed bundles are kept for a year; the icons under `/icons/` and `/favicon.ico` for a day (`caddy/frontend.static.caddy`). A new mark
  therefore reaches a phone that has already installed the app within a day, and a browser tab within a day too; Cloudflare caches by the
  same headers, so nothing needs purging. After a release that changes the guide the backend re-imports the knowledge base once and
  answers 503 on `/actuator/health` until it has (about eight minutes on the server): wait for the health check, do not restart it.

## Not yet configured

- Web search (Tavily) and the later sprints of version 2 (`v2-revamp-plan.md`).
- Mail on the server is Resend only; Mailpit runs in development.
