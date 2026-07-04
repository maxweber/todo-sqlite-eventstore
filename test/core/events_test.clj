(ns core.events-test
  (:require [clojure.test :refer [deftest is]]
            [core.events :as events]))

(deftest stamped-events-are-a-pure-function-of-recorded-values
  (let [specs [{:event/kind :todo/created
                :event/data {:text "a"}}
               {:event/kind :todo/completed
                :event/data {:text "b"}}]
        ids [#uuid "11111111-1111-1111-1111-111111111111"
             #uuid "22222222-2222-2222-2222-222222222222"]
        now #inst "2026-07-04T12:00:00.000-00:00"
        stamped (events/stamped-events specs ids now)]
    (is (= stamped (events/stamped-events specs ids now))
        "replay reuses the recorded ids and time, so events are identical")
    (is (= ids (mapv :event/id stamped)))
    (is (= [now now] (mapv :event/timestamp stamped)))
    (is (= [1 1] (mapv :event/version stamped)))))
