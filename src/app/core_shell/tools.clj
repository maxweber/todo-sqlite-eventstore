(ns app.core-shell.tools
  "App-specific tool implementations for core/shell transcripts."
  (:require [next.jdbc :as jdbc]
            [next.jdbc.result-set :as rs]))

(defn perform-tool-call!
  [w call]
  (case (:tool/name call)
    :sql/query
    (jdbc/execute! (:db/ds w)
                   (:sql call)
                   {:builder-fn rs/as-unqualified-maps})

    (throw (ex-info "Unknown core-shell tool"
                    {:tool/call call}))))
