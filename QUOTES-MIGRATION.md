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

- [ ] `com.example.demo` → `com.officekind.quotes`; `DemoApplication` → `OkQuotesApplication`
- [ ] `pom.xml`: groupId `com.officekind`, artifactId `ok-quotes`; add `adventsys-platform-core`
      `1.1.0` from GitHub Packages. **Leave Spring Boot at 4.0.7**
- [ ] `application.properties` → `application.yml`; port 8095; every secret from the environment
      with no committed default
- [ ] Adopt Flyway. The schema is currently Hibernate-managed, and every step below is a migration

### 2. Platform auth

- [ ] Take `JwtAuthenticationFilter`, `GatewayHeaderAuthFilter`, `TenantRlsInterceptor` and
      `JwtService` patterns from platform-service; permit only `/actuator/health`, `/v3/api-docs/**`,
      `/swagger-ui/**`
- [ ] No login endpoint. Every token comes from platform-service
- [ ] `GlobalExceptionHandler` and the `ApiResponse` envelope from `adventsys-platform-core`, so
      error shapes match CRM and Books

### 3. Tenant isolation

- [ ] `quotes` schema; `tenant_id` on every table, backfilled then `NOT NULL`
- [ ] Row-level security policies on every table, matching the platform's
      `current_setting('app.current_tenant_id', true)` pattern
- [ ] Every repository method tenant-scoped; every service reading `TenantContext`
- [ ] A test proving one tenant cannot read another's quote by id

### 4. Drop the duplicated masters

- [ ] `PlatformClient` forwarding `Authorization` and `X-Tenant-ID`, after the pattern Books and
      crm-api already use
- [ ] Customers and companies read from the platform party master; `customerAccountId` on the quote
      becomes a platform party id
- [ ] Users from JWT claims
- [ ] Drop `customer`, `organization`, `organization_contact`, `app_user`, `app_role`,
      `user_org_access` — in a migration, after a row-count check that the platform holds the data

### 5. CRM and Books integration

- [ ] `opportunityId` on the quote; list quotes by it
- [ ] `BooksClient` calling `POST /api/v1/books/sales-orders/from-quote` with the quote header **and
      its lines** (`quoteLineId`, `itemId` where known, description, quantity, unitPrice,
      discountPercent — and no tax fields; their absence is the contract)
- [ ] Accept returns the created order number and the lines Books left incomplete, so the CRM can
      tell the salesperson the order needs finance
- [ ] A failed hand-off leaves the quote accepted and un-ordered, visibly. Never a silent success
- [ ] Refuse acceptance of a quote past `validUntil`, or require an explicit override

### 6. Register as a plugin

- [ ] Register in `platform.marketplace_plugins` with `plugin_key` `ok-quotes` and
      `supported_apps` **including `crm`** — the old plan had `["books","worklyhub"]`, which would
      hide it from the app that hosts it
- [ ] `required_scopes`: read parties, write quotes
- [ ] Install per tenant through `platform.tenant_plugins`; the CRM reads that to decide whether the
      Quotes tab exists

### 7. Deployment

- [ ] Dockerfile and compose on the platform network; port 8095, its own database
- [ ] Staging deploy following the same path as the other OfficeKind services
- [ ] End-to-end on staging: deal → quote → terms → submit → approve → accept → Books order number
      back in the CRM

---

## The Books contract

```
POST /api/v1/books/sales-orders/from-quote
X-Webhook-Token: <per-tenant token>

header: quoteId, quoteNumber, tenantId, customerAccountId, currency,
        notes, terms, paymentTermsDays, expectedDate
lines[]: quoteLineId, itemId?, description, quantity, unitPrice, discountPercent

→ 201  the created DRAFT sales order, its orderNumber, and incompleteLines[]
→ 409  the quote's quantity is already ordered, naming the existing order
```

Books determines tax, place of supply and supply type itself and ignores any tax figure sent. See
`add-quote-to-sales-order` in officekind-books.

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
