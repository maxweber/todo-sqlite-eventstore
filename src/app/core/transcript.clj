(ns app.core.transcript
  "Helpers for append-only core/shell transcripts.")

(defn entries-newest-first
  [transcript]
  (when-not (vector? transcript)
    (throw (ex-info "Transcript must be a vector"
                    {:transcript/type (some-> transcript class str)})))
  (rseq transcript))

(defn latest-value
  [transcript entry-type]
  (some (fn [entry]
          (when (= entry-type (first entry))
            (second entry)))
        (entries-newest-first transcript)))

(defn tool-result
  [transcript tool-id]
  (some (fn [[entry-type payload]]
          (when (and (= entry-type :tool/result)
                     (= tool-id (:tool/id payload)))
            payload))
        (entries-newest-first transcript)))

(defn tool-call
  [entries]
  (some (fn [[entry-type payload]]
          (when (= entry-type :tool/call)
            payload))
        entries))
