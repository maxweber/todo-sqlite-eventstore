(ns app.todo
  (:require [app.commands.todo :as cmd]
            [app.projections.todo :as proj]
            [app.workflow :as workflow]
            [replay.core :as replay]))

(defn- row->todo
  [row]
  {:id (parse-uuid (:id row))
   :text (:text row)
   :completed (= 1 (:completed row))})

(defn query-todos
  [_query]
  {:todos (mapv row->todo
                (replay/effect! [:projection/query
                                 {:select [:id :text :completed]
                                  :from [:todos]}]))})

(defn query-todos-handler
  [w]
  (assoc w
         :query/result
         (workflow/run-workflow! w query-todos (:query w))))

(defn add-todo-handler
  [w]
  (assoc w
         :command/result
         (workflow/run-workflow! w cmd/add-todo (:command w))))

(defn toggle-todo-handler
  [w]
  (assoc w
         :command/result
         (workflow/run-workflow! w cmd/toggle-todo (:command w))))

(defn delete-todo-handler
  [w]
  (assoc w
         :command/result
         (workflow/run-workflow! w cmd/delete-todo (:command w))))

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
