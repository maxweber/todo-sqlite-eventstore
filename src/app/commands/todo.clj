(ns app.commands.todo
  "Deterministic todo command workflows."
  (:require [app.events.todo :as events]
            [clojure.string :as str]
            [replay.core :as replay]))

(defn- find-todo
  [id]
  (first
   (replay/effect! [:projection/query
                    {:select [:id :text :completed]
                     :from [:todos]
                     :where [:= :id (str id)]}])))

(defn- failure
  [message]
  {:success? false
   :error message})

(defn- persist!
  [aggregate-id event]
  (replay/effect! [:event-store/append {:events [event]}])
  {:success? true
   :aggregate-id aggregate-id})

(defn add-todo
  [command]
  (let [text (get-in command [:command/data :text])]
    (cond
      (or (not (string? text)) (str/blank? text))
      (failure "Text cannot be empty")

      (> (count text) 500)
      (failure "Text cannot exceed 500 characters")

      :else
      (let [id (replay/effect! [:id/new])
            event (events/todo-created id (str/trim text))]
        (persist! id event)))))

(defn toggle-todo
  [command]
  (let [id (get-in command [:command/data :id])
        todo (find-todo id)]
    (if-not todo
      (failure "Todo not found")
      (persist! id
                (if (= 1 (:completed todo))
                  (events/todo-uncompleted id)
                  (events/todo-completed id))))))

(defn delete-todo
  [command]
  (let [id (get-in command [:command/data :id])
        todo (find-todo id)]
    (if-not todo
      (failure "Todo not found")
      (persist! id (events/todo-deleted id)))))
