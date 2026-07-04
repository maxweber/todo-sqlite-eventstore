(ns shell.system.register
  (:require [shell.resource]
            [shell.core-router]
            [core.projections.todo]
            [parts.ring.route]))

(defn get-register
  []
  (concat
   shell.resource/register
   shell.core-router/register
   core.projections.todo/register
   parts.ring.route/register))
