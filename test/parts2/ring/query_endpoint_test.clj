(ns parts2.ring.query-endpoint-test
  (:require [clojure.test :refer [deftest is]]
            [core.system :as system]
            [core.transcript :as transcript]
            [parts2.ring.transit :as transit]))

(def todo-id #uuid "22222222-2222-2222-2222-222222222222")

(defn initial-transcript
  [params]
  [[:stream/id #uuid "00000000-0000-0000-0000-000000000000"]
   [:ring/request {:request-method :post
                   :uri "/query"}]
   [:clock/now #inst "2026-07-04T12:00:00.000-00:00"]
   [:random/uuid #uuid "11111111-1111-1111-1111-111111111111"]
   [:ring/body (transit/transit-generate-string params)]])

(defn run-with-tool-results
  [params results]
  (loop [transcript* (initial-transcript params)]
    (let [new-entries (system/next-entries transcript*)
          transcript** (into transcript* new-entries)]
      (cond
        (empty? new-entries)
        transcript**

        (transcript/tool-call new-entries)
        (let [call (transcript/tool-call new-entries)]
          (recur (conj transcript**
                       [:tool/result {:tool/id (:tool/id call)
                                      :value (get results (:tool/id call))}])))

        :else
        (recur transcript**)))))

(defn response-params
  [transcript*]
  (let [response (transcript/latest-value transcript* :ring/response)]
    (assoc (transit/transit-read-string (:body response))
           :ring/status (:status response))))

(deftest query-todos-round-trip
  (let [params (response-params
                 (run-with-tool-results
                   {:query/kind :query/todos}
                   {:todos/all [{:id (str todo-id)
                                 :text "Buy milk"
                                 :completed 1}]}))]
    (is (= {:ring/status 200
            :success? true
            :result {:todos [{:id todo-id
                              :text "Buy milk"
                              :completed true}]}}
           params))))

(deftest unknown-query-kind
  (let [params (response-params
                 (run-with-tool-results {:query/kind :query/unknown} {}))]
    (is (= 200 (:ring/status params)))
    (is (false? (:success? params)))
    (is (= :unkown-query-type (:error params)))))

(deftest unparsable-body-yields-400
  (let [transcript* (conj (vec (butlast (initial-transcript {})))
                          [:ring/body "{not-transit"])
        transcript* (loop [t transcript*]
                      (let [entries (system/next-entries t)]
                        (if (seq entries)
                          (recur (into t entries))
                          t)))
        response (transcript/latest-value transcript* :ring/response)]
    (is (= 400 (:status response)))
    (is (= :unparsable-transit-json
           (:error (transit/transit-read-string (:body response)))))))

(deftest query-tool-fault-yields-query-fn-failed
  (let [params (response-params
                 (run-with-tool-results
                   {:query/kind :query/todos}
                   {:todos/all {:cognitect.anomalies/category
                                :cognitect.anomalies/fault}}))]
    (is (false? (:success? params)))
    (is (= :query-fn-failed (:error params)))))
