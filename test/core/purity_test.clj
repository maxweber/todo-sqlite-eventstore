(ns core.purity-test
  "CI-level enforcement that the functional core stays pure.

   Every namespace under functional-core/src may only require clojure.*,
   other functional-core namespaces (core.*, parts2.*), and explicitly
   allowlisted side-effect-free libraries. The network-less core-service
   container is the runtime guarantee; this test fails fast at CI time
   and points at the offending require. Raw Java interop is not caught
   here - that is what the container is for."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is]]))

(def pure-library-prefixes
  "Libraries whose functions are side-effect free."
  ["clout." "cognitect.transit" "hiccup"])

(defn allowed-require?
  [ns-symbol]
  (let [ns-name (name ns-symbol)]
    (or (.startsWith ns-name "clojure.")
        (.startsWith ns-name "core.")
        (.startsWith ns-name "parts2.")
        (boolean (some #(.startsWith ns-name %)
                       pure-library-prefixes)))))

(defn required-namespaces
  [ns-form]
  (for [clause ns-form
        :when (and (seq? clause)
                   (= :require (first clause)))
        libspec (rest clause)]
    (if (sequential? libspec)
      (first libspec)
      libspec)))

(deftest core-namespaces-only-require-allowlisted-namespaces
  (let [core-files (->> (file-seq (io/file "functional-core/src"))
                        (filter #(.endsWith (.getName %) ".clj")))]
    (is (seq core-files))
    (doseq [file core-files
            required (required-namespaces
                       (read-string (slurp file)))]
      (is (allowed-require? required)
          (str (.getPath file) " requires " required
               " which is outside the functional-core allowlist")))))
