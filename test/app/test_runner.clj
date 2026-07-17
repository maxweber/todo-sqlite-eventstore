(ns app.test-runner
  (:require [app.workflow-test]
            [clojure.test :as test]))

(defn -main
  [& _]
  (let [{:keys [fail error]} (test/run-tests 'app.workflow-test)]
    (when (pos? (+ fail error))
      (System/exit 1))))
