(ns core.pages
  "Pure Ring handlers. Each consumes a transcript and returns the next
   entries to append.")

(defn redirect-to-todos
  [_transcript]
  [[:ring/response {:status 302
                    :headers {"Location" "/ui/todos"}
                    :body ""}]])

(defn health
  [_transcript]
  [[:ring/response {:status 200
                    :body "ok"}]])
