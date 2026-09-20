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
