(ns shell.todo
  "Projection registrations for todo events. Queries and commands are
   implemented in the functional core (see core.todo) and served through
   shell.core-router."
  (:require [shell.projections.todo :as proj]))

(def register
  [{:projection/create #'proj/create-todos}
   {:projection/event-kind :todo/created
    :projection/fn #'proj/todo-created}
   {:projection/event-kind :todo/completed
    :projection/fn #'proj/todo-completed}
   {:projection/event-kind :todo/uncompleted
    :projection/fn #'proj/todo-uncompleted}
   {:projection/event-kind :todo/deleted
    :projection/fn #'proj/todo-deleted}])
