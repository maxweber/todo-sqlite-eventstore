(ns core.projections-test
  (:require [clojure.test :refer [deftest is]]
            [core.projections.todo :as proj]))

(def todo-id #uuid "22222222-2222-2222-2222-222222222222")

(deftest todo-created-projects-an-insert
  (is (= [{:insert-into :todos
           :values [{:id (str todo-id)
                     :text "Buy milk"
                     :completed 0}]}]
         (proj/todo-created {:event/kind :todo/created
                             :event/data {:id todo-id
                                          :text "Buy milk"}}))))

(deftest toggle-projections-flip-completed
  (is (= [{:update :todos
           :set {:completed 1}
           :where [:= :id (str todo-id)]}]
         (proj/todo-completed {:event/data {:id todo-id}})))
  (is (= [{:update :todos
           :set {:completed 0}
           :where [:= :id (str todo-id)]}]
         (proj/todo-uncompleted {:event/data {:id todo-id}}))))

(deftest todo-deleted-projects-a-delete
  (is (= [{:delete-from :todos
           :where [:= :id (str todo-id)]}]
         (proj/todo-deleted {:event/data {:id todo-id}}))))
