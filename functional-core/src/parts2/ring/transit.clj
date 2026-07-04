(ns parts2.ring.transit
  "Pure transit+json encoding/decoding for transcript-based endpoints.

   Ported from parts.ring.transit. Only the pure parts live here: all
   functions work on strings and ByteArray streams, never on the Ring
   request's InputStream. The shell slurps the request body and puts it
   into the transcript as a `[:ring/body \"...\"]` entry."
  (:require [cognitect.transit :as transit]
            [core.transcript :as transcript]))

(defn transit-read-string
  "Reads transit JSON data from the `transit-string` and returns EDN."
  ([transit-string opts]
   (let [in (java.io.ByteArrayInputStream.
              (.getBytes transit-string "UTF-8"))
         reader (transit/reader in :json opts)]
     (transit/read reader)))
  ([transit-string]
   (transit-read-string transit-string {})))

(defn transit-generate-string
  "Generates a transit JSON string from the `edn-data`."
  ([edn-data opts]
   (let [out (java.io.ByteArrayOutputStream.)
         writer (transit/writer out :json-verbose opts)]
     (transit/write writer edn-data)
     (String. (.toByteArray out) "UTF-8")))
  ([edn-data]
   (transit-generate-string edn-data {})))

(defn response
  "Ring response map with a transit+json encoded body."
  ([params]
   (response params 200))
  ([params status]
   {:status status
    :headers {"Content-Type" "application/transit+json"}
    :body (transit-generate-string params)}))

(defn add-request-params
  "Parses the `[:ring/body ...]` entry as transit+json and returns a
   `[:ring/request-params ...]` entry, or a 400 `[:ring/response ...]`
   entry when the body is unparsable."
  [transcript]
  (let [body (transcript/latest-value transcript :ring/body)]
    (try
      [[:ring/request-params (transit-read-string (or body ""))]]
      (catch Exception _
        [[:ring/response (response {:error :unparsable-transit-json}
                                   400)]]))))
