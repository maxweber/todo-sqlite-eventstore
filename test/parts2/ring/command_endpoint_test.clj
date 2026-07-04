(ns parts2.ring.command-endpoint-test
  (:require [clojure.test :refer [deftest is]]
            [core.system :as system]
            [core.transcript :as transcript]
            [parts2.ring.transit :as transit]))

(def fixed-now #inst "2026-07-04T12:00:00.000-00:00")
(def new-todo-id #uuid "11111111-1111-1111-1111-111111111111")
(def event-id #uuid "33333333-3333-3333-3333-333333333333")

(defn initial-transcript
  [params]
  [[:stream/id #uuid "00000000-0000-0000-0000-000000000000"]
   [:ring/request {:request-method :post
                   :uri "/command"}]
   [:clock/now fixed-now]
   [:ring/body (transit/transit-generate-string params)]])

(defn run-with-tools
  "Runs the full loop; `tools` maps tool-id to the scripted result value.
   Returns {:transcript ... :tool-calls [...]}."
  [params tools]
  (loop [transcript* (initial-transcript params)
         tool-calls []]
    (let [new-entries (system/next-entries transcript*)
          transcript** (into transcript* new-entries)]
      (cond
        (empty? new-entries)
        {:transcript transcript**
         :tool-calls tool-calls}

        (transcript/tool-call new-entries)
        (let [call (transcript/tool-call new-entries)]
          (recur (conj transcript**
                       [:tool/result {:tool/id (:tool/id call)
                                      :value (get tools (:tool/id call))}])
                 (conj tool-calls call)))

        :else
        (recur transcript** tool-calls)))))

(defn response-params
  [transcript*]
  (transit/transit-read-string
    (:body (transcript/latest-value transcript* :ring/response))))

(deftest add-todo-round-trip
  (let [{:keys [transcript tool-calls]}
        (run-with-tools {:command/kind :command/add-todo
                         :command/data {:text "  Buy milk  "}}
                        {:todo/count [{:n 5}]
                         :todo/new-id [new-todo-id]
                         :command/event-ids [event-id]
                         :command/append {:events/appended 1}})
        append-call (some #(when (= :event-store/append (:tool/name %)) %)
                          tool-calls)]
    (is (= {:success? true
            :aggregate-id new-todo-id}
           (response-params transcript)))
    (is (= [{:event/id event-id
             :event/kind :todo/created
             :event/data {:id new-todo-id
                          :text "Buy milk"}
             :event/timestamp fixed-now
             :event/version 1}]
           (:events append-call))
        "the append call carries events stamped with recorded ids and time")))

(deftest command-error-skips-the-append
  (let [{:keys [transcript tool-calls]}
        (run-with-tools {:command/kind :command/add-todo
                         :command/data {:text "   "}}
                        {})]
    (is (= {:success? false
            :error "Text cannot be empty"}
           (response-params transcript)))
    (is (empty? (filter #(= :event-store/append (:tool/name %))
                        tool-calls))
        "no events are appended when the command fails")))

(deftest unknown-command-kind
  (let [{:keys [transcript]}
        (run-with-tools {:command/kind :command/unknown} {})]
    (is (= :unkown-command-type
           (:error (response-params transcript))))))

(deftest failed-append-yields-append-failed
  (let [{:keys [transcript]}
        (run-with-tools {:command/kind :command/add-todo
                         :command/data {:text "Buy milk"}}
                        {:todo/count [{:n 0}]
                         :todo/new-id [new-todo-id]
                         :command/event-ids [event-id]
                         :command/append {:cognitect.anomalies/category
                                          :cognitect.anomalies/fault}})]
    (is (= {:success? false
            :error :append-failed}
           (response-params transcript)))))
