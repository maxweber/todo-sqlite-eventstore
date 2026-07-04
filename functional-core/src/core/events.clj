(ns core.events
  "Event construction from decided specs.

   Identity and time are recorded effects: event ids arrive through a
   `:random/uuid` tool results and the timestamp is the transcript's
   `:clock/now`. Replaying a transcript reuses the recorded values, so
   the stored events are identical on every replay and a re-executed
   append stays detectable by `:event/id`.")

(defn stamped-events
  [event-specs event-ids now]
  (vec (map (fn [spec id]
              (assoc spec
                     :event/id id
                     :event/timestamp now
                     :event/version 1))
            event-specs
            event-ids)))
