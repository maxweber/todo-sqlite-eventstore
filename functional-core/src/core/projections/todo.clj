(ns core.projections.todo
  "Projections for todo events - transform events to honeysql statement
   data. Pure event -> data transforms; the shell's catch-up machinery
   formats and executes the statements against SQLite.")

(defn create-todos
  []
  [{:create-table [:todos :if-not-exists]
    :with-columns [[:id :text [:primary-key]]
                   [:text :text [:not nil]]
                   [:completed :integer [:not nil] [:default 0]]]}])

(defn todo-created
  [event]
  (let [{:keys [id text]} (:event/data event)]
    [{:insert-into :todos
      :values [{:id (str id) :text text :completed 0}]}]))

(defn todo-completed
  [event]
  (let [{:keys [id]} (:event/data event)]
    [{:update :todos
      :set {:completed 1}
      :where [:= :id (str id)]}]))

(defn todo-uncompleted
  [event]
  (let [{:keys [id]} (:event/data event)]
    [{:update :todos
      :set {:completed 0}
      :where [:= :id (str id)]}]))

(defn todo-deleted
  [event]
  (let [{:keys [id]} (:event/data event)]
    [{:delete-from :todos
      :where [:= :id (str id)]}]))

(def register
  [{:projection/create #'create-todos}
   {:projection/event-kind :todo/created
    :projection/fn #'todo-created}
   {:projection/event-kind :todo/completed
    :projection/fn #'todo-completed}
   {:projection/event-kind :todo/uncompleted
    :projection/fn #'todo-uncompleted}
   {:projection/event-kind :todo/deleted
    :projection/fn #'todo-deleted}])
