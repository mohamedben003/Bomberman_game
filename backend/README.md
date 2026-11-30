# Bomberman backend

Spring Boot application that owns guest sessions, matchmaking, the waiting-room timers, the
authoritative Bomberman engine, WebSocket broadcasts and completed-match history. The wire contract
is [`docs/PROTOCOL.md`](../docs/PROTOCOL.md); the gameplay numbers are
[`docs/GAME_RULES.md`](../docs/GAME_RULES.md).

Stack: Java 25, Spring Boot 4.2, Spring WebMVC, Spring WebSocket, Spring Data JPA, Flyway,
Bean Validation, PostgreSQL 16, JUnit 6 and Testcontainers.

## Prerequisites

- JDK 25
- PostgreSQL 16 running locally (or any reachable PostgreSQL 16)
- Docker for the persistence and WebSocket integration tests
- The Maven wrapper is committed, so no Maven install is needed

## Start

```bash
createdb bomberman

export DB_URL=jdbc:postgresql://localhost:5432/bomberman
export DB_USERNAME=bomberman
export DB_PASSWORD=secret

cd backend
./mvnw spring-boot:run
```

Flyway creates `players`, `matches` and `participations` on the first start. The application listens
on `http://localhost:8080`. The Angular dev server proxies `/api` and `/ws` to this port.

The backend fails clearly when the database is missing or unreachable; check `DB_URL`,
`DB_USERNAME` and `DB_PASSWORD` first.

### Configuration

| Variable | Default | Purpose |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/bomberman` | JDBC URL |
| `DB_USERNAME` | none | database user |
| `DB_PASSWORD` | none | database password |
| `SERVER_PORT` | `8080` | HTTP and WebSocket port |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:4200` | comma-separated REST origins |
| `WS_ALLOWED_ORIGINS` | `http://localhost:4200` | comma-separated WebSocket origins |

`src/main/resources/application-example.yml` shows the same settings without credentials.
`spring.jpa.hibernate.ddl-auto=validate`, so the entities must match the applied migration.

## REST

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/sessions` | create a guest session: body `{ "nickname": "Ada" }`, `201` with `sessionId`, `playerId`, `nickname`, `createdAt` |
| `GET` | `/api/matches?limit=20` | latest completed matches, newest first, capped at 20 |
| `GET` | `/api/matches/{matchId}` | one completed match with corners, slots, lives and results |

Errors use `{ "code", "message", "timestamp", "path" }`. Nickname failures are `400
INVALID_NICKNAME`, unknown matches `404 MATCH_NOT_FOUND`, malformed parameters `400 INVALID_REQUEST`.

## WebSocket

One native JSON socket per tab at `/ws`, envelope `{ "type": "...", "data": { ... } }`.

Client messages: `JOIN`, `CHAT`, `MOVE`, `STOP`, `PLACE_BOMB`.

Server messages: `ROOM_STATE`, `CHAT`, `MATCH_START`, `TILES`, `SNAPSHOT`, `MATCH_END`, `ERROR`.

Field-by-field payloads and error codes are in [`docs/PROTOCOL.md`](../docs/PROTOCOL.md). Operational
limits:

- first message must be `JOIN` within 5 seconds;
- 4 KiB text frames, text only (binary closes `1003`);
- 60 messages/second/socket, 5 chat messages/5 seconds/player;
- ten malformed or unknown messages close the socket with `1008`;
- a ping is sent every 30 seconds and a silent socket is closed after 90 seconds;
- the match loop runs one fixed 33 ms step per active room, capped at five catch-up steps.

## Gameplay constants

The engine reads only `com.bomberman.game.GameConstants`, which mirrors `docs/GAME_RULES.md` §1:
15x13 board, 3 lives, 3 s fuse, 500 ms flames, 2 s invulnerability, 3.5 tiles/s base speed,
one bomb and one tile of range at start, 65 % blocks and a guaranteed deck with at least three of
each power-up type.

## Persistence

Only completed matches are stored. `players` rows are created with guest sessions;
`matches` and `participations` are written once in a single transaction after the winner is latched,
before `MATCH_END` is broadcast. Live rooms, positions, bombs, flames, timers and chat stay in memory
and are intentionally lost on restart.

Schema: `src/main/resources/db/migration/V1__init.sql` (primary keys, foreign keys, time/outcome/lives
checks, unique `(match_id, player_id)`, history indexes).

## Tests

```bash
cd backend
./mvnw test
```

Docker is needed for `MatchPersistenceTest` and the WebSocket integration tests (Testcontainers
starts PostgreSQL 16). Rule, lobby, timer, rate-limit and engine tests are plain JUnit. There is no
unit-only profile switch; stop Docker and those classes fail at container start.

Covered areas: map determinism and safe zones, movement/collisions/sub-steps, corner assist,
own-bomb pass-through, fuse/range/wall/block/chain rules, power-up reveal and caps, damage and
respawn, winner/draw/disconnect, timer table and room isolation, forged and out-of-phase actions,
chat and frame limits, exactly-once persistence, history ordering and details, and a four-player
match over real sockets that reads its persisted result back through REST.

## Layout

```text
src/main/java/com/bomberman/
├─ common/        error shape, validation limits, exception mapping
├─ config/        WebSocket endpoint, CORS, Clock and scheduling
├─ session/       guest session creation, TTL and cleanup
├─ room/          matchmaking, phases, timers, match orchestration, room events
├─ ws/            socket lifecycle, parsing, rate limits, broadcast adapter
├─ game/          pure engine: constants, model, map, logic and tick loop
├─ match/         persistence of completed matches, history REST API
└─ persistence/   JPA entities and repositories
```

`game/` imports no Spring, JPA or WebSocket types and never reads the clock or a random source
outside its constructor seed.
