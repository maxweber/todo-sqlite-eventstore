(ns app.commands.todo
  "Pure todo command flows."
  (:require [app.events.todo :as events]
            [clojure.string :as str]))

(defn- failure
  [message]
  [:command/result
   {:success? false
    :error message}])

(defn- append-event
  [aggregate-id event]
  [(list :event-store/append {:events [event]})
   :command/result
   {:success? true
    :aggregate-id aggregate-id}])

(defn- todo-query
  [id]
  {:select [:id :text :completed]
   :from [:todos]
   :where [:= :id (str id)]})

(defn add-todo
  [w]
  (let [id (::todo-id w)
        text (get-in w [:command :command/data :text])]
    (append-event id (events/todo-created id (str/trim text)))))

(defn add-todo-start
  [w]
  (let [text (get-in w [:command :command/data :text])]
    (cond
      (or (not (string? text)) (str/blank? text))
      (failure "Text cannot be empty")

      (> (count text) 500)
      (failure "Text cannot exceed 500 characters")

      :else
      [::todo-id (list :id/new)
       #'add-todo])))

(defn toggle-todo
  [w]
  (let [id (get-in w [:command :command/data :id])
        todo (first (::todo-rows w))]
    (if-not todo
      (failure "Todo not found")
      (append-event id
                    (if (= 1 (:completed todo))
                      (events/todo-uncompleted id)
                      (events/todo-completed id))))))

(defn toggle-todo-start
  [w]
  (let [id (get-in w [:command :command/data :id])]
    [::todo-rows (list :projection/query (todo-query id))
     #'toggle-todo]))

(defn delete-todo
  [w]
  (let [id (get-in w [:command :command/data :id])
        todo (first (::todo-rows w))]
    (if-not todo
      (failure "Todo not found")
      (append-event id (events/todo-deleted id)))))

(defn delete-todo-start
  [w]
  (let [id (get-in w [:command :command/data :id])]
    [::todo-rows (list :projection/query (todo-query id))
     #'delete-todo]))
