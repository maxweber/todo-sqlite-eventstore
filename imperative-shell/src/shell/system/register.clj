(ns shell.system.register
  (:require [shell.resource]
            [shell.core-router]
            [core.projections.todo]))

(defn get-register
  []
  (concat
   shell.resource/register
   shell.core-router/register
   core.projections.todo/register))
