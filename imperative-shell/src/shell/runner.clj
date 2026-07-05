(ns shell.runner
  "Imperative shell runner for pure cores that emit tool calls."
  (:require [core.transcript :as transcript]))

(def max-iterations 1000)

(defn throwable->anomaly
  "Helper for TOOL implementations whose failures are business
   meaningful: catch the expected exception and return this anomaly map
   as the tool's value, so the core can handle the failure as data. See
   the decision record on `run-transcript!`."
  [throwable]
  {:cognitect.anomalies/category :cognitect.anomalies/fault
   :cognitect.anomalies/message (or (ex-message throwable)
                                    (str throwable))
   :anomaly/ex-class (.getName (class throwable))
   :anomaly/ex-data (ex-data throwable)})

(defn run-transcript!
  "Runs a core/shell transcript until the core stops emitting entries.

   When the core returns a `:tool/call`, the shell executes the first
   tool call and appends the matching `:tool/result`. Entries without a
   tool call are appended and the core is asked again - multi-step cores
   (like the ring endpoints) make progress through such intermediate
   entries. The transcript is complete when the core returns no entries.
   Throws after `max-iterations` as a guard against non-terminating
   cores.

   DECISION (2026-07-05): a throwing tool call ABORTS the transcript.
   The runner rethrows as ex-info with the transcript and the tool call
   in the ex-data, so the full decision history travels with the
   exception. Failures that are business-meaningful are part of a
   tool's response schema: the TOOL implementation catches them and
   returns them as data (cognitect anomaly maps, see
   `throwable->anomaly`), which the core then handles like any other
   recorded value. Cores therefore only contain anomaly branches for
   tools whose contract documents them - a tool exception reaching the
   runner means the world is broken and there is no way to continue the
   transcript."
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
                                  (catch Throwable t
                                    (throw (ex-info "Tool call failed"
                                                    {:tool/call call
                                                     :transcript transcript*}
                                                    t))))}])
                 (inc iterations)))

        :else
        (recur transcript* (inc iterations))))))
