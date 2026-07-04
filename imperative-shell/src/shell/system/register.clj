(ns shell.system.register
  (:require [shell.ui-page]
            [shell.resource]
            [shell.core-router]
            [shell.todo]
            [parts.ring.route]
            [parts.ring.query-endpoint]
            [parts.ring.command-endpoint]))

(defn get-register
  []
  (concat
   shell.resource/register
   shell.core-router/register
   shell.ui-page/register
   shell.todo/register
   parts.ring.route/register
   [{:ring/route [:post "/query"]
     :ring/handler #'parts.ring.query-endpoint/prepare}
    {:ring/route [:post "/command"]
     :ring/handler #'parts.ring.command-endpoint/prepare}]))
