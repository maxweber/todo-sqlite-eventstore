(ns shell.part
  (:require [shell.db :as db]))

(defn add-ds
  "Adds :db/ds to the world map."
  [w]
  (assoc w :db/ds (db/get-ds)))
