(ns core.events
  "Deterministic event construction.

   Event identity and time are pure functions of the transcript: the
   i-th decided event gets the UUIDv5 of the `:stream/id` and
   \"event-<i>\", and the `:clock/now` timestamp. Replaying the same
   transcript therefore produces byte-identical events, which makes
   re-executed appends detectable by `:event/id`."
  (:require [core.transcript :as transcript]
            [core.uuid :as uuid]))

(defn decided-events
  "Stamp identity and time onto decided event specs."
  [transcript* event-specs]
  (let [stream-id (transcript/latest-value transcript* :stream/id)
        now (transcript/latest-value transcript* :clock/now)]
    (vec (map-indexed
           (fn [index spec]
             (assoc spec
                    :event/id (uuid/v5 stream-id (str "event-" index))
                    :event/timestamp now
                    :event/version 1))
           event-specs))))
