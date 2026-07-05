(ns shell.core-router
  "Ring dispatcher that lets the functional core route requests.

   Builds a transcript from the data part of the Ring request and runs
   it through the core. All non-determinism a core may need (time,
   UUIDs, stream id) is put into the initial transcript here, in the
   shell. When `CORE_SOCKET_PATH` is set the core runs in the isolated
   core-service container and is reached via nippy frames over a unix
   domain socket; otherwise it runs in-process.

   A request body is slurped into a `[:ring/body ...]` entry, so the
   core never sees the InputStream. This consumes the body even when the
   core declines the request - fine as long as no shell dispatcher after
   this one reads request bodies.

   When the completed transcript contains a `:ring/response`, the
   request is handled; otherwise this dispatcher declines and
   `parts.ring.dispatch` falls through to the next dispatcher."
  (:require [core.system :as core-system]
            [core.transcript :as transcript]
            [shell.client :as client]
            [shell.part :as part]
            [shell.runner :as runner]
            [shell.tools :as tools]))

(defn next-entries-fn
  []
  (if-let [socket-path (System/getenv "CORE_SOCKET_PATH")]
    (partial client/remote-next-entries socket-path)
    core-system/next-entries))

(defn request-data
  "The data part of a Ring request."
  [request]
  (select-keys request [:request-method :uri :query-string :headers]))

(defn body-entries
  [request]
  (when-let [body (:body request)]
    [[:ring/body (if (string? body)
                   body
                   (slurp body))]]))

(defn initial-transcript
  [request]
  (into [[:stream/id (random-uuid)]
         [:ring/request (request-data request)]
         [:clock/now (java.util.Date.)]]
        (body-entries request)))

(defn dispatcher
  [w]
  (let [w* (part/add-ds w)]
    (try
      (let [transcript (runner/run-transcript!
                         (initial-transcript (:ring/request w*))
                         (next-entries-fn)
                         #(tools/perform-tool-call! w* %))]
        (when-let [response (transcript/latest-value transcript
                                                     :ring/response)]
          (assoc w* :ring/response response)))
      (catch Exception e
        ;; An aborted transcript (a tool call threw, see the decision
        ;; record on `shell.runner/run-transcript!`) carries the
        ;; transcript in its ex-data.
        ((:log/log w* println) {:log/error :core-transcript-aborted
                                :exception e})
        (assoc w* :ring/response
               {:status 500
                :headers {"Content-Type" "text/plain"}
                :body "internal server error"})))))

(def register
  [{:ring/dispatcher #'dispatcher}])
