(ns app.flow-test
  (:require [app.commands.todo :as commands]
            [app.db :as db]
            [app.effects :as effects]
            [app.event-processor :as event-processor]
            [app.event-store :as event-store]
            [app.flow :as flow]
            [app.todo :as todo]
            [clojure.test :refer [deftest is testing]]
            [next.jdbc :as jdbc]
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

(defn engine-finish
  [w]
  [:result (inc (:doubled w))])

(defn engine-start
  [_w]
  [:doubled (list :test/double 3)
   #'engine-finish])

(deftest flow-binds-effect-results-and-invokes-continuations
  (is (= {:doubled 6 :result 7}
         (flow/run! {:test/double (fn [[_ n]] (* 2 n))}
                    {}
                    #'engine-start))))

(defn malformed-start
  [_w]
  [:result])

(deftest flow-rejects-malformed-instructions
  (is (thrown-with-msg? clojure.lang.ExceptionInfo #"missing a value"
                        (flow/run! {} {} #'malformed-start))))

(defn projection-effect
  [_w]
  [:rows (list :projection/query {:select [:id] :from [:todos]})])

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
             (:rows (effects/run! w #'projection-effect))))
      (is (= [:catch-up :query] @calls)))))

(def append-events [{:event/kind :todo/created}])

(defn append-effect
  [_w]
  [:commit (list :event-store/append {:events append-events})])

(deftest event-store-append-catches-up-after-writing
  (let [calls (atom [])
        w {:system/get-register (constantly [:register])}]
    (with-redefs [db/get-ds (constantly ::ds)
                  event-store/append-events!
                  (fn [appended]
                    (is (= append-events appended))
                    (swap! calls conj :append)
                    {:commit/number 1})
                  event-processor/catch-up!
                  (fn [ds register]
                    (is (= [::ds [:register]] [ds register]))
                    (swap! calls conj :catch-up))]
      (is (= {:commit/number 1}
             (:commit (effects/run! w #'append-effect))))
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

(deftest query-todos-flow
  (let [rows [{:id (str todo-id) :text "Write tests" :completed 0}]
        w (flow/run! (fake-registry {:todos rows})
                     {:query {:query/kind :query/todos}}
                     #'todo/query-todos-start)]
    (is (= {:todos [{:id todo-id
                     :text "Write tests"
                     :completed false}]}
           (:query/result w)))))

(deftest add-todo-flow
  (let [appended (atom [])
        w (flow/run! (fake-registry {:appended appended})
                     {:command {:command/kind :command/add-todo
                                :command/data {:text "  Write tests  "}}}
                     #'commands/add-todo-start)]
    (is (= {:success? true :aggregate-id todo-id}
           (:command/result w)))
    (is (= [{:event/kind :todo/created
             :event/data {:id todo-id :text "Write tests"}
             :event/version 1}]
           @appended))))

(deftest invalid-command-does-not-write
  (let [appended (atom [])
        w (flow/run! (fake-registry {:appended appended})
                     {:command {:command/kind :command/add-todo
                                :command/data {:text " "}}}
                     #'commands/add-todo-start)]
    (is (= {:success? false :error "Text cannot be empty"}
           (:command/result w)))
    (is (empty? @appended))))

(deftest toggle-todo-flow
  (let [appended (atom [])
        w (flow/run! (fake-registry {:todo {:id (str todo-id)
                                            :text "Write tests"
                                            :completed 0}
                                     :appended appended})
                     {:command {:command/kind :command/toggle-todo
                                :command/data {:id todo-id}}}
                     #'commands/toggle-todo-start)]
    (is (= {:success? true :aggregate-id todo-id}
           (:command/result w)))
    (is (= :todo/completed (:event/kind (first @appended))))))

(deftest missing-todo-does-not-write
  (testing "delete reports a domain error after the query"
    (let [appended (atom [])
          w (flow/run! (fake-registry {:todo nil :appended appended})
                       {:command {:command/kind :command/delete-todo
                                  :command/data {:id todo-id}}}
                       #'commands/delete-todo-start)]
      (is (= {:success? false :error "Todo not found"}
             (:command/result w)))
      (is (empty? @appended)))))
