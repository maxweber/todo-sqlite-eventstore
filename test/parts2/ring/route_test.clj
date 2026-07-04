(ns parts2.ring.route-test
  (:require [clojure.test :refer [deftest is]]
            [parts2.ring.route :as route]))

(defn article
  [transcript]
  [[:ring/response {:status 200
                    :body (str "article about "
                               (last (last transcript)))}]])

(defn ok
  [_transcript]
  [[:ring/response {:status 200
                    :body "ok"}]])

(def base-transcript
  [[:system/register {:ring/route [:get "/health"]
                      :ring/handler #'ok}]
   [:system/register {:ring/route [:get "/article/:title"]
                      :ring/handler #'article}]])

(deftest matches-a-literal-route
  (let [entries (route/router
                  (conj base-transcript
                        [:ring/request {:request-method :get
                                        :uri "/health"}]))]
    (is (= {:status 200 :body "ok"}
           (second (last entries))))))

(deftest extracts-route-params
  (let [entries (route/router
                  (conj base-transcript
                        [:ring/request {:request-method :get
                                        :uri "/article/clojure"}]))]
    (is (= [:ring/route-params {:title "clojure"}]
           (first entries)))
    (is (= "article about {:title \"clojure\"}"
           (get-in (last entries) [1 :body]))
        "the handler sees the :ring/route-params entry on the transcript")))

(deftest no-match-returns-nil
  (is (nil? (route/router
              (conj base-transcript
                    [:ring/request {:request-method :get
                                    :uri "/unknown"}]))))
  (is (nil? (route/router
              (conj base-transcript
                    [:ring/request {:request-method :post
                                    :uri "/health"}])))
      "the request method must match too"))
