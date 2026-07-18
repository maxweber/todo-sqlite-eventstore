(ns app.todo
  (:require [app.commands.todo :as cmd]
            [app.effects :as effects]
            [app.projections.todo :as proj]))

(defn- row->todo
  [row]
  {:id (parse-uuid (:id row))
   :text (:text row)
   :completed (= 1 (:completed row))})

(defn query-todos
  [w]
  [:query/result
   {:todos (mapv row->todo (::todo-rows w))}])

(defn query-todos-start
  [_w]
  [::todo-rows
   (list :projection/query
         {:select [:id :text :completed]
          :from [:todos]})
   #'query-todos])

(defn query-todos-handler
  [w]
  (effects/run! w #'query-todos-start))

(defn add-todo-handler
  [w]
  (effects/run! w #'cmd/add-todo-start))

(defn toggle-todo-handler
  [w]
  (effects/run! w #'cmd/toggle-todo-start))

(defn delete-todo-handler
  [w]
  (effects/run! w #'cmd/delete-todo-start))

(def register
  [{:query/kind :query/todos
    :query/fn #'query-todos-handler}
   {:command/kind :command/add-todo
    :command/fn #'add-todo-handler}
   {:command/kind :command/toggle-todo
    :command/fn #'toggle-todo-handler}
   {:command/kind :command/delete-todo
    :command/fn #'delete-todo-handler}
   {:projection/create #'proj/create-todos}
   {:projection/event-kind :todo/created
    :projection/fn #'proj/todo-created}
   {:projection/event-kind :todo/completed
    :projection/fn #'proj/todo-completed}
   {:projection/event-kind :todo/uncompleted
    :projection/fn #'proj/todo-uncompleted}
   {:projection/event-kind :todo/deleted
    :projection/fn #'proj/todo-deleted}])
