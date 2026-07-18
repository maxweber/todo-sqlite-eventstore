(ns app.test-runner
  (:require [app.flow-test]
            [clojure.test :as test]))

(defn -main
  [& _]
  (let [{:keys [fail error]} (test/run-tests 'app.flow-test)]
    (when (pos? (+ fail error))
      (System/exit 1))))
