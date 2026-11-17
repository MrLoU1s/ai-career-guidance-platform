# Load tests (Decision 153)

Small k6 scripts that answer one question: how many students can the platform take at once? Nothing here is run by CI, and nothing here
may be pointed at the live site.

| Script | What it does | Pass |
|---|---|---|
| `sign-in-burst.js` | 100 students sign in within 10 seconds from 20 networks, then read their profile | no failed request, 95 % under 2 s |
| `wrong-password-flood.js` | 20 wrong-password sign-ins a second for a minute from many networks, while one student keeps reading | the reader stays under 2 s and never fails |

Run them against the laptop stack, straight at the backend's own port (`http://localhost:${BACKEND_PORT}`), because `ClientOrigin` trusts the
`X-Client-IP` header there and the scripts use it to pretend to be many networks. Through Caddy every request would carry one address of
origin and the per-network limit (30 addresses in 15 minutes) would hold the test up, which is the limit working, not a result.

    docker compose up -d                       # the dev stack; the first start re-embeds the knowledge base, about 8 minutes
    k6 run -e BASE=http://localhost:8080 -e EMAIL=<a test student> -e PASSWORD='<its password>' scripts/load/sign-in-burst.js

Make one test student first (Create your account, with Mailpit at `http://localhost:${MAILPIT_UI_PORT}` for the code). Do not use a real
student's address.

k6 is installed from <https://grafana.com/docs/k6/latest/set-up/install-k6/>, or run it with `docker run --rm -i grafana/k6 run - < script.js`
(then `BASE` must be an address the container can reach, such as `http://host.docker.internal:8080`).

A laptop is not the Oracle server (2 cores, shared with Postgres and the recommender), so read the numbers as relative. Record what you
measure in Chapter 5 with the machine it ran on.
