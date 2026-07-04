(ns parts2.ring.command-endpoint
  "Transcript-based port of parts.ring.command-endpoint.

   Commands are registered as `:system/register` transcript entries:

       [:system/register {:command/kind :command/add-todo
                          :command/next-entries #'your-command}]

   The endpoint parses the transit body, appends the `:command/request`
   entry, and delegates to the registered command state machine. When the
   command succeeds, the endpoint emits an `:event-store/append` tool
   call for the decided events; the shell enriches and appends them. The
   final `[:ring/response ...]` mirrors the response params of the
   original endpoint."
  (:require [core.transcript :as transcript]
            [parts2.ring.transit :as transit]))

(defn find-command-def
  [transcript kind]
  (some (fn [[entry-type value]]
          (when (and (= entry-type :system/register)
                     (:command/next-entries value)
                     (= kind (:command/kind value)))
            value))
        transcript))

(defn response-entry
  [params]
  [:ring/response (transit/response params)])

(defn append-entries
  "Emit the append tool call for the decided events, or wrap the append
   outcome into the response."
  [transcript result]
  (if-let [append (transcript/tool-result transcript :command/append)]
    (if (:cognitect.anomalies/category (:value append))
      [(response-entry {:success? false
                        :error :append-failed})]
      [(response-entry {:success? true
                        :aggregate-id (:aggregate-id result)})])
    [[:tool/call {:tool/id :command/append
                  :tool/name :event-store/append
                  :events (:events result)}]]))

(defn run-command
  [transcript command-def]
  (try
    ((:command/next-entries command-def) transcript)
    (catch Exception _
      [(response-entry {:success? false
                        :error :command-fn-failed})])))

(defn handler
  [transcript]
  (if-let [params (transcript/latest-value transcript :ring/request-params)]
    (if-let [result (transcript/latest-value transcript :command/result)]
      (if (:success? result)
        (append-entries transcript result)
        [(response-entry {:success? false
                          :error (:error result)})])
      (if-let [command-def (find-command-def transcript
                                             (:command/kind params))]
        (if (transcript/latest-value transcript :command/request)
          (run-command transcript command-def)
          [[:command/request params]])
        [(response-entry {:success? false
                          :error :unkown-command-type
                          :command params})]))
    (transit/add-request-params transcript)))
