(ns app.effects
  "Imperative effect executors for application flows."
  (:refer-clojure :exclude [run!])
  (:require [app.db :as db]
            [app.event-processor :as event-processor]
            [app.event-store :as event-store]
            [app.flow :as flow]
            [honey.sql :as sql]
            [next.jdbc :as jdbc]
            [next.jdbc.result-set :as rs]))

(defn- catch-up!
  [w]
  (event-processor/catch-up! (db/get-ds)
                             ((:system/get-register w))))

(defn- registry
  [w]
  {:projection/query
   (fn [[_ query]]
     (catch-up! w)
     (jdbc/execute! (db/get-ds)
                    (sql/format query)
                    {:builder-fn rs/as-unqualified-maps}))

   :id/new
   (fn [_]
     (random-uuid))

   :event-store/append
   (fn [[_ {:keys [events]}]]
     (let [commit (event-store/append-events! events)]
       (catch-up! w)
       commit))})

(defn run!
  "Run a flow with the application's effect executors."
  [w start]
  (flow/run! (registry w) w start))
