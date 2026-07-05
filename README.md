# Todo app with an S3 event store and SQLite read model

A basic todo app that stores events in Tigris Data and uses SQLite for the
projected todos read model. Events are the source of truth; the SQLite DB is
derived state.

## Why

Relational databases mix essential state with derived state. Imagine an Excel
spreadsheet where cells containing formulas do not update automatically, and
worse, they store the computed result instead of the formula itself. It's
immediately obvious that this is something you want to avoid.

Event sourcing separates the two. Events are immutable values, stored forever.
The read model is derived state. If a projection changes, build a new SQLite DB
from the event stream and switch to it when it is ready.

Events also force you to assign a meaning to what happened. Transactions in
relational databases can be fairly arbitrary. External event streams, such as
those from [a billing
provider](https://developer.paddle.com/api-reference/events/list-events), make
this especially clear: you can build your own read model and keep it up to date
simply by applying new events as they arrive.

## Architecture

### Event store

Events are appended as EDN commits to a Tigris Data bucket using
[`simplemono/eventstore`](https://github.com/simplemono/eventstore)'s
pack-aware `simplemono.eventstore.s3-packs` module.

Object keys use the configured stream prefix:

```text
{EVENT_STORE_PREFIX}/commits/{inverted-commit-number-019d}
```

Commit `0` is stored as `9223372036854775807`, commit `1` as
`9223372036854775806`, and so on. This makes the latest commit sort first in
LIST results. Requests include `X-Tigris-Consistent: true`.

The same EventStore value is used for appends and replay. It writes normal S3
commit objects and reads from immutable 1000-commit packs when packs exist,
falling back to commit objects for the unpacked tail. Missing full packs can be
created from the REPL:

```clojure
(shell.event-store/pack-completed-ranges!)
```

### SQLite projections

SQLite projection tables are maintained by
[`simplemono/sqlite-event-projection`](https://github.com/simplemono/sqlite-event-projection).
The app catches SQLite up from the EventStore before queries and after command
writes. This keeps the read model current even when more than one process writes
to the same event stream.

The SQLite DB file includes the projection version:

```text
data/db-v1.db
```

When projection logic or schema changes, bump `shell.db/projection-version` and
build a new DB file from the event stream instead of mutating the old one.

### Data-driven registration

Queries, commands, routes, and projections are registered as data maps
in the functional core (`core.todo/register`, `core.system/register`,
`core.projections.todo/register`). The projections are pure event ->
honeysql-data transforms; the shell's catch-up machinery formats and
executes them against SQLite:

```clojure
;; in core.todo
(def register
  [{:query/kind :query/todos
    :query/next-entries #'query-todos-next-entries}
   {:command/kind :command/add-todo
    :command/next-entries #'add-todo-next-entries}
   ...])

;; in core.projections.todo
(def register
  [{:projection/create #'create-todos}
   {:projection/event-kind :todo/created
    :projection/fn #'todo-created}
   ...])
```

### Processing flow

1. Browser sends a command via `/command`
2. `shell.core-router` builds a transcript (request data, slurped body,
   time, UUIDs) and runs it against the functional core
3. The core parses the transit body (`parts2.ring.command-endpoint`),
   dispatches to the command state machine, which reads the SQLite read
   model through `:sql/query` tool calls (the tool catches SQLite up
   from the EventStore before every read)
4. On success the core emits an `:event-store/append` tool call; the
   shell enriches the events, appends them to the S3 event store, and
   catches SQLite up again so this process observes its own write
5. The core wraps the outcome into a transit `:ring/response`

### Rebuild

Build a new SQLite DB file from the event stream at the REPL:

```clojure
(require '[simplemono.sqlite-event-projection :as projection]
         '[shell.db :as db]
         '[shell.event-store :as event-store]
         '[shell.system.register :as register])

(projection/build-db-file! {:event-store @event-store/store
                            :db/path "data/db-v2.db"
                            :projection/version 2
                            :projection/register (register/get-register)})
```

Switch the app to the new file by bumping `shell.db/projection-version` and
restarting. Rollback means switching back to the old versioned DB file and
catching it up from the EventStore.

## Tigris Data configuration

Copy `.env.example` to `.env` and fill in your bucket details:

```sh
export EVENT_STORE_BUCKET=your-tigris-bucket
export EVENT_STORE_PREFIX=todo/dev
export EVENT_STORE_ENDPOINT=https://t3.storage.dev
export EVENT_STORE_REGION=auto
export EVENT_STORE_ACCESS_KEY_ID=your-access-key-id
export EVENT_STORE_SECRET_ACCESS_KEY=your-secret-access-key
```

`EVENT_STORE_PREFIX` scopes this app to one event stream inside the bucket.
Use a different prefix for each environment or tenant.

## Development

    bin/dev-start

Starts the JVM backend (nREPL on port 4000) and shadow-cljs (browser on port
3001).

## Isolated functional core

The backend is split into two tools.deps projects:

- `functional-core/` holds the pure decision cores (`core.*`) and the
  transcript-based parts (`parts2.*`). Its `deps.edn` allows only
  side-effect-free libraries (currently clout for route matching,
  transit-clj for payload encoding, and hiccup for HTML rendering).
- `imperative-shell/` holds everything that performs side effects
  (`shell.*`): the transcript runner, tool implementations, HTTP
  endpoints, EventStore and SQLite access. It depends on
  `functional-core` via `:local/root`.

The core also routes Ring requests. `core.system` prepends a base
transcript with `[:system/register ...]` entries (the route register) to
every incoming transcript; `parts2.ring.route` matches the
`[:ring/request ...]` entry against it and calls the pure handler, which
returns entries such as `[:ring/response ...]`. `shell.core-router` is a
`:ring/dispatcher` that offers each request to the core first and falls
through to the shell's own dispatchers when the core returns no
response. Handler vars never cross the shell/core boundary because the
register lives inside the core.

The `/query` and `/command` endpoints are transcript-based ports of the
parts library (`parts2.ring.query-endpoint`,
`parts2.ring.command-endpoint`, `parts2.ring.transit`): the shell slurps
the request body into a `[:ring/body ...]` entry, the core decodes the
transit payload, dispatches to the registered query/command state
machine, emits an `:event-store/append` tool call for decided events,
and encodes the transit response - one transcript records the whole
request from parse to response.

A core consumes an append-only transcript and returns only the next
entries to append. Side effects are requested as `:tool/call` entries
(e.g. `:sql/query`); the shell executes them and appends `:tool/result`
entries. All non-determinism is a recorded effect: time enters as
`:clock/now`, and fresh identities - todo ids, event ids - are
requested through `:random/uuid` tool calls whose results are recorded
in the transcript before use (`core.events` stamps them onto the
decided event specs). Replaying a transcript reuses the recorded
values, so the stored events are identical on every replay and a
re-executed append stays detectable by `:event/id` - the foundation
for durable, resumable transcripts.

Error convention (decision record on `shell.runner/run-transcript!`):
a throwing tool call ABORTS the transcript - the runner rethrows as
ex-info with the transcript in the ex-data, so the full decision
history travels with the exception. Failures that are
business-meaningful are part of a tool's response schema: the TOOL
catches them and returns cognitect anomaly maps as data. Cores only
contain anomaly branches for tools whose contract documents them; in
this app no tool does.

State machines record their position as the fully qualified SYMBOL of
the next decision function (`[:core/state `add-todo-after-count]`),
dispatched via `resolve` (decision record on `core.todo/continue`):
transcripts are trusted, not durable, and always finish under the app
version that started them, so no state-keyword vocabulary and no
registry are needed.

The transcript is analogous to an LLM conversation: the core is the
stateless model that reads the transcript and emits tool calls, the shell
is the harness that executes them.

Three enforcement layers keep the cores pure:

- `bin/check-core` compiles `functional-core` on its own zero-dependency
  classpath, so a core namespace that requires shell code or an I/O
  library fails to compile at all.
- `test/core/purity_test.clj` fails CI when a `core.*` namespace
  requires anything outside `clojure.*` and `core.*`.
- The core-service container runs with `--network=none`, so the cores
  physically cannot perform network side effects. The shell reaches it
  with nippy frames over a unix domain socket.

Run the cores in the isolated container:

```sh
docker build -f Dockerfile.core -t todo-core .
mkdir -p run
docker run -d --name todo-core-service --network=none \
  -v "$PWD/run:/run/core" todo-core

CORE_SOCKET_PATH=run/core.sock bin/dev-start
```

Without `CORE_SOCKET_PATH` the same cores run in-process.

Simulation tests in `test/shell/sim_test.clj` run the real shell
loop against an in-memory SQLite world built from the production
projections, including injected tool faults. Run all tests with:

```sh
clojure -M:test
```

## Licence

MIT
