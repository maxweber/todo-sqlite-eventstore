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

(deftest routes-the-ui-page
  (let [response (transcript/latest-value
                   (system/next-entries
                     [[:ring/request {:request-method :get
                                      :uri "/ui/todos"}]])
                   :ring/response)]
    (is (= 200 (:status response)))
    (is (= "text/html; charset=UTF-8"
           (get-in response [:headers "Content-Type"])))
    (is (.contains (:body response) "/js/ui.js")
        "the page loads the compiled frontend")))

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

(deftest rejects-transcripts-without-a-ring-request
  (is (thrown? clojure.lang.ExceptionInfo
               (system/next-entries
                 [[:command/request {:command/kind :command/add-todo
                                     :command/data {:text "   "}}]]))
      "every transcript enters through a Ring request; commands are
       appended by the command endpoint within the same transcript"))
