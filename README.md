# AtlasWatch

AtlasWatch helps you choose a film. Tell it your mood, how much time you have and which era you like, and it suggests five films with a reason for each. You can also search for films, review them and keep a watchlist.

It is a personal full-stack project built with Spring Boot, Next.js, PostgreSQL and Redis. It is not online yet.

## What it does

- **Pick for Me:** suggests films from your mood, running time and era. It works without an account.
- **Personal recommendations:** signed-in users also get suggestions shaped by their reviews and watchlist.
- **Browsing:** trending films, search and film pages, using data from TMDB.
- **Reviews and watchlist:** save films as planned or watched, and rate them. These need an account.
- **Accounts:** sign-up with an emailed code, sign-in, sign-out and password reset.

## How well it works

| Measured | Result | What it doesn't show |
|---|---|---|
| Pick for Me on 240 saved test sessions, using a fixed catalog of 793 films | Empty lists fell from 30% to 0%. Lists with all five films rose from 37% to 85% | Whether people like the suggestions. Nobody has rated them yet |
| The collaborative model on 6,034 MovieLens users ([report](docs/evaluation/collaborative-filtering-results.md)) | The hidden film was in the top 10 for 8.6% of users, against 5.5% for an item-KNN baseline | How good the whole recommender is. This was measured on MovieLens, not in AtlasWatch, and nothing yet shows that the model improves the app's suggestions |
| 100 password-reset guesses sent at once to a real PostgreSQL database | Exactly 10 were allowed, as designed | How the app behaves under heavy traffic |
| Breaking 26 important behaviours on purpose, such as letting login accept any password | The backend tests noticed 7 at first, and notice all 26 now | That every fault would be caught. The new tests were written knowing these 26. The first count ran the full suite; the second ran the relevant tests for each fault |

### Known limits

- Moods are matched by keywords in a film's description, not by meaning, so some matches are wrong.
- Narrow answers, such as a mood with one decade and a length, can give fewer than five films or none. The app says so instead of adding films that don't match.
- The collaborative model is one signal of several. It knows none of the 371 films from the 2020s in the test catalog, so it has no effect for someone who has rated only recent films. It also doesn't learn from AtlasWatch users.
- The app depends on TMDB for trending films, search and films it hasn't stored yet.
- The website has no automated tests of its own. The tests cover the backend.
- It has not been tested with many users at once.

## Architecture

AtlasWatch has four main moving parts:

- `moviehub-frontend/`: Next.js 15 frontend for browsing, auth pages, watchlist, and reviews
- `src/main/java/...`: Spring Boot 3 backend with Spring Security, JPA, Redis, and mail integration
- PostgreSQL: primary relational database
- Redis: cache layer for high-read movie flows

### Domain model

This diagram shows how the main backend entities relate to each other.

<img src="docs/assets/atlas_domain.png" alt="AtlasWatch domain model" width="1100" />

### Backend relationship summary

- `User` owns `Review`, `RefreshToken`, and `WatchList` records
- `Movie` connects to `Review`, `WatchList`, and `Genre`
- `MovieGenre` models the many-to-many relationship between `Movie` and `Genre`
- `WatchListStatus` captures the viewing lifecycle

## Tech stack

### Frontend

- Next.js 15
- React 19
- TypeScript
- Tailwind CSS 4

### Backend

- Java 21
- Spring Boot 3.4
- Spring Security
- Spring Data JPA
- Spring Data Redis
- Flyway
- Spring Mail
- JWT

### Infrastructure

- PostgreSQL 16
- Redis 8
- Docker Compose

## Repository structure

```text
atlaswatch/
|-- moviehub-frontend/         # Next.js frontend
|-- src/main/java/             # Spring Boot application code
|-- src/test/java/             # backend unit/web/integration-style tests
|-- docs/                      # architecture, debugging, operations notes
|-- docker-compose.yml         # local full-stack orchestration
|-- Dockerfile                 # backend container build
|-- pom.xml                    # Maven backend config
`-- README.md
```

## Developer knowledge base

- [`CHANGELOG.md`](CHANGELOG.md) records changes, bug investigations, root causes, and verification.
- [`DECISIONS.md`](DECISIONS.md) explains important engineering choices and trade-offs.
- [`FLOW.md`](FLOW.md) traces the system's request, authentication, persistence, and startup flows.
- [`AGENTS.md`](AGENTS.md) sets the working rules for contributors and coding agents.

## Environment configuration

The backend reads a root-level `.env` file. Copy `.env.example` to `.env` and fill in real values.

Key variables:

| Variable | Docker Compose | Local (`mvn spring-boot:run`) |
|---|---|---|
| `DB_NAME` | name of the Postgres database | same |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://db:5432/<db>` (set by compose) | `jdbc:postgresql://localhost:5432/<db>` |
| `SPRING_DATABASE_USERNAME` | Postgres user | same |
| `SPRING_DATABASE_PASSWORD` | Postgres password | same |
| `REDIS_HOST` | **not used** - compose hardcodes `redis` (service name) | `localhost` |
| `REDIS_PORT` | `6379` | `6379` |
| `PUBLIC_KEY`, `PRIVATE_KEY` | optional DER values for hosted environments | optional |
| `PUBLIC_KEY_PATH`, `PRIVATE_KEY_PATH` | Compose mounts root PEM files | defaults to root PEM files |
| `TMDB_API_TOKEN` | TMDB bearer token | same |
| `MAIL_HOST`, `EMAIL`, `EMAIL_PASSWORD` | SMTP credentials | same |
| `MAIL_FROM` | not passed on; set it for the public setup below | sender address; defaults to `EMAIL` |
| `CLIENT_ID`, `CLIENT_SECRET` | any value: Google sign-in is not implemented, but the backend needs them to start | same |
| `ATLASWATCH_ALLOWED_ORIGIN_PATTERNS` | frontend origin(s), comma-separated | local wildcard defaults |

See `.env.example` for generation instructions for `PUBLIC_KEY` / `PRIVATE_KEY`.

The frontend can optionally use `moviehub-frontend/.env.example` for local standalone runs:

```env
NEXT_PUBLIC_API_URL=http://localhost:8080
```

## Database migrations

AtlasWatch uses Flyway for schema management. The baseline migration lives at:

- `src/main/resources/db/migration/V1__initial_schema.sql`

What this means in practice:

- schema changes are versioned in the repo instead of being created implicitly by Hibernate
- Hibernate now validates the schema instead of mutating it on startup
- PostgreSQL-specific features such as the full-text-search `search_vector` column and GIN index are created explicitly

Current backend settings:

- `spring.jpa.hibernate.ddl-auto=validate`
- `spring.flyway.baseline-on-migrate=true`

How to work with it:

- for a fresh local database, start the app and Flyway will apply `V1__initial_schema.sql`
- for an existing non-empty local database, Flyway will baseline it on first startup and then manage future migrations from there
- for future schema changes, add a new migration file like `V2__...sql` instead of relying on Hibernate schema updates

If you want the cleanest verification path, create a fresh Postgres database and start the backend once to confirm Flyway can build the schema from scratch.

## Running the app

### Option 1: Docker Compose

This is the easiest way to run everything locally.

1. Copy `.env.example` to `.env` and fill in real values.
2. From the repository root, run:

```bash
docker compose up --build
```

Services:

- frontend: [http://localhost:3000](http://localhost:3000)
- backend: [http://localhost:8080](http://localhost:8080)
- postgres: `localhost:5432`
- redis: `localhost:6379`

Compose includes health checks for all four services and waits for PostgreSQL,
Redis, and the backend before starting dependent containers.

### Option 2: Run backend and frontend separately

#### Prerequisites

- Java 21
- Maven 3.9+ or the Maven wrapper
- Node.js 20+
- npm
- PostgreSQL
- Redis

#### Backend

From the repository root:

```bash
mvn spring-boot:run
```

The backend reads:

```properties
spring.config.import=optional:file:.env[.properties]
```

#### Frontend

```bash
cd moviehub-frontend
npm install
npm run dev
```

The frontend runs on [http://localhost:3000](http://localhost:3000).

## Putting it online

`docker-compose.prod.yml` turns the local setup into a public one for a single Linux server with Docker. It runs on 2 GB of memory when the images are built elsewhere. Building them on the server needs about 4 GB. Only Caddy is reachable from outside. It gets the HTTPS certificate and serves the site and the API on one hostname, which the login cookies need.

1. Point your domain at the server and open ports 80 and 443.
2. Clone the repository on the server. Create the two JWT key files with the commands in `.env.example`.
3. Copy `deploy/env.example` to `deploy/.env` and fill it in.
4. Start it:

```bash
docker compose --env-file deploy/.env -f docker-compose.yml -f docker-compose.prod.yml up -d --build
```

5. Follow the [deployment checklist](docs/operations/deployment-verification.md).
6. Run `deploy/backup.sh` daily with cron, and copy the backups off the server. The script explains how to restore one.

To do this on AWS with Terraform and automatic releases from GitHub, see [the AWS setup](infra/README.md).

## Verification flows

The important end-to-end flows are:

- browse homepage and search without logging in
- register, receive verification code, and verify account
- log in with username or email
- request a password reset and set a new password
- add a movie to watchlist when authenticated
- submit a review when authenticated
- log out and confirm auth-only actions are blocked again

The frontend obtains a CSRF token before mutations and retries one failed API
request after rotating an expired access token through `/auth/refresh`.

## Testing

### Backend

Full backend suite:

```bash
mvn test
```

The suite covers controllers, services, recommendation rules, Redis serialization,
TMDB failures, validation and CSRF. A full-app test starts the real server with
PostgreSQL and Redis and follows 11 user journeys. It and some database tests
need Docker and are skipped without it. The 800-session catalog evaluation is opt-in.

The session-intent baseline uses the real local catalog without reading or
changing user, cache, or impression state:

```powershell
$env:ATLASWATCH_RUN_LIVE_EVALUATION = 'true'
mvn "-Dtest=RecommendationSessionBatchEvaluationTest" test
```

It requires the normal PostgreSQL and Redis environment variables. See
`docs/evaluation/session-intent-batch-evaluation.md` for the Docker-network
variant, metric definitions, and interpretation limits. The frozen report is
under `docs/evaluation/runs/session-intent-v1/`.

Package check:

```bash
mvn -q -DskipTests package
```

### Frontend

```bash
cd moviehub-frontend
npm ci
npm run lint
npm exec tsc --noEmit
npm run build
```

## API overview

### Auth

- `GET /auth/csrf`
- `POST /auth/register`
- `POST /auth/login`
- `POST /auth/verify`
- `POST /auth/resend`
- `POST /auth/password-reset/request`
- `POST /auth/password-reset/confirm`
- `POST /auth/logout`
- `POST /auth/refresh`

### Movies

- `GET /api/movies/trending`
- `GET /api/movies/search`
- `GET /api/movies/{tmdbId}`

### Reviews

- `GET /api/reviews/movie/{tmdbId}`
- `POST /api/reviews`
- `PUT /api/reviews/{reviewId}`
- `DELETE /api/reviews/{reviewId}`

### Recommendations

- `POST /api/recommendations` — ranked list for a signed-in user
- `GET /api/recommendations/cold-start` — genre/mood-based list requiring no login or history
- `POST /api/recommendations/solo` — a shortlist for signed-in users, not used by the current site

### Watchlist

- `GET /api/watchlist`
- `POST /api/watchlist`
- `PUT /api/watchlist/{id}/status`
- `DELETE /api/watchlist/{id}`

### Operations

- `GET /api/health`

## Supporting docs

- [DTO boundary review](docs/architecture/dto-boundary-review.md)
- [Movie details debugging postmortem](docs/debugging/movie-details-debugging-postmortem.md)
- [Cache behavior](docs/operations/cache-behavior.md)
- [Deployment verification](docs/operations/deployment-verification.md)
- [Search performance notes](docs/performance/search-performance.md)

## Credits

Film data and images come from [TMDB](https://www.themoviedb.org). This product uses the TMDB API but is not endorsed or certified by TMDB.

The collaborative model is trained on MovieLens data from GroupLens. See the [MovieLens notice](src/main/resources/models/MOVIELENS_NOTICE.md).
