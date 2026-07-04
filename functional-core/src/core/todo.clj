(ns core.todo
  "Pure decision cores for todo commands.

   Each core consumes an immutable transcript and returns only the next
   entries to append. Cores never touch SQLite, the EventStore, the clock,
   or randomness. All non-determinism (time, UUIDs, tool results) enters
   through the transcript, which is what makes simulation testing and
   replay possible.

   The imperative shell executes `:tool/call` entries and appends matching
   `:tool/result` entries. Tool failures arrive as anomaly values inside
   the `:tool/result`, never as exceptions, so the core decides how a
   command fails."
  (:require [core.transcript :as transcript]
            [clojure.string :as str]))

(def max-todos 100)

(defn anomaly?
  [value]
  (boolean (:cognitect.anomalies/category value)))

(defn fail
  [error]
  [[:command/result {:success? false
                     :error error}]])

(defn succeed
  [event-specs aggregate-id]
  [[:command/result {:success? true
                     :events event-specs
                     :aggregate-id aggregate-id}]])

(defn command-data
  [transcript]
  (:command/data (transcript/latest-value transcript :command/request)))

(defn find-todo-call
  [id]
  [:tool/call {:tool/id :todo/find
               :tool/name :sql/query
               :sql ["SELECT id, text, completed FROM todos WHERE id = ?"
                     (str id)]}])

(defn found-todo
  [transcript]
  (let [value (:value (transcript/tool-result transcript :todo/find))]
    (if (anomaly? value)
      value
      (first value))))

(defn add-todo-start
  [transcript]
  (let [text (:text (command-data transcript))]
    (cond
      (or (nil? text) (str/blank? text))
      (fail "Text cannot be empty")

      (> (count text) 500)
      (fail "Text cannot exceed 500 characters")

      :else
      [[:core/state :todo-add/count-requested]
       [:tool/call {:tool/id :todo/count
                    :tool/name :sql/query
                    :sql ["SELECT COUNT(*) AS n FROM todos"]}]])))

(defn add-todo-after-count
  [transcript]
  (let [value (:value (transcript/tool-result transcript :todo/count))]
    (cond
      (anomaly? value)
      (fail "Could not read the todo count")

      (>= (:n (first value)) max-todos)
      (fail (str "Maximum of " max-todos " todos reached"))

      :else
      [[:core/state :todo-add/id-requested]
       [:tool/call {:tool/id :todo/new-id
                    :tool/name :random/uuids
                    :count 1}]])))

(defn add-todo-after-id
  [transcript]
  (let [value (:value (transcript/tool-result transcript :todo/new-id))]
    (if (anomaly? value)
      (fail "Could not generate the todo id")
      (let [id (first value)
            text (str/trim (:text (command-data transcript)))]
        (succeed [{:event/kind :todo/created
                   :event/data {:id id
                                :text text}}]
                 id)))))

(defn add-todo-next-entries
  [transcript]
  (case (transcript/latest-value transcript :core/state)
    nil
    (add-todo-start transcript)

    :todo-add/count-requested
    (add-todo-after-count transcript)

    :todo-add/id-requested
    (add-todo-after-id transcript)))

(defn toggle-todo-after-find
  [transcript]
  (let [todo (found-todo transcript)
        id (:id (command-data transcript))]
    (cond
      (anomaly? todo)
      (fail "Could not read the todo")

      (nil? todo)
      (fail "Todo not found")

      (= 1 (:completed todo))
      (succeed [{:event/kind :todo/uncompleted
                 :event/data {:id id}}]
               id)

      :else
      (succeed [{:event/kind :todo/completed
                 :event/data {:id id}}]
               id))))

(defn toggle-todo-next-entries
  [transcript]
  (case (transcript/latest-value transcript :core/state)
    nil
    [[:core/state :todo-toggle/find-requested]
     (find-todo-call (:id (command-data transcript)))]

    :todo-toggle/find-requested
    (toggle-todo-after-find transcript)))

(defn delete-todo-after-find
  [transcript]
  (let [todo (found-todo transcript)
        id (:id (command-data transcript))]
    (cond
      (anomaly? todo)
      (fail "Could not read the todo")

      (nil? todo)
      (fail "Todo not found")

      :else
      (succeed [{:event/kind :todo/deleted
                 :event/data {:id id}}]
               id))))

(defn delete-todo-next-entries
  [transcript]
  (case (transcript/latest-value transcript :core/state)
    nil
    [[:core/state :todo-delete/find-requested]
     (find-todo-call (:id (command-data transcript)))]

    :todo-delete/find-requested
    (delete-todo-after-find transcript)))

(defn next-entries
  "Return the next transcript entries to append for any todo command.

   Dispatches on the `:command/kind` of the latest `:command/request`.
   A transcript with a `:command/result` is complete."
  [transcript]
  (if (transcript/latest-value transcript :command/result)
    []
    (let [kind (:command/kind (transcript/latest-value transcript
                                                       :command/request))]
      (case kind
        :command/add-todo (add-todo-next-entries transcript)
        :command/toggle-todo (toggle-todo-next-entries transcript)
        :command/delete-todo (delete-todo-next-entries transcript)
        (throw (ex-info "Unknown command kind"
                        {:command/kind kind}))))))

(defn todo-row-data
  [row]
  {:id (parse-uuid (:id row))
   :text (:text row)
   :completed (= 1 (:completed row))})

(defn query-todos-next-entries
  [transcript]
  (if-let [result (transcript/tool-result transcript :todos/all)]
    (let [value (:value result)]
      (if (anomaly? value)
        (throw (ex-info "Could not read todos"
                        {:tool/result result}))
        [[:query/result {:todos (mapv todo-row-data value)}]]))
    [[:tool/call {:tool/id :todos/all
                  :tool/name :sql/query
                  :sql ["SELECT id, text, completed FROM todos"]}]]))

(def register
  [{:query/kind :query/todos
    :query/next-entries #'query-todos-next-entries}
   {:command/kind :command/add-todo
    :command/next-entries #'add-todo-next-entries}
   {:command/kind :command/toggle-todo
    :command/next-entries #'toggle-todo-next-entries}
   {:command/kind :command/delete-todo
    :command/next-entries #'delete-todo-next-entries}])
