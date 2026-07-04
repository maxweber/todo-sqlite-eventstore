(ns core.system
  "Entry point for the functional core.

   Prepends the core's base transcript (the route register) to every
   incoming transcript and routes the `:ring/request` via
   parts2.ring.route. Every transcript enters through a Ring request;
   commands are appended as `:command/request` entries by
   parts2.ring.command-endpoint within the same transcript. A future
   non-HTTP entry (e.g. scheduled commands) needs the append
   orchestration extracted from the command endpoint first."
  (:require [core.pages :as pages]
            [core.todo :as todo]
            [core.transcript :as transcript]
            [parts2.ring.command-endpoint :as command-endpoint]
            [parts2.ring.query-endpoint :as query-endpoint]
            [parts2.ring.route :as route]))

(def register
  (into [{:ring/route [:get "/"]
          :ring/handler #'pages/redirect-to-todos}
         {:ring/route [:get "/health"]
          :ring/handler #'pages/health}
         {:ring/route [:get "/ui/*"]
          :ring/handler #'pages/ui-page}
         {:ring/route [:post "/query"]
          :ring/handler #'query-endpoint/handler}
         {:ring/route [:post "/command"]
          :ring/handler #'command-endpoint/handler}]
        todo/register))

(defn base-transcript
  []
  (mapv (fn [entry]
          [:system/register entry])
        register))

(defn next-entries
  [transcript]
  (if (transcript/latest-value transcript :ring/request)
    (if (transcript/latest-value transcript :ring/response)
      []
      (or (route/router (into (base-transcript) transcript))
          []))
    (throw (ex-info "Transcript has no :ring/request"
                    {:transcript/entry-types (mapv first transcript)}))))
