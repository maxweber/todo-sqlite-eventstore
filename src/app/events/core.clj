(ns app.events.core
  "Pure event construction utilities.

   Events have no aggregate identity. Following Dynamic Consistency
   Boundaries (DCB), consistency boundaries are defined by command
   handlers at decision time, not baked into events. Entity identity
   lives in :event/data as domain data.")

(defn make-event
  "Create an event from domain data. Storage metadata is added on append."
  [{:keys [event/kind event/data]}]
  {:event/kind kind
   :event/data data
   :event/version 1})
