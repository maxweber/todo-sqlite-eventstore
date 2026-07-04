(ns shell.tools
  "App-specific tool implementations for core/shell transcripts."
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
    :random/uuids
    (vec (repeatedly (:count call 1) random-uuid))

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
