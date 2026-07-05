(ns shell.tools
  "App-specific tool implementations for core/shell transcripts.

   Error convention (see the decision record on
   `shell.runner/run-transcript!`): a tool exception ABORTS the
   transcript. None of these tools documents failures as data - SQLite
   or the EventStore failing means the world is broken. A tool whose
   failures are business-meaningful would catch them and return
   cognitect anomaly maps via `shell.runner/throwable->anomaly`."
  (:require [next.jdbc :as jdbc]
            [next.jdbc.result-set :as rs]
            [shell.event-processor :as event-processor]
            [shell.event-store :as event-store]))

(defn catch-up!
  "Catches the SQLite read model up when the world carries the system
   register. Simulated worlds without a register skip this, so the tool
   behaves the same in tests without touching the EventStore."
  [w]
  (when-let [get-register (:system/get-register w)]
    (event-processor/catch-up! (:db/ds w) (get-register))))

(defn perform-tool-call!
  [w call]
  (case (:tool/name call)
    :random/uuid
    (random-uuid)

    :sql/query
    (do
      (catch-up! w)
      (jdbc/execute! (:db/ds w)
                     (:sql call)
                     {:builder-fn rs/as-unqualified-maps}))

    :event-store/append
    (let [events* (:events call)]
      (when (seq events*)
        (event-store/append-events! events*))
      (catch-up! w)
      {:events/appended (count events*)})

    (throw (ex-info "Unknown core-shell tool"
                    {:tool/call call}))))
