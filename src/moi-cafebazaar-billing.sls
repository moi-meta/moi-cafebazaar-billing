(library (moi-cafebazaar-billing)
  (export session refresh purchase)
  (import (chezscheme)
          (prefix (moi view tree) view/)
          (prefix (moi json) json/))

  (define-record-type request (fields serial action))
  (define (command serial action)
    (unless (and (integer? serial) (exact? serial) (<= 1 serial 9007199254740991))
      (error action "expected a positive, increasing request number" serial))
    (make-request serial (symbol->string action)))

  ;; (refresh 1) returns an inventory request. Increment the number for each command.
  (define (refresh serial) (command serial 'refresh))
  ;; (purchase 2) requests checkout for the displayed offer after a user action.
  (define (purchase serial) (command serial 'buy))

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
        (cons "serial" (if action (request-serial action) 0))
        (cons "action" (if action (request-action action) "")))))

  ;; Keep the owner mounted across requests. A new key starts a fresh session.
  (define (session key product public-key action owner)
    (view/native-service key "moi-cafebazaar-billing" (settings product public-key action) owner)))
