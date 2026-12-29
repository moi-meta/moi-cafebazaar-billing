(library (moi-cafebazaar-billing)
  (export session refresh purchase purchase-for)
  (import (chezscheme)
          (prefix (moi view tree) view/)
          (prefix (moi json) json/))

  (define-record-type request (fields serial action payload))
  (define (command serial action payload)
    (unless (and (integer? serial) (exact? serial) (<= 1 serial 9007199254740991))
      (error action "expected a positive, increasing request number" serial))
    (make-request serial (symbol->string action) payload))

  ;; (refresh 1) returns an inventory request. Increment the number for each command.
  (define (refresh serial) (command serial 'refresh ""))
  ;; (purchase 2) requests checkout for the displayed offer after a user action.
  (define (purchase serial) (command serial 'buy ""))

  ;; The server issues a fresh opaque reference for this checkout, then
  ;; checks the store's developerPayload against that order during verification.
  (define (purchase-for serial payload)
    (unless (and (string? payload) (<= 16 (string-length payload) 128)
                 (for-all (lambda (c)
                            (or (char<=? #\a c #\z) (char<=? #\A c #\Z)
                                (char<=? #\0 c #\9) (memv c '(#\_ #\-))))
                          (string->list payload)))
      (error 'purchase-for "expected a 16–128 character opaque ASCII order reference"))
    (command serial 'buy payload))

  (define (settings product public-key action)
    (unless (or (not action) (request? action))
      (error 'settings "expected #f or a request from moi-cafebazaar-billing"))
    (for-each (lambda (value)
                (unless (and (string? value) (< 0 (string-length value) 2049))
                  (error 'settings "expected a nonempty identifier or public key")))
              (list product public-key))
    (json/stringify
      (json/object
        (cons "product" product)
        (cons "publicKey" public-key)
        (cons "payload" (if action (request-payload action) ""))
        (cons "serial" (if action (request-serial action) 0))
        (cons "action" (if action (request-action action) "")))))

  ;; Keep the owner mounted across requests. A new key starts a fresh session.
  (define (session key product public-key action owner)
    (view/native-service key "moi-cafebazaar-billing" (settings product public-key action) owner)))
