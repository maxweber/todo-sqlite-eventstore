(ns core.system-test
  (:require [clojure.test :refer [deftest is]]
            [core.system :as system]
            [core.transcript :as transcript]))

(deftest routes-the-root-redirect
  (let [entries (system/next-entries
                  [[:ring/request {:request-method :get
                                   :uri "/"}]])]
    (is (= {:status 302
            :headers {"Location" "/ui/todos"}
            :body ""}
           (transcript/latest-value entries :ring/response)))))

(deftest routes-the-health-check
  (let [entries (system/next-entries
                  [[:ring/request {:request-method :get
                                   :uri "/health"}]])]
    (is (= {:status 200 :body "ok"}
           (transcript/latest-value entries :ring/response)))))

(deftest unmatched-route-yields-no-entries
  (is (= [] (system/next-entries
              [[:ring/request {:request-method :get
                               :uri "/only-the-shell-knows-this"}]]))
      "an empty result lets the shell fall through to its own dispatchers"))

(deftest completed-ring-transcript-yields-no-entries
  (is (= [] (system/next-entries
              [[:ring/request {:request-method :get
                               :uri "/health"}]
               [:ring/response {:status 200 :body "ok"}]]))))

(deftest dispatches-command-transcripts
  (let [entries (system/next-entries
                  [[:command/request {:command/kind :command/add-todo
                                      :command/data {:text "   "}}]])]
    (is (= {:success? false
            :error "Text cannot be empty"}
           (transcript/latest-value entries :command/result))
        "command transcripts still reach the todo cores")))
