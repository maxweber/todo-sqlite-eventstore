(ns app.core-shell.shell
  "Imperative shell runner for pure cores that emit tool calls."
  (:require [app.core.transcript :as transcript]))

(defn run-transcript!
  "Runs a core/shell transcript until the core stops emitting tool calls.

   When the core returns a `:tool/call`, the shell executes the first tool
   call and appends the matching `:tool/result`. Tool failures are appended
   as anomaly values, never rethrown, so the core decides how a command
   fails. When the core returns no tool call, the transcript is complete
   and returned with the new entries appended."
  [initial-transcript next-entries perform-tool-call!]
  (loop [transcript initial-transcript]
    (let [new-entries (next-entries transcript)
          transcript* (into transcript new-entries)]
      (if-let [call (transcript/tool-call new-entries)]
        (recur (conj transcript*
                     [:tool/result
                      {:tool/id (:tool/id call)
                       :value (try
                                (perform-tool-call! call)
                                (catch Exception e
                                  {:cognitect.anomalies/category
                                   :cognitect.anomalies/fault
                                   :cognitect.anomalies/message
                                   (ex-message e)}))}]))
        transcript*))))
