# React + Spring Boot GraphQL Microservices

A full-stack blogging app in one monorepo: a [React](https://react.dev/) web app, a [GraphQL](https://graphql.org/) API gateway and [gRPC](https://grpc.io/) microservices, the back end in Java 27 with [Spring Boot](https://spring.io/projects/spring-boot) 4. It is the Spring Boot equivalent of [react-nestjs-graphql-microservices](https://github.com/benjsicam/react-nestjs-graphql-microservices): the same GraphQL schema, gRPC contracts, behaviour and web app, built with the Spring portfolio and mainstream Java tooling. It is meant for learning and as a starting point for new projects.

## Features

- **Web app**: a React single-page app built with [Vite](https://vite.dev/): sign up, log in, reset a forgotten password, manage the account, and write, edit and comment on posts, with new posts and comments appearing live.
- **GraphQL API gateway**: a schema-first API served by [Spring for GraphQL](https://spring.io/projects/spring-graphql) on Spring MVC and virtual threads, with subscriptions over WebSocket, batched data loaders, Prisma-style filtering and sorting, and Relay-style pagination.
- **Search**: one `search` query over posts, comments and users (by name, never by email) with [OpenSearch](https://opensearch.org/): ranked by relevance or date, typo tolerant, with `"exact phrases"`, `-exclusions` and alternatives, highlighted matches, filters by type, author and date, and cursor pages. Drafts and their comments are found by their author only. The index follows every change through a transactional outbox, so a write is never lost on its way to it.
- **gRPC microservices**: users, posts, comments, search and mail, each a Spring Boot app with its own data store (PostgreSQL, or OpenSearch for search) and [Protocol Buffers](https://protobuf.dev/) contracts, served with [Spring gRPC](https://spring.io/projects/spring-grpc).
- **Security**: HTTP-only cookie auth with rotating refresh tokens (Spring Security's JOSE support), CSRF and CORS protection, Redis-backed rate limits, operation limits and error masking.
- **Operations**: [OpenTelemetry](https://opentelemetry.io/) distributed tracing through Micrometer, from the gateway to the databases; structured JSON logs (Elastic Common Schema) with request and trace ids across services; gRPC and HTTP health checks; PgBouncer connection pooling and a Redis read cache.
- **Delivery**: JUnit 5 and [Testcontainers](https://testcontainers.com/) suites, [GitHub Actions](https://github.com/features/actions) CI, Docker Compose for local runs, and [Kustomize](https://kustomize.io/) manifests deployed to dev, staging and prod.

## Tech Stack

| Layer | Technologies |
| --- | --- |
| Web app | React, Vite, [TanStack Query](https://tanstack.com/query), [React Router](https://reactrouter.com/), [GraphQL Code Generator](https://the-guild.dev/graphql/codegen), nginx |
| API gateway | Spring Boot 4, [Spring for GraphQL](https://spring.io/projects/spring-graphql) ([graphql-java](https://www.graphql-java.com/), `graphql-ws` over WebSocket, `DataLoader`), Spring MVC, Spring Security (Nimbus JOSE + JWT, BCrypt), Spring Data Redis, Spring gRPC client |
| Microservices | Spring Boot 4, [Spring gRPC](https://spring.io/projects/spring-grpc), Protocol Buffers, Spring Data JPA (Hibernate), [Flyway](https://www.red-gate.com/products/flyway/community/), Spring Mail and [Thymeleaf](https://www.thymeleaf.org/) (mail templates) |
| Data | [PostgreSQL](https://www.postgresql.org/), [PgBouncer](https://www.pgbouncer.org/), [Redis](https://redis.io/), [OpenSearch](https://opensearch.org/) 3 (over its REST API) |
| Observability | Micrometer Observation and Tracing, [OpenTelemetry](https://opentelemetry.io/) (OTLP, [Collector](https://opentelemetry.io/docs/collector/)), [Jaeger](https://www.jaegertracing.io/), Spring Boot structured logging (ECS) |
| Tooling | Java 27 ([Eclipse Temurin](https://adoptium.net/)), [Gradle](https://gradle.org/) 9 (Kotlin DSL, version catalog, convention plugins), JUnit 5, AssertJ, Testcontainers, JaCoCo, GNU Make |
| Delivery | Docker, Docker Compose, [Mailpit](https://mailpit.axllent.org), GitHub Actions, GitHub Container Registry, Kubernetes with Kustomize |

## Contents

- [Getting Started](#getting-started)
- [Project Structure](#project-structure)
- [Architecture](#architecture)
- [Layers](#layers)
- [Logging and Errors](#logging-and-errors)
- [Tracing](#tracing)
- [Health Checks](#health-checks)
- [Testing](#testing)
- [Deployment](#deployment)
- [License](#license)

## Getting Started

### Prerequisites

Install the following on your machine:

1. [Docker](https://www.docker.com/) with Docker Compose. That is all it takes to run the app: the images build the Java code themselves.
2. To build and test outside Docker: a JDK 27 (for example [Eclipse Temurin](https://adoptium.net/)); the Gradle wrapper (`./gradlew`) downloads Gradle. The integration tests need Docker too, for Testcontainers.
3. For the web app outside Docker: [Node.js](https://nodejs.org/) 26 or later.
4. GNU Make (preinstalled on macOS and most Linux distributions; on Windows, use WSL).

### Running

1. In a terminal, go to the project's root folder and run `make start`. It installs the web app's npm dependencies, compiles and lints the code, builds the Docker images and starts everything with Docker Compose. With Docker alone, `docker compose up --build` does the same.

2. Once it is done, the web app runs on [http://localhost:8080](http://localhost:8080), the GraphQL API on [http://localhost:3000](http://localhost:3000) and GraphiQL on [http://localhost:3000/graphiql](http://localhost:3000/graphiql). Subscriptions use the `graphql-ws` protocol on the same endpoint. Sample operations to paste into GraphiQL are in [`api-gateway/examples.graphql`](api-gateway/examples.graphql).

   Mailpit catches every email the app sends: read them on [http://localhost:8025](http://localhost:8025). Password reset links lead to the web app.

   Jaeger shows the trace of every request on [http://localhost:16686](http://localhost:16686) (see [Tracing](#tracing)).

3. To work on the web app with hot reload, keep the stack running and run `make web-dev`: the Vite dev server on [http://localhost:5173](http://localhost:5173) forwards `/graphql` to the gateway on port 3000 (or `GATEWAY_URL`). The gateway's `PASSWORD_RESET_URL` still points at port 8080.

4. To call the API from another client, send JSON (`content-type: application/json`); see [Security](#security).

5. Run `make docker-teardown` to stop and remove the containers.

### Make Targets

The root `Makefile` holds the project-wide tasks. Run `make help` to list them.

| Target | What it does |
| --- | --- |
| `make install` | Installs the web app's npm dependencies (Gradle fetches the Java ones itself) |
| `make lint` | Compiles every Java module with all lint warnings, and lints the web app, fixing what ESLint can fix |
| `make build` | Builds the gateway's and the microservices' jars, and the web app |
| `make test` | Runs every test: the Java modules' (with Testcontainers) and the web app's |
| `make schema` | Regenerates the web app's GraphQL types from the gateway's schema |
| `make web-dev` | Runs the web app's dev server on port 5173, forwarding `/graphql` to the gateway |
| `make docker-build` | Builds the Docker images |
| `make docker-start` | Starts all containers with Docker Compose |
| `make docker-teardown` | Stops and removes the containers |
| `make start` | Runs install, lint, build, docker-build and docker-start in order |
| `make proto-docs` | Generates `docs/proto/docs.md` from the `.proto` files |
| `make jwt-secret` | Prints a random secret for the `JWT_*_SECRET` variables |

The Gradle build has the usual tasks too: `./gradlew build` compiles and tests everything, `./gradlew :microservices:users-svc:test` tests one service, and `./gradlew :api-gateway:bootRun` runs the gateway (with the variables of [docker-compose.yaml](docker-compose.yaml) set).

## Project Structure

```text
.
├── libs/
│   ├── proto/               # The .proto files and the Java classes and gRPC stubs generated from them
│   ├── grpc-commons/        # What every gRPC microservice shares: call logging, caller identity, error statuses
│   └── data-commons/        # What users/posts/comments-svc share: Prisma-style queries over JPA, Relay pages,
│                            #   the Redis read cache, the search outbox and its change feed
├── api-gateway/             # Spring for GraphQL API gateway (schema first: src/main/resources/graphql/schema.graphqls)
├── microservices/
│   ├── users-svc/           # Users and authentication data (PostgreSQL + JPA + Flyway)
│   ├── posts-svc/           # Posts (PostgreSQL + JPA + Flyway)
│   ├── comments-svc/        # Comments (PostgreSQL + JPA + Flyway)
│   ├── search-svc/          # Keeps the OpenSearch index current and answers searches
│   └── mailer-svc/          # Renders and sends account emails over SMTP
├── build-logic/             # Gradle convention plugins: Java 27 toolchain, lint flags, tests, Spring Boot jars
├── gradle/libs.versions.toml # Versions of what the Spring Boot BOM does not manage
├── web-app/                 # React + Vite single-page app, served by nginx
├── k8s/                     # Kustomize base and dev, staging and prod overlays (and the OpenTelemetry Collector's config)
├── docs/                    # Diagrams and the generated gRPC API docs
├── .github/workflows/       # CI, Kubernetes manifest checks and deployment
├── Dockerfile               # Builds the image of any of the Spring Boot applications
├── docker-compose.yaml      # Runs the whole stack locally
└── Makefile                 # Project-wide tasks (`make help` lists them)
```

## Architecture

The web app talks only to the GraphQL API gateway, which exposes the microservices behind it as one graph. The gateway's controllers call the gRPC microservices, whose services and messages are defined with [Protocol Buffers](https://protobuf.dev/) in `libs/proto`. Each microservice fulfills its requests, whether they are database operations or calls to other systems such as an SMTP server. The gRPC API reference is generated into [`docs/proto/docs.md`](docs/proto/docs.md).

### Architecture Diagram

![Architecture Diagram](docs/img/archi-diagram.png)

This architecture implements the following microservice design patterns:

1. [Microservice Architecture](https://microservices.io/patterns/microservices.html)
2. [Subdomain Decomposition](https://microservices.io/patterns/decomposition/decompose-by-subdomain.html)
3. [Externalized Configuration](https://microservices.io/patterns/externalized-configuration.html)
4. [Remote Procedure Invocation](https://microservices.io/patterns/communication-style/rpi.html)
5. [API Gateway](https://microservices.io/patterns/apigateway.html)
6. [Database per Service](https://microservices.io/patterns/data/database-per-service.html)
7. [Transactional Outbox](https://microservices.io/patterns/data/transactional-outbox.html) (the search index)

### Graph Model

Designing a GraphQL API starts with graph data modeling: as the GraphQL documentation recommends, [think in graphs](https://graphql.org/learn/thinking-in-graphs/). The graph data model of this project is shown below.

![Graph Model](docs/img/graph-model.png)

1. Users write both posts and comments, so a user is the author of posts and comments.
2. A post is authored by a user, and comments can be submitted on it.
3. A comment is authored by a user and belongs to a post.

## Layers

### Web Layer

`web-app/` is a single-page blog built with React and Vite: sign up, log in and out, forgot and reset password, the account (profile, email, password, deletion), the feed of published posts with title search, a post with its comments, writing, editing, drafting and deleting posts, editing and deleting comments, and each author's page. New posts and comments appear live, through the `postAdded` and `commentAdded` subscriptions. It is the reference project's web app, unchanged: the API it calls is the same.

- **Same origin.** The app calls the API at `/graphql` on its own origin, so the `SameSite=Strict` auth cookies go with every request and no CORS is needed. The Vite dev server, nginx (Docker Compose) and the Kubernetes HTTPRoute forward `/graphql` to the gateway's `/`, over HTTP and WebSocket alike, keeping the `Host` header (the gateway accepts a subscription's WebSocket only from a page on its own host).
- **Sessions.** An operation refused with `UNAUTHENTICATED` triggers one `refreshToken` call, however many failed together (a refresh token works only once), and is sent again; if the refresh fails, the app shows the user as logged out.
- **Typed operations.** The gateway is schema first: [`schema.graphqls`](api-gateway/src/main/resources/graphql/schema.graphqls) is the schema it serves, the same as the reference project's. GraphQL Code Generator types every operation in `web-app/src` against it into `web-app/src/graphql/generated/`, which is committed; CI fails when the types are out of date. After changing the schema or an operation, run `make schema`.
- **Data.** TanStack Query caches the results; lists load a page at a time with the connections' cursors. Routing is React Router.
- **Serving.** The image is [nginx-unprivileged](https://github.com/nginx/docker-nginx-unprivileged): non-root, read-only root filesystem, a Content-Security-Policy that allows only the app's own origin, hashed assets cached for a year and `index.html` revalidated on every visit.

### API Layer

`api-gateway/` is a [Spring for GraphQL](https://docs.spring.io/spring-graphql/reference/) application on Spring MVC, with Tomcat on virtual threads. It listens for client requests and calls the right microservices to fulfill them, through blocking gRPC stubs (cheap on virtual threads).

- **Controllers.** `@QueryMapping`, `@MutationMapping`, `@SubscriptionMapping` and `@SchemaMapping` methods in `users/`, `posts/`, `comments/`, `auth/` and `search/`, with records for the GraphQL inputs and models.
- **Transport.** HTTP (POST, JSON) and WebSocket (`graphql-transport-ws`) share the path `/`. GraphiQL is on `/graphiql` outside production.
- **Scalars.** `DateTime` (UTC, with milliseconds), `EmailAddress` (the HTML specification's syntax) and `UnsignedInt` are in `graphql/Scalars.java`.
- **Subscriptions** go through Redis pub/sub (`events/EventBus.java`), so every replica of the gateway hears every event. Each event carries its trace context, so its subscribers' spans join the trace of the mutation that published it.

#### Batching (DataLoader)

Related records are loaded with graphql-java's `DataLoader`, registered with Spring for GraphQL's `BatchLoaderRegistry`, so a field nested in a list costs one call to a microservice, not one per item (the N+1 problem):

- `Post.author`, `Comment.author` and `Comment.post` load by id: the authors of a page of 100 posts take one `findMany` (`id in [...]`) to users-svc.
- `User.posts`, `User.comments` and `Post.comments` load a page per parent: the posts of a page of users take one `findManyBatch` to posts-svc, which runs the same query (search, filter, order and page size) for each user. Fields with different arguments are batched apart.

At most 100 keys go in one call. The loaders belong to one operation, never to the gateway, and they batch without caching, so nothing one user loads is served to another, and a field never sees a record as it was before a mutation of the same operation changed it. The code is in `api-gateway/src/main/java/.../loaders/`.

#### Search

The `search` query searches posts, comments and users with OpenSearch, through `search-svc`:

| Argument | Meaning | Default |
| --- | --- | --- |
| `q` | What to look for, 1 to 200 characters: words (each must match, misspellings forgiven, the last one as a prefix while typing), `"exact phrases"`, `-excluded` words, `this \| that` for either, and `prefix*` | required |
| `types` | `post`, `comment` and `user` | all three |
| `author` | Only what this user wrote (a user id) | anyone |
| `from`, `to` | Only what was created from this time, and before that one | any time |
| `sort` | `relevance`, or `newest` first | `relevance` |
| `first`, `after` | Page size (1 to 50) and the cursor of the last result already read | 20 |

It answers a `SearchConnection`. Each edge has its `node`, a `Post`, a `Comment` or a `User` (the `SearchResult` union), whose fields resolve as anywhere else, through the operation's data loaders; its `score`; its `cursor`; and its `highlights`, the matching parts of the title, body, text or name, as a list of parts with `match` set on the matches, so a client never has to render HTML. The connection has `totalCount` and `pageInfo`. Users are found by name only: emails are never indexed. Over 120 searches per minute from one client address, the API answers `TOO_MANY_REQUESTS`; while OpenSearch is unreachable, `SERVICE_UNAVAILABLE`, and every other field keeps working.

- **Visibility.** Every indexed record carries whether it is a draft and who may see it: a post its author, a comment the author of its post. Searches match drafts only for that user, and the gateway checks again each record it returns, as it does for every read, leaving out of the page and of its count what was deleted or hidden since it was indexed.
- **Never losing a change.** users-svc, posts-svc and comments-svc record each change to a searchable field in a `search_outbox` table, from a database trigger, in the transaction of the change itself. Each serves its outbox as a change feed (`SearchFeedService`); search-svc reads the feeds every second (`SEARCH_POLL_INTERVAL_MS`), with each changed record as it is in the database, indexes it with its change number as an external version (so an older change never overwrites a newer one, and indexing twice is harmless), and only then acknowledges the changes, which deletes them. A change made while search-svc or OpenSearch is down waits in the outbox.
- **Reindexing.** The index is versioned (`blog-search-v1`), behind a read alias (`blog-search`) and a write alias. When search-svc starts with a mapping version the cluster does not have yet, it creates the new index, points the write alias at it, has every service queue all its records again, and swaps the read alias over in one step once they are indexed, so searches use the old index until the new one is full.
- **Configuration.** `OPENSEARCH_URL` (`http://localhost:9200`), `OPENSEARCH_USERNAME`, `OPENSEARCH_PASSWORD`, `SEARCH_INDEX` (`blog-search`), and `USERS_SVC_URL`, `POSTS_SVC_URL` and `COMMENTS_SVC_URL` for the feeds. The gateway reaches search-svc at `SEARCH_SVC_URL`. search-svc talks to OpenSearch's REST API with the JDK's `HttpClient` and Jackson.

#### Security

The gateway authenticates with HTTP-only cookies, so it guards against other sites using them. Spring Security keeps the gateway stateless and sets the security headers; the sign-in logic itself is the gateway's (`auth/`), resolved lazily in each controller through the operation's `RequestSession`, so that a missing or expired session is a GraphQL error (`UNAUTHENTICATED`) that the web app answers with a refresh.

- **CSRF**: a GraphQL request must be a JSON POST (`content-type: application/json`), which browsers do not send cross-site without a CORS preflight; anything else is answered with 415.
- **CORS**: only the origins in `CORS_ORIGINS` (comma-separated, e.g. `https://app.example.com`) may call the API from a browser, with credentials. None by default: GraphiQL, on the gateway's own origin, needs none. The cookies are `SameSite=Strict`, so a front end on another origin must be on the same site (e.g. `app.example.com` for `api.example.com`).
- **WebSockets**: a subscription socket opened from a page on another origin that is not allowed is refused with 403.
- **Cookies**: `HttpOnly`, `SameSite=Strict`, and `Secure` with the `production` profile.
- **Tokens**: HS256 JWTs signed and checked with Spring Security's Nimbus JOSE support (issuer, audience and expiry checked, no leeway). An access token lasts 30 minutes and a refresh token 48 hours, each as long as its cookie.
- **Refresh tokens**: each login starts a session in Redis that holds its one valid refresh token. Refreshing replaces the token, so each works once; a token used a second time (a copy, possibly stolen) revokes its session. Logging out revokes the session, so the refresh cookie stops working even if it was copied.
- **Passwords**: BCrypt (`$2b$`, cost 10), 8 characters to 72 bytes. A login with an unknown email checks a dummy hash, so the response time does not tell whether the account exists.
- **Forgotten password**: `forgotPassword` emails a link to reset the password, and always answers `true`, before the account is even looked up. The link carries a 256-bit random token that Redis keeps only as a SHA-256 hash; it works once, for 30 minutes, and a newer link, a password change or an email change revokes it. `resetPassword` sets the new password and revokes every session and access token of the account. The link leads to `PASSWORD_RESET_URL`, the web app's page that reads the `token` query parameter and calls `resetPassword`.
- **Email or password change**: revokes every session and every access token of the account at once, through a per-account token version in Redis that each token carries (`ver` claim) and that every authenticated request checks. The session that made the change gets new cookies and stays signed in.
- **Rate limits** (atomic Lua scripts in Redis, so shared by every gateway replica): `login` 50 attempts per client address, and failed logins only: 10 per account and address, and 100 per account from every address, per 15 minutes; `signup` 10 per address per hour; `refreshToken` 120 per address per 15 minutes; `updateEmail` and `updatePassword` together 10 per account per 15 minutes; `forgotPassword` 10 per address and 3 per account per hour; `resetPassword` 20 per address per 15 minutes; and `search` 120 per address per minute. Over a limit, the API answers HTTP 429 with `Retry-After` and `extensions.code` `TOO_MANY_REQUESTS`. Behind a proxy, set `TRUST_PROXY` (a hop count such as `1`, or the proxies' addresses or CIDRs, or `loopback`, `linklocal`, `uniquelocal`) so that the client's address is taken from `X-Forwarded-For`. The limits are in `auth/RateLimit.java`.
- **Limits**: request bodies and WebSocket messages up to 1 MiB; operations up to 1000 tokens, depth 10, 15 aliases and 50 directives (`graphql/OperationLimits.java`); connection pages of 1 to 100 records (25 by default).
- **Errors**: errors the client caused (bad input, 401/403, records not found or not theirs) are shown with an `extensions.code`; anything else is replaced with `Unexpected error.` and the request's id (`extensions.requestId`), and logged in full (see [Logging and Errors](#logging-and-errors)).
- **Production** (`SPRING_PROFILES_ACTIVE=production`, the image's default): no introspection, no GraphiQL, `Secure` cookies.
- Security headers on every response: `X-Content-Type-Options`, `Referrer-Policy: no-referrer`, `Cross-Origin-Opener-Policy` and `Cross-Origin-Resource-Policy`.

### Microservice Layer

The microservices in `microservices/` are Spring Boot apps that serve gRPC with [Spring gRPC](https://docs.spring.io/spring-grpc/reference/). Protocol Buffers are the data interchange format between the client (the GraphQL API gateway) and the servers (the microservices). `users-svc`, `posts-svc` and `comments-svc` each own one part of the graph model and its database; `search-svc` owns the search index; `mailer-svc` sends email. What they share is in `libs/grpc-commons` (logging, the caller's identity from the `user` metadata, gRPC statuses for exceptions) and `libs/data-commons` (queries, pages, cache and search feed).

#### Mail

The gateway emails users about what happens to their account, through `mailer-svc`, which renders a Thymeleaf template (in `microservices/mailer-svc/src/main/resources/templates/mail`) and sends it over SMTP with Spring's `JavaMailSender`:

| Action | Template | To |
| --- | --- | --- |
| `signup` | `welcome` | the new account |
| `forgotPassword` | `password-reset` (the reset link) | the account, if the email has one |
| `resetPassword`, `updatePassword` | `password-changed` | the account |
| `updateEmail` | `email-changed` and `email-changed-previous` | the new address and the previous one, so that its owner learns of a change they did not make |
| `updateProfile` | `profile-updated` (the fields that changed) | the account |

Emails never hold up or fail the user's action: the gateway sends them on a virtual thread after answering, and an email that cannot be sent is logged with its template and the reason, never with the address or the data. `mailer-svc` sends only its known templates, to a single address, with the fields each template declares (anything else is dropped), and escapes what users typed. SMTP is configured with `SMTP_HOST`, `SMTP_PORT`, `SMTP_SECURE` (`true` for TLS from the start, usually port 465; otherwise STARTTLS, port 587), `SMTP_USER` and `SMTP_PASS` (leave unset for a server that needs no login) and `MAIL_FROM`.

### Persistence Layer

PostgreSQL is the database and Spring Data JPA (Hibernate) the object-relational mapper. Each database-backed microservice (users, posts, comments) owns its own database, with its schema in [Flyway](https://documentation.red-gate.com/flyway) migrations under `src/main/resources/db/migration`. Redis backs GraphQL subscriptions and the gateway's security state, and a second Redis caches records for the services (see [Caching](#caching)).

#### Filtering and Sorting

List fields (`users`, `posts`, `myPosts`, `comments`, and the `posts` and `comments` of a user or post) and the `*Count` queries take a `where` argument, and list fields also take `orderBy`. Both mirror Prisma Client's inputs, as in the reference project, so the gateway passes them to the microservices unchanged, as JSON in the `commons.Query` gRPC message:

```graphql
{
  users(
    where: { OR: [{ name: { contains: "jane", mode: insensitive } }, { age: { gte: 30 } }] }
    orderBy: [{ createdAt: desc }]
    first: 10
  ) {
    edges { node { id name } }
    pageInfo { endCursor hasNextPage }
  }
}
```

The services turn them into JPA Criteria predicates (`libs/data-commons/.../query/WhereTranslator.java`), field by field against each entity's declared fields, so no input reaches the database unchecked: anything else is refused with `INVALID_ARGUMENT`. The `q` argument is shorthand for a case-insensitive `contains` on the model's main text field (`name`, `title` or `text`). Scoping that the gateway adds, such as the author in `myPosts`, is combined with the client's `where` using `AND`. Pagination is Relay-style (`first`/`after`, `last`/`before`) over keyset cursors; mixing the two directions, or `last` without `before`, is refused with `BAD_USER_INPUT`.

Each email has one account: users-svc keeps a unique index on it, so two signups racing for one email get `Email taken` for the second. Updates use optimistic locking (`version`).

Drafts are private: `posts`, `postCount`, `post` and `User.posts` show a draft only to its author, and so are their comments. comments-svc keeps, on each comment, whether its post is a draft and who wrote it (`setPostVisibility`); comments written before it did are brought in line with their posts by the gateway, in the background each time it starts. `User.email` is shown only to the user themselves, and null to anyone else.

#### Migrations

The services apply pending Flyway migrations when they start (Flyway takes a lock, so replicas don't race). Set `DB_MIGRATE=false` to run them separately instead. The services read the connection from `DB_HOST`, `DB_PORT`, `DB_USERNAME`, `DB_PASSWORD`, `DB_DATABASE` and `DB_SCHEMA`; the migrations go to `DB_DIRECT_HOST`/`DB_DIRECT_PORT`, see below.

#### Connection Pooling

PgBouncer sits between the services and PostgreSQL, in transaction pooling mode: a Postgres connection is lent to a client only for the length of a transaction, so many service replicas share a small, capped number of server connections. The services' Hikari pools (`DB_POOL_SIZE`, 10 by default) connect to PgBouncer.

| Variable | Points at | Used by |
| --- | --- | --- |
| `DB_HOST`/`DB_PORT` | PgBouncer | the services' queries (Hikari, JPA) |
| `DB_DIRECT_HOST`/`DB_DIRECT_PORT` | PostgreSQL | Flyway's migrations |

Migrations bypass the pooler because Flyway holds a session-level advisory lock for the whole run. Without `DB_DIRECT_HOST`, migrations use `DB_HOST`, which is right when there is no pooler. Docker Compose runs one pooler per database; Kubernetes runs a `pgbouncer` Deployment in front of the external database (see [k8s/README.md](k8s/README.md#connection-pooling)).

#### Caching

users-svc, posts-svc and comments-svc cache their records by id in Redis, for `CACHE_TTL_SECONDS` (300 by default), shared by every replica of a service. Both ways of reading by id go through the cache: `findUnique`, and a `findMany` whose `where` is only `{ id: { in: [...] } }`, as a batch of lookups by id sends. A batch takes one `MGET`, and one database query for the records the cache does not hold.

- **Writes.** `update` and `deleteMany` mark the records they change in Redis before writing, and a marked record is neither served from the cache nor cached again, so a read that started before a write cannot cache what it read once the write is done, on any replica.
- **Failures.** Reads fail open: while Redis is down or slow, they read the database. Writes that change cached records fail closed: if they cannot mark the records, they do not happen, and answer `UNAVAILABLE`.
- **Not cached, on purpose:** the password hash (only `findFirst` with `select: ["password"]` returns it, from the database), the gateway's revocation state, and lists and counts.
- **Separate Redis.** The cache uses a Redis of its own (`entity-cache`), bounded with `maxmemory` and `allkeys-lru`. The gateway's Redis must never evict (`noeviction`): an evicted token version would make revoked tokens valid again. Keys are prefixed with the service and a version (`users-svc:user:v1:<id>`).

## Logging and Errors

Every service logs with Spring Boot's structured logging: one JSON object per line on stdout ([Elastic Common Schema](https://www.elastic.co/guide/en/ecs/current/index.html)), with the level, the timestamp, the service's name, the request id and, within a traced request, its `traceId` and `spanId` (see [Tracing](#tracing)).

| Variable | Values | Default |
| --- | --- | --- |
| `LOG_LEVEL` | `error`, `warn`, `info`, `debug`, `trace` | `info` |
| `LOG_FORMAT` | `ecs`, `logstash` or `gelf`, or empty for plain text in a terminal | `ecs` |
| `GRPC_TIMEOUT_MS` (gateway) | Deadline of each call to a microservice, in milliseconds | `10000` |

- **Request ids**: the gateway takes the id from an `X-Request-Id` header (from a proxy in front of it, or the client) when it is usable (up to 128 letters, digits and `._:-`), or makes one, and answers it in the `X-Request-Id` response header. It sends it to the microservices in the `x-request-id` gRPC metadata of every call (a client interceptor reads it from the MDC, which Micrometer's context propagation carries across threads), so every log line of a request, in every service, carries the same `requestId`. Each subscription operation over WebSocket gets one of its own.
- **Gateway**: one line per GraphQL operation (name, number of errors, duration). Failed logins (with a hash of the email, never the email), exceeded rate limits, reused refresh tokens and failed readiness checks are logged as warnings.
- **Microservices**: one line per gRPC call (method, status, duration), at `debug` for health checks and the reads of the search change feeds. Requests and responses are never logged, since they hold personal data.
- **Errors**: the microservices answer every error with a gRPC status: query mistakes are `INVALID_ARGUMENT`, a missing record `NOT_FOUND`, a duplicate `ALREADY_EXISTS`, a write conflict `ABORTED`, an unreachable database `UNAVAILABLE`; anything else is `INTERNAL`. Their messages are the services' own, never Hibernate's or the database's. The gateway shows the client errors to the client (`BAD_USER_INPUT`, `NOT_FOUND`, `FORBIDDEN`, `CONFLICT`) and masks anything else, logging the original error with its stack and the GraphQL path.
- **Shutdown**: on `SIGTERM` the services stop taking requests and let those in flight finish (graceful shutdown, up to 20 seconds).

## Tracing

The gateway and every microservice are instrumented with Micrometer Observation, bridged to [OpenTelemetry](https://opentelemetry.io/) by Spring Boot, so one trace follows a request from the gateway through each gRPC call to the database queries behind it:

```text
api-gateway  ── HTTP POST / ── GraphQL operation ── gRPC client call ──┐
users-svc    ── gRPC server call ── JDBC queries (datasource-micrometer) ┘
```

- **Export.** Spans go over OTLP/HTTP to the endpoint in `MANAGEMENT_OPENTELEMETRY_TRACING_EXPORT_OTLP_ENDPOINT`; Docker Compose and Kubernetes send them to an OpenTelemetry Collector, which forwards them to Jaeger or any OTLP backend. Without the variable, nothing is exported.
- **Sampling.** `OTEL_TRACES_SAMPLER_ARG` (1 by default) is the share of requests traced. The gateway decides for each request and the services follow the decision that comes with each call (W3C `traceparent` in the gRPC metadata), so a trace is kept or dropped whole.
- **Subscriptions** carry the trace context in their Redis messages (`_traceContext`), so the delivery of an event joins the trace of the mutation that caused it.
- **Resource attributes.** `OTEL_RESOURCE_ATTRIBUTES` adds to every span, for example `deployment.environment.name`.

## Health Checks

| Service | Liveness | Readiness |
| --- | --- | --- |
| api-gateway | `GET /healthz`: the process serves HTTP | `GET /readyz`: users-svc, posts-svc, comments-svc and mailer-svc answer their gRPC health check with `SERVING` (search-svc is left out: only search needs it) |
| users/posts/comments-svc | gRPC health service `liveness` | the default gRPC health service: the database answers |
| search-svc | gRPC health service `liveness` | the default gRPC health service: OpenSearch answers |
| mailer-svc | gRPC health service `liveness` | the default gRPC health service |

Docker Compose checks the gRPC services with [`grpc_health_probe`](https://github.com/grpc-ecosystem/grpc-health-probe), which the images carry, and Kubernetes with its native gRPC probes.

## Testing

Every module has JUnit 5 tests with AssertJ; JaCoCo writes coverage reports to `build/reports/jacoco`. Run them all with `./gradlew build` (or `make test`), with Docker running.

- **users-svc, posts-svc and comments-svc** start the service on a random port against PostgreSQL and Redis in Testcontainers, and call it over gRPC: queries and filters, pages, the cache, the search outbox and feed, errors and health.
- **search-svc** runs against a real OpenSearch in a container: indexing from the feeds, deletes and out-of-order changes, filling a new index version, pages, highlights, the query syntax and drafts.
- **mailer-svc** sends through [Mailpit](https://mailpit.axllent.org) in a container and reads the mail back.
- **api-gateway** starts the whole gateway with Redis in a container and in-memory fakes of the microservices behind an in-process gRPC server, sends its GraphQL operations over HTTP with the JDK's `HttpClient` (subscriptions over a `graphql-ws` WebSocket), and covers auth cookies, refresh token rotation and reuse, password resets, the welcome and reset emails, rate limits, drafts and their comments, batching, CORS, CSRF, limits, error masking, search, subscriptions, the health endpoints and the production profile. It also checks the sample operations in `api-gateway/examples.graphql` against the schema and the operation limits.
- **web-app** has [Vitest](https://vitest.dev/) and Testing Library suites (`npm test` in `web-app/`).

CI also starts the whole stack with Docker Compose and smoke-tests the API, search, the web app and a trace that crosses three services.

## Deployment

The images build from the shared [`Dockerfile`](Dockerfile): a Gradle build on the Temurin 27 JDK, then the application's jar extracted into layers (dependencies apart from the application's own classes) on the Temurin 27 JRE (Alpine), as a non-root user. `MODULE` names the application's Gradle project and the target its kind (`grpc-service` or `gateway`):

```sh
docker build --build-arg MODULE=microservices:users-svc --target grpc-service -t users-svc .
docker build --build-arg MODULE=api-gateway --target gateway -t api-gateway .
```

The heap follows the container's memory limit (`-XX:MaxRAMPercentage=75`). Kubernetes manifests, with PgBouncer, the OpenTelemetry Collector, autoscaling, network policies and hardening, are in [`k8s/`](k8s/README.md).

### Continuous Delivery

`.github/workflows/deploy.yml` builds the seven images once CI passes on `main`, pushes them to GitHub Container Registry with signed build provenance, and rolls them out to dev, then staging, then prod, each a [GitHub Environment](https://docs.github.com/actions/deployment/targeting-different-environments/using-environments-for-deployment) whose protection rules (such as required reviewers) gate it. See [k8s/README.md](k8s/README.md) for what each environment needs.

## License

[MIT](LICENSE)
