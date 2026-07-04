(ns shell.core-router
  "Ring dispatcher that lets the functional core route requests.

   Builds a transcript from the data part of the Ring request and runs
   it through the core. When the completed transcript contains a
   `:ring/response`, the request is handled; otherwise this dispatcher
   declines and `parts.ring.dispatch` falls through to the next
   dispatcher in the register."
  (:require [core.transcript :as transcript]
            [shell.command :as command]
            [shell.runner :as runner]
            [shell.tools :as tools]))

(defn request-data
  "The data part of a Ring request. The core never sees the InputStream
   body or the async channel."
  [request]
  (select-keys request [:request-method :uri :query-string :headers]))

(defn dispatcher
  [w]
  (let [transcript (runner/run-transcript!
                     [[:ring/request (request-data (:ring/request w))]]
                     (command/next-entries-fn)
                     #(tools/perform-tool-call! w %))]
    (when-let [response (transcript/latest-value transcript :ring/response)]
      (assoc w :ring/response response))))

(def register
  [{:ring/dispatcher #'dispatcher}])
