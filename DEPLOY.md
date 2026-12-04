# Deploying OK Quotes to staging

The service has never been deployed. This is the first one, and it follows the same path as
`officekind-books`: a per-repo directory under `/opt/officekind`, a `docker-compose.yml` that
reads the shared `/opt/officekind/.env.staging`, and `network_mode: host`.

Staging box: `wh-ora10` (10.0.10.12). Its public IP is NAT'd and the databases publish on
loopback only, so everything below runs on the box over SSH.

## What this deploy does and does not include

It brings the service up on `localhost:8095`, runs its Flyway chain against a new database, and
makes the quote → Books hand-off exercisable.

It adds **no public hostname**. Nothing calls OK Quotes except a browser, and the CRM UI's Quotes
screens do not exist yet, so an nginx server block and a Cloudflare hostname would route to a
service no one can reach. Both come with the UI — see *When the UI lands* at the end.

## Preconditions

| Check | Command | Expected |
|---|---|---|
| Port free | `ss -ltn \| grep :8095` | no output |
| Books up | `curl -sf localhost:8100/actuator/health` | `{"status":"UP"}` |
| Platform up | `curl -sf localhost:8090/actuator/health` | `{"status":"UP"}` |
| Hand-off secret set | `grep -c '^QUOTE_WEBHOOK_SECRET=.\+' /opt/officekind/.env.staging` | `1` |
| Packages token set | `grep -c '^GITHUB_PAT=.\+' /opt/officekind/.env.staging` | `1` |

`QUOTE_WEBHOOK_SECRET` is already in the env file and already handed to `ok-books`, so both sides
derive the same per-tenant key. Do not regenerate it — that would break Books' side until it
restarts.

## 1. The database

`ok-postgres` (container, published `127.0.0.1:5434`) is the OfficeKind database server; it holds
`officekind_books` today. Quotes gets its own database on the same server rather than its own
server: one more Postgres container for one more service buys nothing here, and `ok-backup`
already covers this one.

One role, which owns the database. Unlike Books there is no separate non-owner app role: V6 sets
`FORCE ROW LEVEL SECURITY`, which makes the policies apply to the owner too, so the usual reason
to split datasource and Flyway users does not apply.

There is **no `postgres` role** on this server. The container was created with
`POSTGRES_USER: ${BOOKS_DB_USER}`, so the superuser is whatever that env var holds — `psql -U
postgres` fails with `role "postgres" does not exist`. (A `postgres` *database* exists, which makes
the mistake look like a connection problem rather than a wrong user.)

```sh
SU=$(grep -m1 '^BOOKS_DB_USER=' /opt/officekind/.env.staging | cut -d= -f2-)

# Alphanumeric only, so single-quoting in SQL and in the env file is unambiguous.
QPW=$(openssl rand -base64 48 | tr -dc 'A-Za-z0-9' | head -c 32)

docker exec -i ok-postgres psql -U "$SU" -d officekind_books -v ON_ERROR_STOP=1 <<SQL
CREATE ROLE okquotes LOGIN PASSWORD '$QPW';
SQL
docker exec -i ok-postgres psql -U "$SU" -d officekind_books -v ON_ERROR_STOP=1 <<SQL
CREATE DATABASE okquotes_db OWNER okquotes;
SQL
```

`CREATE DATABASE` cannot run inside a transaction block, which is why it is a second `psql`
invocation rather than two statements in one heredoc.

Flyway creates the `quotes` schema itself (`spring.flyway.schemas: quotes`) as the owning role, so
nothing else needs granting. An empty database runs `V1`–`V6` in order; `baseline-on-migrate` is
for the other case, a database that already holds the pre-Flyway tables.

Then add quotes to the backup rota. This is **two** edits, not one: the script carries the row,
but `ok-backup` passes credentials through an explicit `environment:` allow-list, so a row naming
env vars the container cannot see would only ever log `SKIP quotes`.

In `/opt/officekind/backup-postgres.sh`, after the `keycloak` row:

```
quotes    5434 okquotes_db       QUOTES_DB_USER       QUOTES_DB_PASSWORD
```

In `/opt/officekind/docker-compose.infra.yml`, in `ok-backup`'s `environment:` after
`KC_DB_PASSWORD`:

```yaml
      QUOTES_DB_USER: ${QUOTES_DB_USER}
      QUOTES_DB_PASSWORD: ${QUOTES_DB_PASSWORD}
```

Then **recreate** rather than restart — a restart keeps the old environment:

```sh
cd /opt/officekind
docker compose -f docker-compose.infra.yml --env-file /opt/officekind/.env.staging \
  up -d --no-deps ok-backup
docker exec ok-backup printenv QUOTES_DB_USER   # must print okquotes
```

While you are in that file: the rota covers worklyhub, platform, books and keycloak — **not crm**,
whose database holds real leads from the officekind.com holding page. Out of scope here, worth
fixing.

## 2. Environment

Append to `/opt/officekind/.env.staging`. Everything else the service needs — `JWT_SECRET`,
`PLATFORM_SERVICE_URL`, `BOOKS_SERVICE_URL`, `QUOTE_WEBHOOK_SECRET`, `BREVO_*`, `GITHUB_PAT` — is
already there and shared.

```
QUOTES_DB_URL=jdbc:postgresql://localhost:5434/okquotes_db
QUOTES_DB_USER=okquotes
QUOTES_DB_PASSWORD=<the password from step 1>
QUOTES_PORT=8095
QUOTES_CORS_ORIGINS=https://crm-staging.officekind.com
QUOTES_APPROVER_ROLE=MANAGER
```

`QUOTES_APPROVER_ROLE` is a real choice, not a default to accept blindly: it decides whose inbox
gets "a quote needs approval". The platform's role set is fixed and none of them says "approves
quotes".

## 3. Deploy

The box authenticates to GitHub with a **per-repo deploy key** and an `~/.ssh/config` host alias
per repo. A plain `git@github.com:` clone uses the default key, which is scoped to
adventsys-platform-ui and cannot read this repo. A key was generated for it on 2026-12-04 and
registered read-only on the repo; the host alias is `github.com-atpl-quoteapp`. Note the repo's
actual casing: `ATPL-QuoteApp-Springboot`.

```sh
cd /opt/officekind
git clone git@github.com-atpl-quoteapp:AtplApplicationsGitHub/ATPL-QuoteApp-Springboot.git ok-quotes
cd ok-quotes && git checkout <the merged branch>
docker compose --env-file /opt/officekind/.env.staging up -d --build
```

If the key is ever lost, regenerate it as `~/.ssh/id_ed25519_atpl-quoteapp`, add the matching
`Host github.com-atpl-quoteapp` block with `IdentitiesOnly yes`, and register the public half as a
read-only deploy key on the repo.

The build resolves the private `adventsys-platform-core:1.6.0` from GitHub Packages using
`GITHUB_PAT` as a build arg, read through `ci/maven-settings.xml`. Both live only in the discarded
build stage. This mirrors Books; the CRM UI uses a BuildKit secret for the same job, which is the
better pattern — worth unifying, but not while introducing a third variant.

Expect the first build to take several minutes: `dependency:go-offline` fetches the whole Spring
Boot 4 tree before `src` is even copied.

## 4. Verify

```sh
docker logs ok-quotes 2>&1 | grep -i "flyway\|Started OkQuotes\|ERROR" | head -20
curl -sf localhost:8095/actuator/health
docker exec ok-postgres psql -U okquotes -d okquotes_db \
  -c "SELECT version, description, success FROM quotes.flyway_schema_history ORDER BY installed_rank;"
```

Six migrations, all `success = t`, ending on `V6`. Then that RLS is actually on — the thing V6's
own comment warns is easy to get silently wrong:

```sh
docker exec ok-postgres psql -U okquotes -d okquotes_db -c \
  "SELECT relname, relrowsecurity, relforcerowsecurity FROM pg_class
    WHERE relnamespace = 'quotes'::regnamespace AND relkind = 'r' ORDER BY relname;"
```

Both flags true on all eight tenant-scoped tables. `relforcerowsecurity = f` means RLS is enabled
and completely unenforced for the owning role, which is the failure mode that looks like it works.

## 5. The hand-off does not work yet, and this is why

Deploying this service is not enough to make a quote become a sales order. **Books does not have
the endpoint.** Checked on 2026-12-04 against the running `ok-books` (staging, `d3595301`):

```
POST /api/v1/books/sales-orders/from-quote        -> 403
POST /api/v1/books/definitely-not-a-path          -> 403
```

The same 403 for a path that cannot exist is the tell: it is Spring Security's blanket deny for an
unmatched route, not a signature refusal. The deployed Books has only the old
`/api/v1/books/quotes/convert-to-invoice`. The new endpoint is **books PR #516**, unmerged.

So the order is fixed, the way crm-api must deploy before crm-ui:

1. books #515 (`platform-core 1.6.0`) and #516 (`from-quote`) merge to `staging`.
2. `ok-books` redeploys. `BOOKS_PLUGIN_VERIFY_MODE` stays unset — its default is `legacy`, which is
   the shared-secret path this service signs with.
3. Only then can an accepted quote reach Books.

Until step 2, an accepted quote will fail at the hand-off. Nothing is corrupted by that — the quote
stays accepted and the hand-off is retriable — but it will not produce an order number.

### What can be checked today

That the deployed build signs the shared-secret (v1) scheme, which it does by construction: the v2
signer is **not in this branch at all** (it is this repo's PR #2, unmerged), so there is no startup
line reporting a scheme and no way for it to pick the registry path.

```sh
docker exec ok-quotes printenv PLUGIN_ID   # must be empty
docker exec ok-books  printenv BOOKS_PLUGIN_VERIFY_MODE   # must be empty -> legacy
grep -n 'X-Webhook-Signature' /opt/officekind/ok-quotes/src/main/java/com/officekind/quotes/books/BooksClient.java
```

The end-to-end journey — deal → quote → terms → submit → approve → accept → an order number back in
the CRM — additionally needs the CRM UI's Quotes screens, which do not exist yet.

## Rollback

Nothing here touches an existing service's data. In reverse:

```sh
cd /opt/officekind/ok-quotes && docker compose down
docker exec -i ok-postgres psql -U postgres <<'SQL'
DROP DATABASE IF EXISTS okquotes_db;
DROP ROLE IF EXISTS okquotes;
SQL
```

Then remove the `QUOTES_*` lines from `.env.staging` and the `quotes` row from
`backup-postgres.sh`. `ok-books` is unaffected throughout: it gains a caller, and loses it again.

## When the UI lands

Three things, none of which belong in this deploy:

1. An nginx server block in `/opt/officekind/nginx/staging.conf` for
   `quotes-api-staging.officekind.com` → `http://localhost:8095`, following the `crm-api-staging`
   block, plus the hostname added to the certificate's `server_name` list.
2. The hostname on the Cloudflare tunnel. `ok-cloudflared` mounts no local config, so its ingress
   is configured in the Cloudflare dashboard, not in a file on the box.
3. `QUOTES_CORS_ORIGINS` is already set to the CRM UI's origin, so that needs no change.
