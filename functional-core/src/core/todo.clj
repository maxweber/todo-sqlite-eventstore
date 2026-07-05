(ns core.todo
  "Pure decision cores for todo commands.

   Each core consumes an immutable transcript and returns only the next
   entries to append. Cores never touch SQLite, the EventStore, the clock,
   or randomness. All non-determinism (time, UUIDs, tool results) enters
   through the transcript, which is what makes simulation testing and
   replay possible.

   The imperative shell executes `:tool/call` entries and appends matching
   `:tool/result` entries. A tool exception ABORTS the transcript in the
   runner; none of the tools used here documents failures as data, so
   these cores contain no anomaly branches (see the decision record on
   `shell.runner/run-transcript!`)."
  (:require [core.transcript :as transcript]
            [clojure.string :as str]))

(def max-todos 100)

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

(defn found-todo
  [transcript]
  (first (:value (transcript/tool-result transcript :todo/find))))

(defn continue
  "Dispatches to the decision function named by the latest `:core/state`
   entry, or to `start` for a fresh transcript.

   DECISION (2026-07-05): a `:core/state` entry holds the fully
   qualified SYMBOL of the next decision function (emitted with
   syntax-quote, e.g. `[:core/state `add-todo-after-count]`) and is
   dispatched via `resolve`. No state keyword vocabulary, no case
   mapping, and deliberately no registry/allowlist around `resolve`:

   - Transcripts are trusted input. They are produced by this
     deterministic functional core and never cross a trust boundary,
     so a transcript cannot name a function the core did not emit.

   - Transcripts are NOT durable and always finish under the same app
     version that started them. Renaming or moving these functions is
     therefore a safe refactoring - there are no in-flight-transcript
     compatibility rules to honor. Should durable transcripts ever be
     introduced, this decision must be revisited (function names would
     become a never-rename vocabulary)."
  [transcript start]
  (if-let [state (transcript/latest-value transcript :core/state)]
    ((resolve state) transcript)
    (start transcript)))

(defn add-todo-after-id
  [transcript]
  (let [id (:value (transcript/tool-result transcript :todo/new-id))
        text (str/trim (:text (command-data transcript)))]
    (succeed [{:event/kind :todo/created
               :event/data {:id id
                            :text text}}]
             id)))

(defn add-todo-after-count
  [transcript]
  (let [value (:value (transcript/tool-result transcript :todo/count))]
    (if (>= (:n (first value)) max-todos)
      (fail (str "Maximum of " max-todos " todos reached"))
      [[:core/state `add-todo-after-id]
       [:tool/call {:tool/id :todo/new-id
                    :tool/name :random/uuid}]])))

(defn add-todo-start
  [transcript]
  (let [text (:text (command-data transcript))]
    (cond
      (or (nil? text) (str/blank? text))
      (fail "Text cannot be empty")

      (> (count text) 500)
      (fail "Text cannot exceed 500 characters")

      :else
      [[:core/state `add-todo-after-count]
       [:tool/call {:tool/id :todo/count
                    :tool/name :sql/query
                    :sql ["SELECT COUNT(*) AS n FROM todos"]}]])))

(defn add-todo-next-entries
  [transcript]
  (continue transcript add-todo-start))

(defn find-todo-entries
  [transcript after-find]
  [[:core/state after-find]
   [:tool/call {:tool/id :todo/find
                :tool/name :sql/query
                :sql ["SELECT id, text, completed FROM todos WHERE id = ?"
                      (str (:id (command-data transcript)))]}]])

(defn toggle-todo-after-find
  [transcript]
  (let [todo (found-todo transcript)
        id (:id (command-data transcript))]
    (cond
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
  (continue transcript
            #(find-todo-entries % `toggle-todo-after-find)))

(defn delete-todo-after-find
  [transcript]
  (let [todo (found-todo transcript)
        id (:id (command-data transcript))]
    (if (nil? todo)
      (fail "Todo not found")
      (succeed [{:event/kind :todo/deleted
                 :event/data {:id id}}]
               id))))

(defn delete-todo-next-entries
  [transcript]
  (continue transcript
            #(find-todo-entries % `delete-todo-after-find)))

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
    [[:query/result {:todos (mapv todo-row-data (:value result))}]]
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
