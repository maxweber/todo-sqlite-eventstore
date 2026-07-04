(ns app.core-shell.client
  "Client for a core service listening on a unix domain socket."
  (:require [app.transcript-wire :as wire]))

(defn remote-next-entries
  "Sends the transcript to the isolated core service and returns the next
   entries to append."
  [socket-path transcript]
  (let [address (java.net.UnixDomainSocketAddress/of socket-path)]
    (with-open [channel (java.nio.channels.SocketChannel/open address)]
      (wire/write-frame! channel transcript)
      (wire/read-frame! channel))))
