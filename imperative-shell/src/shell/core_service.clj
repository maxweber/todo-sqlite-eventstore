(ns shell.core-service
  "Standalone service that hosts the pure cores.

   Listens on a unix domain socket, receives a transcript as a nippy
   frame, and answers with the next entries to append. Intended to run in
   a container with no network access (`--network=none`), which turns the
   purity of the cores from a convention into a guarantee."
  (:require [core.system :as core-system]
            [core.transcript :as transcript]
            [shell.transcript-wire :as wire])
  (:gen-class))

(defn entries
  [transcript*]
  (try
    (core-system/next-entries transcript*)
    (catch Exception e
      (if (transcript/latest-value transcript* :ring/request)
        [[:ring/response {:status 500
                          :headers {"Content-Type" "text/plain"}
                          :body "core failed"}]]
        [[:command/result {:success? false
                           :error (str "Core failed: " (ex-message e))}]]))))

(defn handle-connection!
  [channel]
  (with-open [channel channel]
    (wire/write-frame! channel
                       (entries (wire/read-frame! channel)))))

(defn start!
  [socket-path]
  (let [path (java.nio.file.Path/of socket-path (into-array String []))]
    (java.nio.file.Files/deleteIfExists path)
    (let [server (java.nio.channels.ServerSocketChannel/open
                   java.net.StandardProtocolFamily/UNIX)]
      (.bind server (java.net.UnixDomainSocketAddress/of socket-path))
      (java.nio.file.Files/setPosixFilePermissions
        path
        (java.nio.file.attribute.PosixFilePermissions/fromString "rw-rw-rw-"))
      (println "core-service listening on" socket-path)
      (loop []
        (let [connection (.accept server)]
          (future
            (try
              (handle-connection! connection)
              (catch Exception e
                (println "connection failed:" (ex-message e))))))
        (recur)))))

(defn -main
  [& _args]
  (start! (or (System/getenv "CORE_SOCKET_PATH")
              "/run/core/core.sock")))
