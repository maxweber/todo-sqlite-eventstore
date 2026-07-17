(ns app.workflow
  "Imperative shell for request-scoped application workflows."
  (:require [app.db :as db]
            [app.event-processor :as event-processor]
            [app.event-store :as event-store]
            [honey.sql :as sql]
            [next.jdbc :as jdbc]
            [next.jdbc.result-set :as rs]
            [replay.shell :as replay]))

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

(defn run-workflow!
  "Run a workflow with the application's effect executors and return its value."
  [w workflow input]
  (:response (replay/run! (registry w) workflow input)))
