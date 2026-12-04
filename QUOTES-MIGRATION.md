# QuoteApp → OK Quotes

Migration plan for folding this service into the OfficeKind platform as **OK Quotes**, an
installable add-on surfaced inside the CRM.

**There is a second repository.** `ATPL-QuoteApp-UI` holds this service's Angular 21 front end —
quote list, add, edit, approve and report screens, plus the T&C library and template editors. The
CRM UI change (`add-opportunity-quotes-ui` in officekind-crm-ui) ports its *behaviour* onto the
shared `ok-*` components; it is a reference, not a source, because it has no i18n, uses Material
and Tailwind, and formats money and dates to the browser's locale rather than the tenant's. Nothing
in this document migrates that repository — it is read and left behind.

**This replaces `QUOTEAPP-INTEGRATION-TASK.md`.** That document should be deleted, not archived: it
contains a GitHub personal access token, the platform JWT secret and database passwords in plain
text. **Rotate that GitHub token** — it has been sitting in a loose file and the document reads as
though it was written to hand to a contractor. Nothing in this document is a credential; developers
take theirs from their own `~/.m2/settings.xml` and the deployment's environment file.

---

## What OK Quotes becomes

A quotation service that owns the sales document and nothing financial.

```
CRM (opportunity)  ──▶  OK Quotes  ──accepted──▶  Books (sales order)  ──▶  Invoice  ──▶  Ledger
                        non-posting               non-posting                posts
```

Three consequences worth being explicit about, because the old plan got each of them the other way
round:

1. **The CRM hosts it, not Books.** Salespeople quote; they do not open an accounting app. The
   screens live in `officekind-crm-ui` (`add-opportunity-quotes-ui`), calling this service directly
   from the browser with the platform JWT. `crm-api` gains no client — an add-on the host app
   depends on is not an add-on.
2. **An accepted quote becomes a sales order, not an invoice.** Invoicing at acceptance raises a
   receivable and an output-tax liability before anything is delivered. Books'
   `add-quote-to-sales-order` replaces the old `convert-to-invoice` endpoint, which in any case
   created invoices with no line items.
3. **Quotes stay pre-tax.** `QuoteHeader` has `totalQuantity` and `totalValue` and no tax fields,
   and that is correct, not an omission. Tax is determined once, in Books, at conversion. Do not add
   tax fields here.

## Two corrections to the old plan

- **Do not "upgrade Spring Boot to 4.0.6".** This service is already on **4.0.7**; Books is on
  4.0.6. The instruction as written is a downgrade.
- **`adventsys-platform-core` is at `1.1.0`**, a released version — not `1.0.0-SNAPSHOT`.

---

## What to keep, delete and change

**Keep — this is the half worth migrating.**

| Package | Why |
|---|---|
| `quote/` — `QuoteHeader`, `QuoteDetail`, `QuoteReport*` | The quote itself |
| `quote/QuoteTermsCondition` | The per-quote terms snapshot, grouped and ordered |
| `TcType`, `TcLibrary`, `TcTemplate`, `TcTemplateItem` | The terms library, templates and types. Nothing else in the platform has this, and it is the reason the product is worth selling |
| `config/BrevoEmailService` | Sending the quote. Keep, but see Open decisions |

**Delete — every one of these duplicates platform-service.**

`customer/entity/Customer`, `AppUser`, `AppRole`, `UserOrgAccess`, `Currency`;
`customer/config/JwtUtil`, `JwtFilter`, `SecurityConfig`, `SecurityHelper`;
`customer/controller/AuthController`, `AppUserController`, `AppRoleController`, `CustomerController`,
`SuperAdminController`; the whole `organization/` package.

OK Quotes issues no tokens and holds no users, customers or companies. Parties come from the
platform party master, which is also where CRM and Books get theirs — one company record, roles
added over time.

**Change.**

- `orgId` everywhere → `tenant_id` plus the platform party id. `orgId` is this app's private tenancy
  and it has to go; it is the single largest mechanical change in the migration.
- `QuoteHeader` gains **`opportunityId`** (nullable — a quote may exist without a deal) and
  **`validUntil`**. The CRM lists a deal's quotes by `opportunityId`; `validUntil` is what makes an
  expired quote visible as expired.
- `QuoteDetail` gains **`targetQuantity`** and **`orderedQuantity`**, and `QuoteHeader` a
  **`referenceStatus`** of `NOT_ORDERED` / `PARTLY_ORDERED` / `FULLY_ORDERED`. Only full conversion
  is supported in v1; the fields exist so partial ordering later needs no migration. **Books is the
  system of record for this status** — cache it for display, never compute it here, because only
  Books sees every order.
- `approvalStatus`, `submittedBy`, `approvedBy`, `rejectionReason` stay. A sales manager approving a
  discount is a sales action; Books' approval engine is for financial documents.

---

## Workstreams

### 1. Rename and restructure

- [x] `com.example.demo` → `com.officekind.quotes`; `DemoApplication` → `OkQuotesApplication`
- [x] `pom.xml`: groupId `com.officekind`, artifactId `ok-quotes`; add `adventsys-platform-core`
      `1.1.0` from GitHub Packages. **Leave Spring Boot at 4.0.7**
- [x] `application.properties` → `application.yml`; port 8095; every secret from the environment
      with no committed default
- [x] Adopt Flyway. The schema is currently Hibernate-managed, and every step below is a migration

### 2. Platform auth

- [x] `JwtAuthenticationFilter` and `JwtService` after crm-api's, byte-for-byte on the key
      derivation and claim names so one platform token works in both; permit only
      `/actuator/health`, `/v3/api-docs/**`, `/swagger-ui/**`. A token with no `tenantId` claim is
      refused rather than authenticated — everything here is tenant-scoped, so there is nothing
      such a caller could be allowed to do
- [x] The RLS stamp goes in with the policies, not before them. **Not** a `TenantRlsInterceptor`
      though: see *Row level security, and why it is not an interceptor*
- [ ] `GatewayHeaderAuthFilter`, for calls that arrive through the platform gateway rather than
      with a user's token
- [x] No login endpoint. Every token comes from platform-service
- [x] `GlobalExceptionHandler` and the `ApiResponse` envelope from `adventsys-platform-core`, so
      error shapes match CRM and Books. Every endpoint answers `{data, success, timestamp}` or
      `{error: {code, message}, success: false}`; the controllers catch nothing, and the handler is
      imported by `ExceptionHandlingConfig` because component scanning starts at
      `com.officekind.quotes` and would never find it. Registering it alone was not enough — see
      *What has actually been run*

### 3. Tenant isolation

- [x] `quotes` schema; `tenant_id` on every table, backfilled then `NOT NULL`
- [x] Row-level security policies on every table, matching the platform's
      `current_setting('app.current_tenant_id', true)` pattern — enabled **and forced**, V6
- [ ] Every repository method tenant-scoped; every service reading `TenantContext`
- [ ] A test proving one tenant cannot read another's quote by id. Verified by hand against a
      running service and against the database directly (see *What has actually been run*), not yet
      pinned down by a test in the suite

### 4. Drop the duplicated masters

- [x] `PlatformClient` forwarding `Authorization` and `X-Tenant-ID`, after the pattern Books and
      crm-api already use
- [x] Customers and companies read from the platform party master; `customerAccountId` on the quote
      becomes a platform party id
- [x] Users from JWT claims
- [x] Drop `customer`, `organization`, `organization_contact`, `app_user`, `app_role`,
      `user_org_access` — in a migration, after a row-count check that the platform holds the data

### 5. CRM and Books integration

- [ ] `opportunityId` on the quote; list quotes by it
- [x] `BooksClient` calling `POST /api/v1/books/sales-orders/from-quote` with the quote header **and
      its lines** (`quoteLineId`, `itemId` where known, description, quantity, unitPrice,
      discountPercent — and no tax fields; their absence is the contract)
- [x] Accept returns the created order number and the lines Books left incomplete, so the CRM can
      tell the salesperson the order needs finance
- [x] A failed hand-off leaves the quote accepted and un-ordered, visibly. Never a silent success
- [x] Refuse acceptance of a quote past `validUntil`, or require an explicit override. `valid_until`
      is new in V5; null means it does not expire, which is what every existing row says

### 6. Register as a plugin

- [x] Register in `platform.marketplace_plugins` with `plugin_key` `ok-quotes` and
      `supported_apps` **including `crm`** — the old plan had `["books","worklyhub"]`, which would
      hide it from the app that hosts it. Done in adventsys-platform-service, V102
- [x] `required_scopes`: `parties.view` and `users.view` — authorities that exist in
      `authz/CentralPermission`, not invented ones. Writing quotes is this service's own data, not
      a platform scope
- [x] Install per tenant through `platform.tenant_plugins`; the CRM reads that to decide whether the
      Quotes tab exists — which needed a new endpoint, because every existing one on that
      controller required `integrations.manage`
- [ ] OK Quotes refusing requests from a tenant that has not installed it. Hiding a tab is not a
      gate; the service itself should check, the way `AppAccessGuard` does for an app

#### Decided: the direct route, not the registry

The registry work is finished and merged, and is **not** switched on. OK Quotes signs the Books
hand-off with the shared `QUOTE_WEBHOOK_SECRET` (v1, a per-tenant key derived from it); Books runs
`BOOKS_PLUGIN_VERIFY_MODE=legacy`, its default. Everything needed for the other path exists —
platform-service's registry, Books' three-mode verifier, this service's v2 signer — and stays
dormant because `plugin.*` is unconfigured here.

Both paths need this service deployed, so that cost cancels out and the comparison is only what the
registry adds on top. What it adds is two more runtime dependencies on the critical path of
accepting a quote: platform-service to verify the call, and Keycloak to mint the token that fetches
the tenant secret. Three services where one would do, plus per-tenant install state that can be
silently wrong, to police a boundary between two first-party services that deploy from the same
pipeline onto the same box.

The security argument is weaker here than it looks. The master secret sits in
`/opt/officekind/.env.staging` beside the database passwords; anyone who can read it can reach
Postgres directly, so it is not the weak link. That inverts the moment a plugin runs outside this
infrastructure — which is exactly the trigger to switch.

What the shared secret genuinely cannot do is revoke: a holder of the master secret can derive any
tenant's key, rotation is a coordinated deploy, and an uninstall does not cut access off. That
matters once there is a second plugin, a third-party plugin, or a tenant who must be able to
revoke. The first of those three is the signal; the switch is then
`BOOKS_PLUGIN_VERIFY_MODE=both` plus three env vars here, following `deploy/plugins/CUTOVER.md` in
adventsys-platform-service. Not a project.

So the last box in workstream 6 stays open on purpose, and tasks 4.5 and 4.6 of
`add-plugin-registry` are deferred by decision rather than blocked.

### 7. Deployment

- [x] Dockerfile and compose on the platform network; port 8095, its own database — the
      Dockerfile could not build before this (no GitHub Packages auth for `adventsys-platform-core`,
      and `EXPOSE 8080` against a service on 8095). Runbook in `DEPLOY.md`
- [ ] Staging deploy following the same path as the other OfficeKind services
- [ ] End-to-end on staging: deal → quote → terms → submit → approve → accept → Books order number
      back in the CRM

---

## What has actually been run

Everything above the line is written; this is the part that has been watched working, against
PostgreSQL 16 in a throwaway container on 2026-12-04.

**The migrations, both ways in.** An empty database runs `V1`–`V4` and ends with the eight tables
the service keeps; a database already holding the pre-Flyway tables records `V1` as applied,
runs `V2`–`V4`, and lands on the same eight. `ddl-auto=validate` then passes on both, so the
entities and the SQL agree. `V1` is a real create script now — generated from the pre-migration
entities, not written by hand — so the "a fresh database does not work yet" caveat is gone.

**The authentication boundary.** With the service up on 8095:

| | |
|---|---|
| no token | 403 |
| `X-Org-Id` / `X-User-Id` headers, no token — the old way in | 403 |
| valid header and payload, broken signature | 403 |
| validly signed token with no `tenantId` claim | 403 |
| valid token | 200 |
| `/actuator/health` | 200, no token |

**Tenant isolation.** Three quotes seeded directly into the database across two tenants. The
tenant-A token lists only A's two; the tenant-B token lists only B's one; a third tenant sees an
empty list. Tenant B asking for A's quote by reference gets a 404, not a 403 — the row is not
hidden from them, it does not exist for them.

### Registering as a plugin, which took more than a row

Done in **adventsys-platform-service**, not here: `marketplace_plugins` is the platform's table.
Branch `feat/register-ok-quotes-plugin`, commit `4a496f7`.

`marketplace_plugins` has existed since V27 with entities, repositories, a service and two
controllers over it, and **not one row**. OK Quotes is the first plugin, so V102 is also the first
time that table gets used for what it was built for.

**A plugin, not an app.** `platform.tenant_apps` (V91) answers "does this tenant subscribe to CRM,
and may this user open it" — a tile in Central and a gate in front of a whole service. Quotes is
not that. It is hosted inside CRM, reached from CRM's own navigation, and meaningless without it: a
tenant with Quotes and no CRM has nowhere to put a quote. That is an add-on to an app, which is
what `tenant_plugins` models.

`supported_apps` is `["crm"]`, correcting the earlier plan's `["books","worklyhub"]` — either would
have hidden the plugin from the one app that hosts it. Books is on the other side of the hand-off,
which makes it a dependency, not a host. `webhook_url` is null because nothing in the platform
needs to call OK Quotes; the traffic runs the other way.

#### The registration was worth nothing on its own

Every endpoint on `TenantPluginController`, the `GET` included, requires `integrations.manage`. So
the question this whole item exists to make answerable — *does this tenant have Quotes* — could
only be asked by an administrator. The CRM asks it to decide whether to draw a tab, for a
salesperson who will never hold that authority. In practice that means the tab gets drawn for
everyone and the registration means nothing.

`GET /api/v1/platform/tenant/plugins/installed` returns just the active plugin keys for the
caller's own tenant, with a method-level `isAuthenticated()` that deliberately overrides the
class-level guard. Keys only: an installation's `configuration` can hold a plugin's own settings.

#### And installing was broken three ways

All the same mistake — letting a database constraint answer a question the service can answer:

- installing an unregistered key hit the foreign key to `marketplace_plugins` → **500**
- installing one twice hit `UNIQUE (tenant_id, plugin_key)` → **500**
- `uninstall` only marks the row deleted, and that constraint still counts it, so **a plugin
  removed once could never be installed again**

Now an unknown key is a 404 naming it, a repeat install is idempotent and returns the existing
installation, and a removed plugin installs again by reactivating its row. Six tests cover this and
the authority split; there were none for the area before.

#### Verified against a real platform-service

On a throwaway Postgres and Redis: V1–V102 apply, the row registers with `supported_apps ["crm"]`,
and then

| | |
|---|---|
| catalogue, EMPLOYEE token | 200, lists `ok-quotes` |
| administrator view, EMPLOYEE | 403 |
| `/installed`, EMPLOYEE | 200, `[]` |
| `/installed`, no token | 403 |
| install as SUPER_ADMIN | 201 |
| `/installed`, EMPLOYEE, after install | 200, `["ok-quotes"]` |
| `/installed`, another tenant's EMPLOYEE | 200, `[]` |
| uninstall, then install again | works |

**What this does not do.** Hiding a tab is not a gate. Nothing stops a request reaching OK Quotes
from a tenant that never installed the plugin — the service does not check, and the CRM UI deciding
not to draw a link is a decision in a browser. The service should check it itself, the way
`AppAccessGuard` does for an app, and that is the next thing in this workstream rather than a
detail.

### Row level security, and why it is not an interceptor

V2 said RLS would come "with the interceptor". V6 is the policies, and the stamp arrives with them
— but not as an interceptor, because that design does not work.

**The obvious implementation is broken.** A `HandlerInterceptor` running
`SET app.current_tenant_id` through a JdbcTemplate in `preHandle` borrows a connection, sets the
session variable on it, and returns it to the pool. The JPA transaction that follows is free to
pick a *different* connection, one that never got the SET. HikariCP's per-thread affinity means the
same thread usually gets its connection straight back, so it passes every single-threaded test.
crm-api shipped exactly that and measured five of eight concurrent requests running their
transaction against a connection carrying another tenant's value. `TenantAwareDataSource` stamps on
connection acquisition instead, which is the only point that can honestly promise the setting is
true when the query runs. Ported from crm-api, including the reasoning.

Every acquisition is stamped, not only the tenant-scoped ones: a pooled connection keeps its
session variable, so skipping the stamp would leave the previous request's tenant in place. With no
tenant in context the value is stamped empty, which is the branch the policies permit — that is
what lets Flyway run, V6 itself included.

**One deliberate difference from crm-api's version,** which treats a tenant id that is not a UUID
as no tenant at all. Here that would be a silent hole: an empty stamp lands on the permissive
branch, so a tenant whose id did not parse would get no database-level isolation while appearing to
work. The id is stamped as it stands — it is bound as a parameter, so nothing reaches the SQL text,
and it arrives from a signature this service verified.

#### The two ways RLS is silently inert, both of which were met

RLS does not fail loudly. It gets configured, reports itself as enabled, and does nothing, while
every query keeps returning the right rows because the repositories filter by tenant anyway.

1. **The table's owner is exempt** unless `FORCE ROW LEVEL SECURITY` is also set, and this
   application owns its tables — the same database user backs the datasource and Flyway. crm-api
   ran with RLS enabled and unenforced from V1 to V12 for precisely this reason. V6 therefore does
   `ENABLE`, the policy, and `FORCE` in one loop; splitting them would reproduce a bug whose whole
   character is that it looks like it works.
2. **The connecting role bypasses it.** A superuser, or any role with `BYPASSRLS`, ignores every
   policy, and FORCE does not apply to it. **This is what the first test run hit.** With all eight
   tables enabled, forced and holding a policy, tenant A still read tenant B's row — because the
   Postgres container's default user is a superuser. Nothing in the configuration was wrong and
   nothing said a thing.

That second one is why `RlsEnforcementCheck` exists: at startup it asks whether the connecting role
can be subject to policies at all, and whether every tenant-scoped table has an enforced one. It
warns rather than refuses to start, because a local database is usually the container's superuser
and making that fatal would mean either a service nobody can run locally or a flag everybody sets
and forgets. Both branches were confirmed to fire — the warning as the superuser, the clean line as
the owner role.

#### What the database refuses, verified directly

As a role created `NOSUPERUSER NOBYPASSRLS` that owns the schema, with
`app.current_tenant_id` set and **no tenant filter in the SQL at all**:

| | |
|---|---|
| `SELECT` as tenant A | only A's rows |
| `SELECT` as tenant B | only B's rows |
| A reading B's row by primary key | 0 rows |
| A inserting a row with B's `tenant_id` | `ERROR: new row violates row-level security policy` |
| A updating B's row | 0 rows |
| A deleting B's row | 0 rows |
| A moving its own row to tenant B | `ERROR: new row violates row-level security policy` |
| A inserting its own row | accepted |
| any of the above with no tenant set | all rows — the migration hatch |

Writes are covered without a `WITH CHECK` clause: PostgreSQL reuses the `USING` expression for it,
which makes a cross-tenant `INSERT` or `UPDATE` an error rather than a silent write.

#### Through the application

Running as the non-superuser owner, with RLS genuinely enforced: every endpoint still answers —
reads, writes, the approval flow and the Books hand-off — and tenant A's list holds nine quotes
while tenant B's holds one.

Then the case the interceptor design fails: **60 concurrent requests alternating between two
tenants, each checked for exactly its own row count. No mismatches.** The same run with a
deliberately wrong expected count reported 30, so the check can detect a failure and the clean run
meant something.

The hatch is still a hatch. Any future code that reaches the database with no tenant in context
sees every tenant's rows — worth remembering when the first background job is added.

### The hand-off to Books

`POST /api/v1/books/sales-orders/from-quote` does not exist yet — it is specified in
officekind-books `add-quote-to-sales-order` and unbuilt. So this side was verified against a stub
that implements Books' `QuoteWebhookGuard` verification exactly, byte for byte, which is the part
of the contract that can disagree.

**What acceptance does.** `PUT /api/quotes/{id}/accept` records the acceptance, commits, and then
asks Books for the order. Committing first is the whole design: in one transaction a Books failure
would roll back the acceptance, so a customer who said yes — and was told so — would find the quote
unaccepted the next morning. It would also hold a database connection open for the length of an
HTTP call to another service. The cost is the state this is built around, a quote that is accepted
and not ordered, which is a real state of the world rather than a bug.

Refused: a quote already accepted (the one-way door), one that was rejected, one still waiting for
approval — accepting that would commit the tenant to a discount its own approver has not agreed to —
and one past `valid_until`.

**A quote in DRAFT can be accepted, and that is a judgement call worth flagging.** There is no
"sent to the customer" state in this model, so there is nothing to check that a draft was ever
shown to anyone. Requiring APPROVED instead would stop any tenant that does not use the approval
step from accepting anything at all, which is worse. When a sent/issued state exists, accept should
require it.

**A failed hand-off is visible, and retrying it is a person's decision.** Nothing retries
automatically: a client that quietly re-sent a call which may already have created an order is how
a customer ends up with two. `POST /api/quotes/{id}/order` is the deliberate retry.

| what Books said | handoff status | what the person is told |
|---|---|---|
| 201 with an order number | `SENT` | "Order SO-… created" |
| 201, some lines without tax | `SENT` | "Order SO-… created, but 1 line(s) need a tax group before it can be confirmed: …" |
| 409, quantity already ordered | `ALREADY_ORDERED` | the order exists and this service has no number for it; retry is refused, because it can only conflict again |
| 500, or unreachable, or no order number in the reply | `FAILED` | why, and that the order can be created once that is resolved |

`ALREADY_ORDERED` is deliberately not `FAILED`. `FAILED` means "try again"; this one means someone
has to find the order in Books and reconcile, and it is logged at ERROR because an order exists
that this service cannot name.

Accept answers 200 in every one of those rows, because the acceptance is the operation and it
succeeded. The envelope's `message` carries the warning and the quote carries
`booksHandoffStatus`. A response that looked like a clean success while no order existed is the one
outcome this must never produce.

**What the stub proved.** Signing covers what it should: with a correct signature, altering a unit
price, a quantity, the line list or the tenant id in the body afterwards is rejected 401, as is a
400-second-old timestamp and the same body signed with the wrong secret. The untouched request
verifies. The request also carries no tax fields at all, which the stub asserts.

One defect found by running it, and it is the worst available shape: the first successful hand-off
answered **500 after the order had been created in Books**. `open-in-view` is off, correctly, so the
quote returned from the transaction was detached by the time Jackson serialised it and the lazy
`quoteDetails` collection threw. The order existed and the caller was told the request failed.
Collections are now initialised inside the transaction that returns them.

Flyway also refused to start once, mid-session, with a checksum mismatch on V5 — because V5 had
been edited after being applied. That is validation working, and worth knowing it is on.

### The envelope, and what registering one handler broke

Added after the migrations, in the same spirit: written, then run.

Every endpoint now answers `{"data": ..., "success": true, "timestamp": ...}`, and every failure
answers `{"error": {"code": ..., "message": ...}, "success": false}` with a status that means
something. The controllers catch nothing at all. What they used to do was wrap each method in
`catch (Exception)`, print to `System.err` with an emoji, and answer 500 — so a missing quote, a
malformed body and a dropped database connection were one thing to the caller, and the stack trace
went somewhere no aggregator reads. Several methods also caught `RuntimeException` and answered
404, which turned any bug at all into "not found".

**Registering platform-core's handler was not sufficient; on its own it made things worse.** That
handler ends in a `catch`-all on `Exception`, which is exactly what lets the controllers stop
catching — but it also beats Spring MVC's own resolvers, which would have answered 400, 404, 405
and 415. So with the handler in and nothing else, *every* malformed request became
`500 INTERNAL_ERROR`: a typo'd URL, a truncated JSON body and a database that had fallen over all
read the same to the UI and to anything watching the error rate. `BadRequestAdvice` sits ahead of
it, the way crm-api's `DisconnectedClientAdvice` does, and answers:

| request | was | is |
|---|---|---|
| unmapped URL | 500 | 404 `NOT_FOUND` |
| wrong method | 500 | 405 `METHOD_NOT_ALLOWED` |
| malformed or absent JSON body | 500 | 400 `MALFORMED_BODY` |
| non-JSON content type | 500 | 415 `UNSUPPORTED_MEDIA_TYPE` |
| a path variable that is not a UUID | 500 | 400 `BAD_PARAMETER`, naming it |
| deleting a clause a template still uses | 500 | 409 `IN_USE` |

Four defects turned up while checking it, none of them to do with the envelope:

- **The report endpoint had never worked without a customer filter.** The query read
  `:customerName IS NULL OR LOWER(q.customerName) LIKE LOWER(CONCAT('%', :customerName, '%'))`,
  which looks right and is not: with a null bound into a string function PostgreSQL cannot infer
  the parameter's type, sends it as `bytea`, and the statement dies on
  `function lower(bytea) does not exist`. The filter is optional in the UI, so this was the common
  case. Fixed by passing an empty string and dropping the null branch.
- **An empty report request body was a `NullPointerException`**, because `resolveDateRange`
  switched straight on `durationType`. A `CUSTOM` range with no dates passed two nulls into the
  query rather than saying what was missing. Both are 400s now, naming the field.
- **The Brevo email body was built by string interpolation**, with only `htmlContent` escaped —
  for double quotes, and not for backslashes. A customer called `Smith "Bob" Ltd` produced invalid
  JSON and an email that silently never arrived. Jackson builds it now. The HTTP client also had
  no timeout, which matters because the callers are inside `@Transactional` methods: a Brevo that
  accepted the connection and then said nothing would hold a database transaction open
  indefinitely.
- **`@ConditionalOnMissingBean` on the `ObjectMapper` bean is unreliable** outside an
  auto-configuration. One restart failed with "required a bean of type ObjectMapper that could not
  be found" and the next succeeded. Removed: nothing else defines one, so it guarded nothing.

Also removed two more `@CrossOrigin` annotations naming a Netlify deploy preview of the old
standalone app, which had survived in the terms and quote-reference controllers.

Verified on a cold start against an empty database: ten endpoints answering with the envelope, ten
error paths answering with the right status, deletes returning 200 with `data: null` the way
crm-api's do, and the generated Spring Security password that `spring-boot-starter-security` logs
confirmed not to be a way in (basic auth with it gets 403).

### What that run cost to find

Four things that compiled cleanly and would have failed on first start, all of them now fixed:

1. **Flyway never ran.** Boot 4 moved the auto-configurations out of `spring-boot-autoconfigure`
   into a module per technology. `flyway-core` alone sits on the classpath doing nothing: the app
   starts, Hibernate validates against whatever is already there, and nothing anywhere says the
   migrations were skipped. Needs `org.springframework.boot:spring-boot-flyway`, which crm-api and
   books both carry.
2. **No Jackson 2 `ObjectMapper` bean.** Boot 4 auto-configures Jackson 3
   (`tools.jackson.databind.ObjectMapper`), so a `com.fasterxml.jackson` mapper has to be declared
   — and platform-core's own auto-configuration wants one too. `PlatformClient` now reads
   platform replies as strings and parses them here, the way crm-api does, rather than letting a
   message converter decide which of the two Jackson majors on the classpath to reach for.
3. **`spring-boot-starter-mail` missing.** platform-core registers a `documentEmailService` taking
   a `JavaMailSender`. Nothing here sends mail through SMTP — quotes go out via Brevo's HTTP API —
   but the type has to be on the classpath or the context will not build.
4. **`/actuator/health` returned 403.** `SecurityConfig` permits it and compose will health-check
   it, but without `spring-boot-starter-actuator` the endpoint does not exist, so it fell through
   to `anyRequest().authenticated()`.

The pattern is worth naming: all four are *absences*. Nothing was wrong with the code that was
written — what was missing was a dependency or a bean that only a running context asks for. No
amount of reading finds those.

### Still not run

- Anything that calls platform-service. `PlatformClient` is exercised only by not being reached:
  with nothing on 8090, a quote cannot be created, because creating one resolves a party first.
- The approver notification, which needs both platform-service and a service credential.
- Any write path at all, for the same reason.
- RLS, which does not exist yet.

---

## The Books contract

```
POST /api/v1/books/sales-orders/from-quote
X-Webhook-Timestamp: <epoch seconds>
X-Webhook-Signature: <hex HMAC-SHA256(tenantKey, timestamp + "\n" + signedPayload)>

header: quoteId, quoteNumber, tenantId, customerAccountId, currency, expectedDate, notes
lines[]: quoteLineId, itemId?, description, quantity, unitPrice, discountPercent

→ 201  { order: <the created DRAFT sales order>, incompleteLines: [<descriptions>] }
→ 409  the quote's quantity is already ordered, naming the existing order
```

**There is no order number in that reply, and there should not be.** Books draws a sales order's
number when the order is *confirmed*, because gap-free numbering cannot spend a number on a draft
that may be deleted. So `order.orderNumber` is null here and `order.id` is what identifies the
order — this service stores both and shows the number once it appears. An earlier version of this
document promised "its orderNumber", and this client was written to treat a missing one as a failed
hand-off; that would have failed every hand-off there is.

Books determines tax, place of supply and supply type itself and ignores any tax figure sent. A
line whose tax Books cannot resolve is created `incomplete`, which blocks confirmation until
finance sets a tax group — that is what `incompleteLines` names. See `add-quote-to-sales-order` in
officekind-books.

**Authentication: the two sides agree.** Books' `QuoteWebhookGuard` verifies the per-tenant
signature this client sends — checked against the guard on `origin/staging`, not inferred:

- the tenant key is `HMAC-SHA256(masterSecret, "quote-webhook|" + tenantId)`, derived independently
  on each side, so the master secret never travels and a key issued for one tenant is useless
  against another;
- the signature is `HMAC-SHA256(tenantKey, timestamp + "\n" + signedPayload)`, hex, with epoch
  seconds in `X-Webhook-Timestamp`;
- Books rejects a timestamp more than 300 seconds (`QuoteWebhookGuard.TOLERANCE_SECONDS`) from its
  own clock, and compares in constant time.

Two earlier versions of this paragraph were wrong in opposite directions — one said the call
carries an `X-Webhook-Token` bearer token, the next said the guard did not verify a signature at
all. Both were written from a stale checkout of Books. It does.

Where this is heading: the plugin registry (platform `add-plugin-registry`, tasks 4.3–4.4) replaces
this scheme with v2 signing — `"v2\n" + timestamp + "\n" + tenantId + "\n" + pluginId + "\n" +
METHOD + "\n" + path + "\n" + hex(SHA-256(rawBody))` — verified by platform-core's
`PluginCallGuard` against a per-tenant secret the registry issues and rotates, with a Books
`verify-mode` of `legacy | both | registry` so the two services can be deployed in either order.
Signing the raw body is the better design (it removes the canonicalisation problem below
entirely); until it lands, the scheme above is what both sides run.

`signedPayload` is where the two sides must agree exactly. Books' existing webhook signs four
header fields; this one **also signs the lines**, because they carry the money — without them a
body altered in transit could change a quantity or a unit price and still verify. The form, which
the Books side has to build identically:

```
tenantId 
 quoteId 
 quoteNumber 
 customerAccountId 
 <lineCount>
then, per line in request order:
  
 quoteLineId | quantity | unitPrice | discountPercent
```

Every number is `setScale(4, HALF_UP).toPlainString()` and a null reads as `0.0000`. That is the
pedantic part and it is deliberate: `BigDecimal.toString()` renders the same value as `1.5` or
`1.50` depending on where it came from, and a canonical form that disagrees on one digit fails as a
401 that looks exactly like a wrong secret.

The alternative worth knowing about is signing the raw request body, the way Stripe and GitHub do,
which removes the canonicalisation problem entirely. It is the better design and was not chosen
here only because it needs the Books side to read the unparsed body, which could not be changed or
tested from this repository.

## Ports

```
8090  adventsys-platform-service
8095  ok-quotes (this service)
8100  officekind-books
8200  officekind-crm-api
4200  officekind-crm-ui / Central
```

## Open decisions

1. **The quote PDF.** Rendered today in the browser, by `shared/pdf.service.ts` in
   **`ATPL-QuoteApp-UI`** using jsPDF — not server-side here, as an earlier draft of this document
   said. Books renders invoice PDFs in-house with PDFBox and zxing. Two defensible answers: keep it
   client-side and port the jsPDF service into the CRM UI, or render it here and match Books. The
   second is better if the quote PDF ever needs a signature or a QR code, and worse if it needs to
   change often. Decide before the PDF work starts.
2. **Sending.** Brevo is wired up here, but the CRM already owns verified per-tenant sending domains
   with DKIM checks. Sending a customer-facing document from a tenant's own domain probably belongs
   on that path, which would make Brevo an interim answer. Needs a decision before the PDF work, not
   after.
3. **Quote versioning.** The CRM change assumes an accepted quote is final and a revision is a new
   version. The version chain is not modelled yet and is this service's change.
4. **Whether a quote can exist without a deal.** `opportunityId` is nullable here, which allows it.
   If the answer is no, make it required and say so, because it changes the CRM's create flow.
