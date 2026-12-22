(import (chezscheme)
        (moi test)
        (prefix (moi json) json:)
        (prefix (moi layout) layout:)
        (prefix (moi view tree) tree:)
        (prefix (moi-cafebazaar-billing) provider/))

(test "Stable billing session with a numbered command and no persisted token"
  (define tree (tree:make-tree))
  (define (check request action serial)
    (tree:reconcile! tree (provider/session 'store "sku" "key" request)
                     (layout:bounds 0 0 320 480))
    (let* ([node (find (lambda (n) (eq? (tree:node-key n) 'store)) (tree:nodes tree))]
           [value (tree:node-value node)]
           [settings (json:parse (cadr value))])
      (expect (car value) => "moi-cafebazaar-billing")
      (expect (json:ref settings "product") => "sku")
      (expect (json:ref settings "publicKey") => "key")
      (expect (json:ref settings "action") => action)
      (expect (json:ref settings "serial") => serial)
      (expect (not (json:ref settings "token")))))
  (check #f "" 0)
  (check (provider/refresh 1) "refresh" 1)
  (check (provider/purchase 2) "buy" 2))

(test "Reject invalid configuration and unsafe request numbers"
  (expect-raises condition? (provider/session 'store "" "key" #f))
  (expect-raises condition? (provider/session 'store "sku" "" #f))
  (expect-raises condition? (provider/session 'store "sku" "key" 'buy))
  (for-each (lambda (bad)
              (expect-raises condition? (provider/purchase bad))
              (expect-raises condition? (provider/refresh bad)))
            '(0 -1 0.5 1.0 9007199254740992 "1")))

(test "moi-cafebazaar-billing direct SDKs and reviewed classpaths"
  ;; The app resolves the transitive graph. Check the manifest and any
  ;; supplied release locks without assuming particular indirect versions.
  (define spec (json:parse (call-with-input-file "moi-package.json" get-string-all)))
  (define android (json:ref (json:ref spec "native") "android"))
  (expect (not (json:ref android "constraints")))
  (for-each
    (lambda (path)
      (define lock (json:parse (call-with-input-file path get-string-all)))
      (expect (zero? (vector-length (json:ref lock "constraints"))))
      (for-each (lambda (cp)
                  (let ([graph (json:ref (json:ref lock cp) "graph")])
                    (vector-for-each (lambda (pin) (expect (json:ref graph pin)))
                                     (json:ref android "maven"))))
                '("releaseCompileClasspath" "releaseRuntimeClasspath")))
    (command-line-arguments)))
