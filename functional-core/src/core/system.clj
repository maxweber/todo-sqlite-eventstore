(ns core.system
  "Unified entry point for the functional core.

   Prepends the core's base transcript (the route register) to every
   incoming transcript. Handler vars never cross the shell/core
   boundary; the shell only sends the request entries. Transcripts with
   a `:ring/request` are routed via parts2.ring.route; transcripts with
   a `:command/request` continue the todo command state machines."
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
  (cond
    (transcript/latest-value transcript :ring/request)
    (if (transcript/latest-value transcript :ring/response)
      []
      (or (route/router (into (base-transcript) transcript))
          []))

    (transcript/latest-value transcript :command/request)
    (todo/next-entries transcript)

    :else
    (throw (ex-info "Transcript has neither :ring/request nor :command/request"
                    {:transcript/entry-types (mapv first transcript)}))))
