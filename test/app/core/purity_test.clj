(ns app.core.purity-test
  "CI-level enforcement that core namespaces stay pure.

   Every namespace under app.core.* may only require clojure.* and other
   app.core.* namespaces. The network-less core-service container is the
   runtime guarantee; this test fails fast at CI time and points at the
   offending require. Raw Java interop is not caught here - that is what
   the container is for."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is]]))

(defn allowed-require?
  [ns-symbol]
  (let [ns-name (name ns-symbol)]
    (or (.startsWith ns-name "clojure.")
        (.startsWith ns-name "app.core."))))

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
  (let [core-files (->> (file-seq (io/file "src/app/core"))
                        (filter #(.endsWith (.getName %) ".clj")))]
    (is (seq core-files))
    (doseq [file core-files
            required (required-namespaces
                       (read-string (slurp file)))]
      (is (allowed-require? required)
          (str (.getPath file) " requires " required
               " which is outside the app.core.* allowlist")))))
