(ns parts2.ring.query-endpoint
  "Transcript-based port of parts.ring.query-endpoint.

   Queries are registered as `:system/register` transcript entries:

       [:system/register {:query/kind :query/todos
                          :query/next-entries #'your-query}]

   The `:query/next-entries` function consumes the transcript (the query
   payload is the latest `:ring/request-params` entry) and returns the
   next entries to append. It may emit `:tool/call` entries; it finishes
   by emitting a `[:query/result ...]` entry, which this endpoint wraps
   into a transit `[:ring/response ...]`."
  (:require [core.transcript :as transcript]
            [parts2.ring.transit :as transit]))

(defn find-query-def
  [transcript kind]
  (some (fn [[entry-type value]]
          (when (and (= entry-type :system/register)
                     (:query/next-entries value)
                     (= kind (:query/kind value)))
            value))
        transcript))

(defn response-entry
  [params]
  [:ring/response (transit/response params)])

(defn run-query
  [transcript query-def]
  (try
    (let [entries (vec ((:query/next-entries query-def) transcript))]
      (if-let [result (transcript/latest-value entries :query/result)]
        (conj entries
              (response-entry {:success? true
                               :result result}))
        entries))
    (catch Exception _
      [(response-entry {:success? false
                        :error :query-fn-failed})])))

(defn handler
  [transcript]
  (if-let [params (transcript/latest-value transcript :ring/request-params)]
    (if-let [query-def (find-query-def transcript (:query/kind params))]
      (run-query transcript query-def)
      [(response-entry {:success? false
                        :error :unkown-query-type
                        :query params})])
    (transit/add-request-params transcript)))
