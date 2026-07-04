(ns core.uuid
  "Deterministic name-based UUIDs (version 5, RFC 4122).

   A v5 UUID is the SHA-1 hash of a namespace UUID and a name string,
   formatted as a UUID. It is a pure function: the same inputs always
   yield the same UUID. Cores use the transcript's `:stream/id` as the
   namespace, which makes every identity they mint a deterministic
   function of the transcript.")

(defn uuid-bytes
  [uuid]
  (let [buffer (java.nio.ByteBuffer/allocate 16)]
    (.putLong buffer (.getMostSignificantBits uuid))
    (.putLong buffer (.getLeastSignificantBits uuid))
    (.array buffer)))

(defn v5
  [namespace-uuid name-string]
  (let [digest (java.security.MessageDigest/getInstance "SHA-1")]
    (.update digest (uuid-bytes namespace-uuid))
    (let [hash (.digest digest (.getBytes name-string "UTF-8"))
          bytes (java.util.Arrays/copyOfRange hash 0 16)]
      (aset-byte bytes 6 (unchecked-byte
                           (bit-or (bit-and (aget bytes 6) 0x0f) 0x50)))
      (aset-byte bytes 8 (unchecked-byte
                           (bit-or (bit-and (aget bytes 8) 0x3f) 0x80)))
      (let [buffer (java.nio.ByteBuffer/wrap bytes)]
        (java.util.UUID. (.getLong buffer) (.getLong buffer))))))
