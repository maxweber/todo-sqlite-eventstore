(ns shell.runner
  "Imperative shell runner for pure cores that emit tool calls."
  (:require [core.transcript :as transcript]))

(def max-iterations 1000)

(defn run-transcript!
  "Runs a core/shell transcript until the core stops emitting entries.

   When the core returns a `:tool/call`, the shell executes the first
   tool call and appends the matching `:tool/result`. Tool failures are
   appended as anomaly values, never rethrown, so the core decides how a
   command fails. Entries without a tool call are appended and the core
   is asked again - multi-step cores (like the ring endpoints) make
   progress through such intermediate entries. The transcript is
   complete when the core returns no entries."
  [initial-transcript next-entries perform-tool-call!]
  (loop [transcript initial-transcript
         iterations 0]
    (when (< max-iterations iterations)
      (throw (ex-info "Transcript did not terminate"
                      {:transcript/entry-types (mapv first transcript)})))
    (let [new-entries (next-entries transcript)
          transcript* (into transcript new-entries)]
      (cond
        (empty? new-entries)
        transcript*

        (transcript/tool-call new-entries)
        (let [call (transcript/tool-call new-entries)]
          (recur (conj transcript*
                       [:tool/result
                        {:tool/id (:tool/id call)
                         :value (try
                                  (perform-tool-call! call)
                                  (catch Exception e
                                    {:cognitect.anomalies/category
                                     :cognitect.anomalies/fault
                                     :cognitect.anomalies/message
                                     (ex-message e)}))}])
                 (inc iterations)))

        :else
        (recur transcript* (inc iterations))))))
