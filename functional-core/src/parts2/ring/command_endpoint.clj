(ns parts2.ring.command-endpoint
  "Transcript-based port of parts.ring.command-endpoint.

   Commands are registered as `:system/register` transcript entries:

       [:system/register {:command/kind :command/add-todo
                          :command/next-entries #'your-command}]

   The endpoint parses the transit body, appends the `:command/request`
   entry, and delegates to the registered command state machine. When the
   command succeeds, the endpoint requests one recorded uuid per decided
   event via `:random/uuid` tool calls - each with its own tool id
   (`:command/event-0-id`, ...), so every identity has a stable address
   in the transcript. It stamps identity and `:clock/now` onto the event
   specs and emits an `:event-store/append` tool call; the shell appends
   the complete events verbatim. The final `[:ring/response ...]`
   mirrors the response params of the original endpoint."
  (:require [core.events :as events]
            [core.transcript :as transcript]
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

(defn event-id-tool-id
  [index]
  (keyword "command" (str "event-" index "-id")))

(defn append-entries
  "Request one recorded uuid per decided event, emit the append tool
   call for the stamped events, or wrap the append outcome into the
   response."
  [transcript result]
  (if-let [append (transcript/tool-result transcript :command/append)]
    (if (:cognitect.anomalies/category (:value append))
      [(response-entry {:success? false
                        :error :append-failed})]
      [(response-entry {:success? true
                        :aggregate-id (:aggregate-id result)})])
    (let [indexes (range (count (:events result)))
          event-ids (mapv (fn [index]
                            (:value (transcript/tool-result
                                      transcript
                                      (event-id-tool-id index))))
                          indexes)]
      (cond
        (some :cognitect.anomalies/category event-ids)
        [(response-entry {:success? false
                          :error :append-failed})]

        (some nil? event-ids)
        (let [missing (some (fn [index]
                              (when (nil? (get event-ids index))
                                index))
                            indexes)]
          [[:tool/call {:tool/id (event-id-tool-id missing)
                        :tool/name :random/uuid}]])

        :else
        [[:tool/call {:tool/id :command/append
                      :tool/name :event-store/append
                      :events (events/stamped-events
                                (:events result)
                                event-ids
                                (transcript/latest-value transcript
                                                         :clock/now))}]]))))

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
