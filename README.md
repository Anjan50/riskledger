# RiskLedger

Credit risk scoring over live company filings. RiskLedger pulls financial statements from the US Securities and
Exchange Commission (SEC EDGAR), turns them into comparable ratios, scores each company from 0 (safest) to 100
(riskiest) and keeps the full history. When a company files a new report, it is picked up, scored and pushed to the
dashboard without a reload.

**[Open the live demo](https://riskledger-7kct.onrender.com)** and choose **Look around without an account**. It runs on a free
server that sleeps when idle, so the first visit can take about a minute.

## Watch it

**Project tour**, 2 minutes, with narration ([also on YouTube](https://youtu.be/szjuM1up508)):

https://github.com/user-attachments/assets/84c4edb8-6c75-42cd-8d84-55fe0f995445

**Every endpoint in Postman**, 3.5 minutes, no sound:

https://github.com/user-attachments/assets/2dac367c-80b0-4c9f-89ee-6e06e100fe06

Both have captions below the picture. Company figures come from SEC filings; "ABC Technologies" is a made-up
private company. The files are also in [`docs`](docs).

Java 21, Spring Boot 3.5, PostgreSQL 17, Spring Security with JWT, Flyway, JUnit 5, Mockito, OpenAPI, Docker,
GitHub Actions.

> The score is a transparent, simplified formula for demonstration. It is not a credit rating or investment advice.

## Run it

**Windows, without Docker** (needs Java 21+ and PostgreSQL installed):

```powershell
powershell -ExecutionPolicy Bypass -File .\run-local.ps1
```

This creates `.env` with random secrets, starts a separate database on port 5433 inside `.local\`, builds the app and
starts it on http://localhost:8080. The admin password is in `.env`. After changing code add `-Rebuild`; stop the
database with `-Stop`.

**With Docker:** copy `.env.example` to `.env`, fill it in, then `docker compose up --build`.

The first start imports eleven companies from SEC, which takes a few seconds. API docs are at `/swagger-ui.html`.

Set `SEC_CONTACT` in `.env` to look up any listed ticker. SEC only serves its ticker list to clients that give a
contact address. Without it, about 30 well-known tickers and any CIK number work.

## Put it online

`render.yaml` describes a free [Render](https://render.com) web service that uses a free [Neon](https://neon.com)
PostgreSQL database.

1. Create a Neon project and note the host, database, user and password. Use the direct host, not the `-pooler` one.
2. Push this repository to GitHub. In Render choose **New > Blueprint** and select it.
3. Fill in what Render asks for. `DB_URL` looks like `jdbc:postgresql://<host>/<database>?sslmode=require`, without the
   user or password. Render generates the admin password; read it on the service's Environment page.

Visitors can choose **Look around without an account**, which is read-only (`DEMO_LOGIN`). The free service sleeps
after 15 minutes without traffic, and Java starts slowly on its small processor, so open the page a few minutes before
showing it. The monitor does not run during sleep; it checks for filings shortly after each start.

## How it works

```
SEC EDGAR ──> SecClient ──> XbrlExtractor ──> FilingWriter ──> PostgreSQL
              rate limit,    one statement     one transaction      │
              retries        per 10-K/10-Q     per company          │ after commit
                                  │                                 v
FilingMonitor (every 5 min)   RiskScorer                       EventStream ──> dashboard
```

| Package | Responsibility |
|---|---|
| `web` | REST controllers, validation, problem-detail errors |
| `service` | Use cases, transactions, monitoring, event stream |
| `risk` | The scoring formula; no database or web code |
| `sec` | SEC client and the conversion of filings into statements |
| `domain`, `repository` | JPA entities and queries |

### What "live" means here

Companies report quarterly, so the numbers change quarterly. What is live is the detection: the monitor polls SEC's
filing list, downloads figures only when there is a new report, and pushes the new score to open dashboards. SEC lists a
filing slightly before its figures are available, so an incomplete filing is retried for 48 hours.

To see it without waiting for a filing, import a company with an "as of" date in the past, then choose **Check for
filings**. The later filings, all real, arrive and are scored.

## The score

| Factor | Weight | Risk 0 | Risk 100 |
|---|---|---|---|
| Interest coverage | 25 | 15x or more | 1x or less |
| Debt to revenue | 20 | 0 | 2 or more |
| Debt to equity | 15 | 0 | 4 or more, or negative equity |
| Net margin | 15 | 20% or more | -10% or less |
| Revenue growth | 15 | 15% or more | -20% or less |
| Current ratio | 10 | 2 or more | 0.5 or less |
| On-time payments (hand-entered companies only) | +20 | 100% | 70% or less |

Values in between are interpolated in straight-line steps (see `RiskScorer`). Below 35 is low, 35 to 59 medium, 60 and
above high. Every assessment stores each factor's contribution and the model version.

- **Missing is not zero.** Unknown factors are left out and the weights rescaled. Below 70% coverage, or without a debt
  figure, there is no score. Ford and General Motors land here because they tag debt by segment only.
- **Banks, insurers and real-estate vehicles are not scored.** Debt is their raw material, so these rules would mislead.

### Does it mean anything?

A sanity check on real filings, using only what had been filed at the time:

| Bankruptcy | Rated high continuously from | Bankruptcy filed |
|---|---|---|
| Party City | Nov 2019 | Jan 2023 |
| Bed Bath & Beyond | Apr 2022 | Apr 2023 |
| Rite Aid | Jan 2022 | Oct 2023 |
| Big Lots | Sep 2023 | Sep 2024 |
| Spirit Airlines | Jul 2020 | Nov 2024 |

The cost is false alarms: across 28 companies that did not fail, 151 of 730 scored periods (21%) were also high, mostly
AMC, American Airlines, Boeing, Carnival and Warner Bros. Discovery. The sample is small, hand-picked, and was looked
at while the curves were chosen, so this shows the score is sensible, not that it predicts default.

## Decisions worth knowing

- **No hindsight.** Each statement sees only facts filed on or before its own filing date. Otherwise later restatements
  would leak into old scores. The trade-off is that amendments (10-K/A) are ignored; Spirit's report values in the wrong
  scale, off by a factor of 1000.
- **Trailing twelve months.** 10-Qs report year-to-date figures. `last year + this year to date - last year to date`
  makes them comparable with annual reports.
- **Every figure is traceable** to a filing and the tags it came from (`GET /api/companies/{id}/financials`).
- **Statements and assessments are never updated**, so any score can be reproduced.
- **No transaction is open while waiting for SEC.** Writers for one company are serialised by a row lock, backed by a
  unique constraint; a test runs six syncs at once.
- **The live stream is read with `fetch`** because the browser's `EventSource` cannot send a bearer token.

## API

| Method | Path | Purpose | Role |
|---|---|---|---|
| POST | `/api/auth/login` | Get a token | anyone |
| POST | `/api/auth/demo` | Get a read-only token, if the demo is on | anyone |
| GET | `/api/auth/options` | Whether the demo is on | anyone |
| POST | `/api/companies` | Register a private company | analyst |
| POST | `/api/companies/import` | Import a listed company from SEC | analyst |
| POST | `/api/companies/{id}/sync` | Check for new filings now | analyst |
| GET | `/api/companies` | Search, filter, sort, page | viewer |
| GET | `/api/companies/{id}` | Company details | viewer |
| GET | `/api/companies/{id}/financials` | Statements and their sources | viewer |
| PUT, DELETE | `/api/companies/{id}` | Update (analyst), delete (admin) | |
| POST | `/api/financials` | Submit figures for a private company | analyst |
| POST | `/api/risk/assess` | Score the newest figures | analyst |
| GET | `/api/risk/{companyId}` | Risk history | viewer |
| GET | `/api/risk/{companyId}/report` | Latest score, its drivers and what changed | viewer |
| GET | `/api/events`, `/api/events/stream` | Recent and live events | viewer |
| POST | `/api/users` | Create a user | admin |

To try them yourself, import [the Postman collection](docs/RiskLedger.postman_collection.json), set `adminPassword` to the
value in `.env`, and run the requests from top to bottom.

## Tests

```
./mvnw verify
```

44 unit tests and 9 integration tests. The integration tests run the whole application against a real PostgreSQL that
the build starts itself, so Docker is not needed. SEC is replaced by a stub; no test uses the network.

## Known limits

- US companies filing 10-K and 10-Q only.
- One application instance: the event stream and SEC rate limit live in memory.
- Tokens last 8 hours and cannot be revoked early.
- Ten failed sign-ins pause that username for up to 15 minutes, so someone who knows a name can pause it. The count is
  in memory and resets on restart.
