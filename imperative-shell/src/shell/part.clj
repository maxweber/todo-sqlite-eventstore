(ns shell.part
  (:require [shell.db :as db]
            [ring.util.response :as response]
            [hiccup2.core :as hiccup]))

(defn hiccup-response
  "Returns a Ring HTML response."
  [hiccup]
  (-> (hiccup/html hiccup)
      (str)
      (response/response)
      (response/content-type "text/html")
      (response/charset "UTF-8")))

(defn add-hiccup-response
  "Adds a `:ring/response` and renders `:ring/hiccup-response` as HTML."
  [w]
  (if-let [response (:ring/hiccup-response w)]
    (assoc w
           :ring/response
           (hiccup-response response))
    w))

(defn add-ds
  "Adds :db/ds to the world map."
  [w]
  (assoc w :db/ds (db/get-ds)))
