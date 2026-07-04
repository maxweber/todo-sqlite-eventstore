(ns parts2.ring.route
  "Transcript-based Ring routing for pure cores.

   Routes are registered as `:system/register` transcript entries, which
   a core prepends as its base transcript:

       [:system/register {:ring/route [:get \"/article/:title\"]
                          :ring/handler #'your-handler}]

   `router` matches the latest `:ring/request` against the registered
   routes. Clout is used for matching the `:uri`, like in
   `parts.ring.route`. The handler is called with the transcript plus an
   appended `:ring/route-params` entry and returns the next entries to
   append. A handler with the signature transcript -> entries can emit
   `:tool/call` entries like any other core."
  (:require [clout.core :as clout]
            [core.transcript :as transcript]))

(defn routes
  [transcript]
  (keep (fn [[entry-type value]]
          (when (and (= entry-type :system/register)
                     (:ring/route value))
            value))
        transcript))

(defn router
  "Returns the next entries for the latest `:ring/request`, or nil when
   no registered route matches, so the shell can fall through to its own
   dispatchers."
  [transcript]
  (let [request (transcript/latest-value transcript :ring/request)]
    (some
      (fn [{:keys [ring/route ring/handler]}]
        (let [[request-method clout-route] route]
          (when (= (:request-method request)
                   request-method)
            (when-let [route-params (clout/route-matches clout-route request)]
              (let [transcript* (conj transcript
                                      [:ring/route-params route-params])]
                ;; Multi-step handlers re-enter through the router on
                ;; every iteration; only record the route params once.
                (into (if (= route-params
                             (transcript/latest-value transcript
                                                      :ring/route-params))
                        []
                        [[:ring/route-params route-params]])
                      (handler transcript*)))))))
      (routes transcript))))
