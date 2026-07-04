(ns app.core-shell.command
  "Glue between the command endpoint and the core/shell transcript runner.

   All non-determinism a core needs (time, UUIDs) is put into the initial
   transcript here, in the shell. When `CORE_SOCKET_PATH` is set the core
   runs in the isolated core-service container and is reached via nippy
   frames over a unix domain socket; otherwise it runs in-process."
  (:require [app.core-shell.client :as client]
            [app.core-shell.shell :as shell]
            [app.core-shell.tools :as tools]
            [app.core.todo :as todo-core]
            [app.core.transcript :as transcript]
            [app.event-processor :as event-processor]
            [app.events.core :as events]))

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
    todo-core/next-entries))

(defn command-result->events
  "Enrich the pure event specs from the core with event metadata."
  [result]
  (mapv events/make-event (:events result)))

(defn run-command!
  [w]
  (let [transcript (shell/run-transcript!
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
