(ns shell.event-processor
  "Catches SQLite projections up from the EventStore."
  (:require [shell.db :as db]
            [shell.event-store :as store]
            [simplemono.sqlite-event-projection :as projection]))

(defn catch-up!
  [ds register]
  (projection/catch-up! {:event-store @store/store
                         :db/ds ds
                         :projection/version db/projection-version
                         :projection/register register}))
