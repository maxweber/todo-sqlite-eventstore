(ns app.event-processor
  "Catches SQLite projections up from the EventStore."
  (:require [app.db :as db]
            [app.event-store :as store]
            [simplemono.sqlite-event-projection :as projection]))

(defn catch-up!
  [ds register]
  (projection/catch-up! {:event-store @store/store
                         :db/ds ds
                         :projection/version db/projection-version
                         :projection/register register}))
