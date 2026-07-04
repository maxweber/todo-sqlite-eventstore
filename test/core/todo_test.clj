(ns core.todo-test
  (:require [core.todo :as todo-core]
            [core.transcript :as transcript]
            [core.uuid :as uuid]
            [clojure.test :refer [deftest is testing]]))

(def stream-id #uuid "00000000-0000-0000-0000-000000000000")
(def fixed-todo-id #uuid "22222222-2222-2222-2222-222222222222")
(def fixed-now #inst "2026-07-04T12:00:00.000-00:00")

(def new-todo-id
  "The id add-todo derives deterministically from the stream id."
  (uuid/v5 stream-id "todo-id"))

(defn initial-transcript
  [command]
  [[:stream/id stream-id]
   [:command/request command]
   [:clock/now fixed-now]])

(defn run-with-tool-results
  "Run next-entries against scripted tool results until the command
   completes. `results` maps tool-id to the value the simulated shell
   answers with. Returns the complete transcript."
  [command results]
  (loop [transcript (initial-transcript command)]
    (let [new-entries (todo-core/next-entries transcript)
          transcript* (into transcript new-entries)]
      (if-let [call (transcript/tool-call new-entries)]
        (recur (conj transcript*
                     [:tool/result {:tool/id (:tool/id call)
                                    :value (get results (:tool/id call))}]))
        transcript*))))

(defn command-result
  [transcript]
  (transcript/latest-value transcript :command/result))

(deftest add-todo-happy-path
  (let [transcript (run-with-tool-results
                     {:command/kind :command/add-todo
                      :command/data {:text "  Buy milk  "}}
                     {:todo/count [{:n 5}]})
        result (command-result transcript)]
    (is (true? (:success? result)))
    (is (= [{:event/id (uuid/v5 stream-id "event-0")
             :event/kind :todo/created
             :event/data {:id new-todo-id
                          :text "Buy milk"}
             :event/timestamp fixed-now
             :event/version 1}]
           (:events result))
        "text is trimmed; id, event id, and time derive from the transcript")
    (is (= new-todo-id (:aggregate-id result)))))

(deftest add-todo-rejects-blank-text
  (let [result (command-result
                 (run-with-tool-results
                   {:command/kind :command/add-todo
                    :command/data {:text "   "}}
                   {}))]
    (is (false? (:success? result)))
    (is (= "Text cannot be empty" (:error result)))))

(deftest add-todo-enforces-max-todos
  (let [result (command-result
                 (run-with-tool-results
                   {:command/kind :command/add-todo
                    :command/data {:text "One too many"}}
                   {:todo/count [{:n todo-core/max-todos}]}))]
    (is (false? (:success? result)))
    (is (= "Maximum of 100 todos reached" (:error result)))))

(deftest add-todo-handles-tool-anomaly
  (let [result (command-result
                 (run-with-tool-results
                   {:command/kind :command/add-todo
                    :command/data {:text "Buy milk"}}
                   {:todo/count {:cognitect.anomalies/category
                                 :cognitect.anomalies/fault
                                 :cognitect.anomalies/message
                                 "database is locked"}}))]
    (is (false? (:success? result)))
    (is (= "Could not read the todo count" (:error result)))))

(deftest toggle-todo-completes-an-open-todo
  (let [result (command-result
                 (run-with-tool-results
                   {:command/kind :command/toggle-todo
                    :command/data {:id fixed-todo-id}}
                   {:todo/find [{:id (str fixed-todo-id)
                                 :text "Buy milk"
                                 :completed 0}]}))]
    (is (true? (:success? result)))
    (is (= :todo/completed (:event/kind (first (:events result)))))))

(deftest toggle-todo-uncompletes-a-done-todo
  (let [result (command-result
                 (run-with-tool-results
                   {:command/kind :command/toggle-todo
                    :command/data {:id fixed-todo-id}}
                   {:todo/find [{:id (str fixed-todo-id)
                                 :text "Buy milk"
                                 :completed 1}]}))]
    (is (true? (:success? result)))
    (is (= :todo/uncompleted (:event/kind (first (:events result)))))))

(deftest toggle-todo-not-found
  (let [result (command-result
                 (run-with-tool-results
                   {:command/kind :command/toggle-todo
                    :command/data {:id fixed-todo-id}}
                   {:todo/find []}))]
    (is (false? (:success? result)))
    (is (= "Todo not found" (:error result)))))

(deftest delete-todo-emits-deleted-event
  (let [result (command-result
                 (run-with-tool-results
                   {:command/kind :command/delete-todo
                    :command/data {:id fixed-todo-id}}
                   {:todo/find [{:id (str fixed-todo-id)
                                 :text "Buy milk"
                                 :completed 0}]}))]
    (is (true? (:success? result)))
    (is (= [{:event/id (uuid/v5 stream-id "event-0")
             :event/kind :todo/deleted
             :event/data {:id fixed-todo-id}
             :event/timestamp fixed-now
             :event/version 1}]
           (:events result)))))

(deftest next-entries-is-deterministic
  (testing "the same transcript always yields the same entries"
    (let [transcript (initial-transcript
                       {:command/kind :command/add-todo
                        :command/data {:text "Buy milk"}})]
      (is (= (todo-core/next-entries transcript)
             (todo-core/next-entries transcript))))))

(deftest completed-transcript-yields-no-entries
  (let [transcript (run-with-tool-results
                     {:command/kind :command/add-todo
                      :command/data {:text "Buy milk"}}
                     {:todo/count [{:n 0}]})]
    (is (= [] (todo-core/next-entries transcript)))))
