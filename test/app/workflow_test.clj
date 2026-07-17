(ns app.workflow-test
  (:require [app.commands.todo :as commands]
            [app.db :as db]
            [app.event-processor :as event-processor]
            [app.event-store :as event-store]
            [app.todo :as todo]
            [app.workflow :as workflow]
            [clojure.test :refer [deftest is testing]]
            [next.jdbc :as jdbc]
            [replay.core :as core]
            [replay.shell :as shell]
            [simplemono.eventstore.protocols :as es]))

(def todo-id #uuid "4fbf67c7-1024-4c52-8825-fbd463924a0f")
(def event-id #uuid "c959bb6f-d4a7-4eca-a47a-27b84064f136")
(def timestamp #inst "2026-06-15T12:00:00.000-00:00")

(defn- fake-registry
  [{:keys [todos todo appended]}]
  {:projection/query (fn [[_ query]]
                       (if (:where query)
                         (if todo [todo] [])
                         todos))
   :id/new (fn [_] todo-id)
   :event-store/append (fn [[_ {:keys [events]}]]
                         (swap! appended into events)
                         {:commit/number 1})})

(defn- effect-kinds
  [history]
  (mapv (comp first :effect) history))

(deftest projection-query-catches-up-before-reading-sqlite
  (let [calls (atom [])
        w {:system/get-register (constantly [:register])}]
    (with-redefs [db/get-ds (constantly ::ds)
                  event-processor/catch-up!
                  (fn [ds register]
                    (is (= [::ds [:register]] [ds register]))
                    (swap! calls conj :catch-up))
                  jdbc/execute!
                  (fn [_ds _sql _opts]
                    (swap! calls conj :query)
                    [{:id "1"}])]
      (is (= [{:id "1"}]
             (workflow/run-workflow!
              w
              (fn [_]
                (core/effect! [:projection/query
                               {:select [:id] :from [:todos]}]))
              nil)))
      (is (= [:catch-up :query] @calls)))))

(deftest event-store-append-catches-up-after-writing
  (let [calls (atom [])
        events [{:event/kind :todo/created}]
        w {:system/get-register (constantly [:register])}]
    (with-redefs [db/get-ds (constantly ::ds)
                  event-store/append-events!
                  (fn [appended]
                    (is (= events appended))
                    (swap! calls conj :append)
                    {:commit/number 1})
                  event-processor/catch-up!
                  (fn [ds register]
                    (is (= [::ds [:register]] [ds register]))
                    (swap! calls conj :catch-up))]
      (is (= {:commit/number 1}
             (workflow/run-workflow!
              w
              (fn [_]
                (core/effect! [:event-store/append {:events events}]))
              nil)))
      (is (= [:append :catch-up] @calls)))))

(deftest event-store-adds-only-missing-event-metadata
  (let [stored (atom nil)
        existing {:event/id event-id
                  :event/timestamp timestamp
                  :event/kind :todo/created}
        missing {:event/kind :todo/deleted}]
    (with-redefs [event-store/store (delay ::store)
                  es/latest-commit-number (fn [_] nil)
                  es/try-append! (fn [store commit-number commit]
                                   (reset! stored {:store store
                                                   :commit-number commit-number
                                                   :commit commit})
                                   true)]
      (let [commit (event-store/append-events! [existing missing])
            [stored-existing stored-generated] (:commit/events commit)]
        (is (= 0 (:commit/number commit)))
        (is (= {:store ::store :commit-number 0 :commit (dissoc commit :commit/number)}
               @stored))
        (is (= existing stored-existing))
        (is (instance? java.util.UUID (:event/id stored-generated)))
        (is (instance? java.util.Date (:event/timestamp stored-generated)))))))

(deftest query-todos-is-a-replayable-workflow
  (let [rows [{:id (str todo-id) :text "Write tests" :completed 0}]
        todos [{:id todo-id :text "Write tests" :completed false}]
        {:keys [response history]}
        (shell/run! (fake-registry {:todos rows}) todo/query-todos
                    {:query/kind :query/todos})]
    (is (= {:todos todos} response))
    (is (= [:projection/query]
           (effect-kinds history)))
    (is (= {:done response}
           (core/step todo/query-todos {:query/kind :query/todos} history)))))

(deftest add-todo-records-values-needed-for-deterministic-replay
  (let [appended (atom [])
        command {:command/kind :command/add-todo
                 :command/data {:text "  Write tests  "}}
        {:keys [response history]}
        (shell/run! (fake-registry {:appended appended}) commands/add-todo command)]
    (is (= {:success? true :aggregate-id todo-id} response))
    (is (= [{:event/kind :todo/created
             :event/data {:id todo-id :text "Write tests"}
             :event/version 1}]
           @appended))
    (is (= [:id/new
            :event-store/append]
           (effect-kinds history)))
    (is (= {:done response}
           (core/step commands/add-todo command history)))))

(deftest invalid-command-does-not-write
  (let [appended (atom [])
        {:keys [response history]}
        (shell/run! (fake-registry {:appended appended})
                    commands/add-todo
                    {:command/kind :command/add-todo
                     :command/data {:text " "}})]
    (is (= {:success? false :error "Text cannot be empty"} response))
    (is (empty? @appended))
    (is (empty? history))))

(deftest toggle-todo-decides-from-the-recorded-read-model
  (let [appended (atom [])
        command {:command/kind :command/toggle-todo
                 :command/data {:id todo-id}}
        {:keys [response history]}
        (shell/run! (fake-registry {:todo {:id (str todo-id)
                                           :text "Write tests"
                                           :completed 0}
                                    :appended appended})
                    commands/toggle-todo
                    command)]
    (is (= {:success? true :aggregate-id todo-id} response))
    (is (= :todo/completed (:event/kind (first @appended))))
    (is (= [:projection/query
            :event-store/append]
           (effect-kinds history)))))

(deftest missing-todo-does-not-write
  (testing "delete reports a domain error after the recorded lookup"
    (let [appended (atom [])
          {:keys [response history]}
          (shell/run! (fake-registry {:todo nil :appended appended})
                      commands/delete-todo
                      {:command/kind :command/delete-todo
                       :command/data {:id todo-id}})]
      (is (= {:success? false :error "Todo not found"} response))
      (is (empty? @appended))
      (is (= [:projection/query]
             (effect-kinds history))))))
