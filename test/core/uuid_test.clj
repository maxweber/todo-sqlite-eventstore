(ns core.uuid-test
  (:require [clojure.test :refer [deftest is]]
            [core.events :as events]
            [core.uuid :as uuid]))

(deftest matches-the-rfc-4122-reference
  (is (= #uuid "886313e1-3b8a-5372-9b90-0c9aee199e5d"
         (uuid/v5 #uuid "6ba7b810-9dad-11d1-80b4-00c04fd430c8"
                  "python.org"))
      "the well-known uuid5(NAMESPACE_DNS, \"python.org\") vector"))

(deftest v5-is-deterministic-and-name-sensitive
  (let [namespace-uuid (random-uuid)]
    (is (= (uuid/v5 namespace-uuid "event-0")
           (uuid/v5 namespace-uuid "event-0")))
    (is (not= (uuid/v5 namespace-uuid "event-0")
              (uuid/v5 namespace-uuid "event-1")))))

(deftest decided-events-are-a-pure-function-of-the-transcript
  (let [stream-id #uuid "00000000-0000-0000-0000-000000000000"
        now #inst "2026-07-04T12:00:00.000-00:00"
        transcript [[:stream/id stream-id]
                    [:clock/now now]]
        specs [{:event/kind :todo/created
                :event/data {:text "a"}}
               {:event/kind :todo/completed
                :event/data {:text "b"}}]
        stamped (events/decided-events transcript specs)]
    (is (= stamped (events/decided-events transcript specs))
        "replay yields byte-identical events")
    (is (= [(uuid/v5 stream-id "event-0")
            (uuid/v5 stream-id "event-1")]
           (mapv :event/id stamped)))
    (is (= [now now] (mapv :event/timestamp stamped)))
    (is (= [1 1] (mapv :event/version stamped)))))
