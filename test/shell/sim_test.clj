(ns shell.sim-test
  "Simulation tests: run the real shell loop against a simulated world.

   The SQLite read model is a real in-memory SQLite database built from
   the projection register, so the cores are exercised against the same
   SQL the production shell runs. Faults are injected by wrapping the
   tool implementation."
  (:require [shell.runner :as runner]
            [shell.tools :as tools]
            [core.todo :as todo-core]
            [core.transcript :as transcript]
            [core.projections.todo :as proj]
            [clojure.test :refer [deftest is testing]]
            [honey.sql :as sql]
            [next.jdbc :as jdbc]))

(def stream-id #uuid "00000000-0000-0000-0000-000000000000")

(defn in-memory-world
  "A world with a real in-memory SQLite todos table, seeded from event
   data via the production projection functions."
  [events]
  (let [connection (jdbc/get-connection
                     (jdbc/get-datasource "jdbc:sqlite::memory:"))]
    (doseq [statement (proj/create-todos)]
      (jdbc/execute! connection (sql/format statement)))
    (doseq [event events
            statement ((case (:event/kind event)
                         :todo/created proj/todo-created
                         :todo/completed proj/todo-completed
                         :todo/uncompleted proj/todo-uncompleted
                         :todo/deleted proj/todo-deleted)
                       event)]
      (jdbc/execute! connection (sql/format statement)))
    {:db/ds connection}))

(defn initial-transcript
  [command]
  [[:stream/id stream-id]
   [:command/request command]
   [:clock/now #inst "2026-07-04T12:00:00.000-00:00"]])

(defn run!!
  [w command]
  (runner/run-transcript!
    (initial-transcript command)
    todo-core/next-entries
    #(tools/perform-tool-call! w %)))

(deftest add-todo-against-simulated-world
  (let [w (in-memory-world [{:event/kind :todo/created
                             :event/data {:id (random-uuid)
                                          :text "Existing todo"}}])
        result (transcript/latest-value
                 (run!! w {:command/kind :command/add-todo
                           :command/data {:text "Buy milk"}})
                 :command/result)]
    (is (true? (:success? result)))
    (is (uuid? (:aggregate-id result))
        "the id comes from the :random/uuid tool, recorded in the transcript")))

(deftest add-todo-hits-max-todos-in-simulated-world
  (let [w (in-memory-world
            (for [n (range todo-core/max-todos)]
              {:event/kind :todo/created
               :event/data {:id (random-uuid)
                            :text (str "Todo " n)}}))
        result (transcript/latest-value
                 (run!! w {:command/kind :command/add-todo
                           :command/data {:text "One too many"}})
                 :command/result)]
    (is (false? (:success? result)))
    (is (= "Maximum of 100 todos reached" (:error result)))))

(deftest toggle-todo-round-trip-in-simulated-world
  (let [id (random-uuid)
        w (in-memory-world [{:event/kind :todo/created
                             :event/data {:id id
                                          :text "Buy milk"}}])
        result (transcript/latest-value
                 (run!! w {:command/kind :command/toggle-todo
                           :command/data {:id id}})
                 :command/result)]
    (is (true? (:success? result)))
    (is (= :todo/completed (:event/kind (first (:events result)))))))

(deftest injected-tool-fault-aborts-the-transcript
  (testing "a throwing tool aborts; the transcript travels in the ex-data"
    (let [thrown (try
                   (runner/run-transcript!
                     (initial-transcript
                       {:command/kind :command/add-todo
                        :command/data {:text "Buy milk"}})
                     todo-core/next-entries
                     (fn [_call]
                       (throw (ex-info "simulated database outage" {}))))
                   nil
                   (catch Exception e e))]
      (is (some? thrown))
      (is (= "Tool call failed" (ex-message thrown)))
      (is (= :todo/count (get-in (ex-data thrown) [:tool/call :tool/id])))
      (is (= [:stream/id :command/request :clock/now
              :core/state :tool/call]
             (mapv first (:transcript (ex-data thrown))))
          "the decision history up to the failing call is attached")
      (is (= "simulated database outage"
             (ex-message (ex-cause thrown)))))))

(deftest transcript-records-the-full-decision-history
  (let [w (in-memory-world [])
        transcript (run!! w {:command/kind :command/add-todo
                             :command/data {:text "Buy milk"}})]
    (is (= [:stream/id :command/request :clock/now
            :core/state :tool/call :tool/result
            :core/state :tool/call :tool/result :command/result]
           (mapv first transcript))
        "count guard, then the recorded id request, then the decision")))
