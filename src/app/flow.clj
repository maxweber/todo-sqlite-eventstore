(ns app.flow
  "Interpreter for pure world-map flow instructions."
  (:refer-clojure :exclude [run!]))

(defn- invalid-instruction
  [message data]
  (throw (ex-info message (assoc data :type ::invalid-instruction))))

(defn- execute-effect!
  [registry effect]
  (let [kind (first effect)]
    (when-not (keyword? kind)
      (invalid-instruction "Effect kind must be a keyword"
                           {:instruction effect}))
    (if-let [executor (get registry kind)]
      (executor effect)
      (throw (ex-info "Unknown flow effect"
                      {:type ::unknown-effect
                       :kind kind
                       :effect effect})))))

(defn- step-instructions
  [step w]
  (let [instructions (step w)]
    (when-not (vector? instructions)
      (invalid-instruction "Flow step must return an instruction vector"
                           {:step step
                            :returned instructions}))
    instructions))

(defn run!
  "Run `start` with world map `w` and an effect executor `registry`.

  A flow step returns a flat instruction vector:
    key value       associate a literal value
    key (effect...) execute and associate the result
    (effect...)     execute and discard the result
    #'step          invoke another flow step with the current world"
  [registry w start]
  (loop [w w
         instructions (list start)]
    (if-let [instruction (first instructions)]
      (cond
        (var? instruction)
        (recur w
               (concat (step-instructions instruction w)
                       (next instructions)))

        (list? instruction)
        (do
          (execute-effect! registry instruction)
          (recur w (next instructions)))

        (keyword? instruction)
        (let [remaining (next instructions)]
          (when-not remaining
            (invalid-instruction "Flow binding is missing a value"
                                 {:key instruction}))
          (let [expression (first remaining)
                value (if (list? expression)
                        (execute-effect! registry expression)
                        expression)]
            (recur (assoc w instruction value)
                   (next remaining))))

        :else
        (invalid-instruction "Unknown flow instruction"
                             {:instruction instruction}))
      w)))
