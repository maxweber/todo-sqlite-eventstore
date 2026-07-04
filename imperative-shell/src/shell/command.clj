(ns shell.command
  "Glue between the command endpoint and the core/shell transcript runner.

   All non-determinism a core needs (time, UUIDs) is put into the initial
   transcript here, in the shell. When `CORE_SOCKET_PATH` is set the core
   runs in the isolated core-service container and is reached via nippy
   frames over a unix domain socket; otherwise it runs in-process."
  (:require [shell.client :as client]
            [shell.runner :as runner]
            [shell.tools :as tools]
            [core.system :as core-system]
            [core.transcript :as transcript]
            [shell.event-processor :as event-processor]
            [shell.events.core :as events]))

(defn initial-transcript
  [w]
  [[:stream/id (random-uuid)]
   [:command/request (:command w)]
   [:clock/now (java.util.Date.)]
   [:random/uuid (random-uuid)]])

(defn next-entries-fn
  []
  (if-let [socket-path (System/getenv "CORE_SOCKET_PATH")]
    (partial client/remote-next-entries socket-path)
    core-system/next-entries))

(defn command-result->events
  "Enrich the pure event specs from the core with event metadata."
  [result]
  (mapv events/make-event (:events result)))

(defn run-command!
  [w]
  (let [transcript (runner/run-transcript!
                     (initial-transcript w)
                     (next-entries-fn)
                     #(tools/perform-tool-call! w %))
        result (transcript/latest-value transcript :command/result)]
    (event-processor/process-events!
      w
      (if (:success? result)
        {:ok (command-result->events result)
         :aggregate-id (:aggregate-id result)}
        {:error (:error result)}))))
