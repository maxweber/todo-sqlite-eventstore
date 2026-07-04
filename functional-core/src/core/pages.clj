(ns core.pages
  "Pure Ring handlers. Each consumes a transcript and returns the next
   entries to append."
  (:require [hiccup2.core :as hiccup]))

(defn html-response
  [hiccup-data]
  {:status 200
   :headers {"Content-Type" "text/html; charset=UTF-8"}
   :body (str (hiccup/html hiccup-data))})

(defn redirect-to-todos
  [_transcript]
  [[:ring/response {:status 302
                    :headers {"Location" "/ui/todos"}
                    :body ""}]])

(defn health
  [_transcript]
  [[:ring/response {:status 200
                    :body "ok"}]])

(defn ui-page
  "Landing page for the replicant UI."
  [_transcript]
  [[:ring/response
    (html-response
      [:html.overflow-auto
       {:lang "en"}
       [:head
        [:script {:src "https://cdn.tailwindcss.com"}]]
       [:body
        [:div#app.overflow-auto]
        [:script {:src "/js/ui.js"}]]])]])
