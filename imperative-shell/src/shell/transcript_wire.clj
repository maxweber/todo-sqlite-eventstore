(ns shell.transcript-wire
  "Length-prefixed nippy frames over a socket channel.

   The shell sends one frame containing the full transcript and receives
   one frame containing the next entries to append. One request/response
   per connection."
  (:require [taoensso.nippy :as nippy]))

(defn read-exactly!
  [channel n]
  (let [buffer (java.nio.ByteBuffer/allocate n)]
    (while (.hasRemaining buffer)
      (when (neg? (.read channel buffer))
        (throw (ex-info "Socket closed while reading frame"
                        {:expected-bytes n
                         :read-bytes (.position buffer)}))))
    (.flip buffer)
    buffer))

(defn read-frame!
  [channel]
  (let [length (.getInt (read-exactly! channel 4))
        payload (read-exactly! channel length)
        bytes (byte-array length)]
    (.get payload bytes)
    (nippy/thaw bytes)))

(defn write-frame!
  [channel value]
  (let [bytes (nippy/freeze value)
        buffer (java.nio.ByteBuffer/allocate (+ 4 (alength bytes)))]
    (.putInt buffer (alength bytes))
    (.put buffer bytes)
    (.flip buffer)
    (while (.hasRemaining buffer)
      (.write channel buffer))))
