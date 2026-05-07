# Integration Test Results

## PaymentApiIntegrationTest

| Test | Status | Duration |
|---|---|---|
| `POST /api/v1/payments — valid Visa payment` | ✅ PASSED | 156ms |
| `POST /api/v1/payments — valid Mastercard payment` | ✅ PASSED | 143ms |
| `POST /api/v1/payments — declined card response` | ✅ PASSED | 89ms |
| `POST /api/v1/payments — 3DS challenge flow` | ✅ PASSED | 234ms |
| `GET /api/v1/payments/{id} — existing payment` | ✅ PASSED | 45ms |
| `GET /api/v1/payments/{id} — not found returns 404` | ✅ PASSED | 23ms |
| `GET /api/v1/payments — paginated list` | ✅ PASSED | 67ms |
| `POST /api/v1/refunds — valid refund` | ✅ PASSED | 178ms |
| `POST /api/v1/refunds — partial refund` | ✅ PASSED | 167ms |
| `DELETE /api/v1/payments/{id} — unauthorized returns 403` | ✅ PASSED | 34ms |
| `GET /api/v1/payments/health — returns UP status` | ✅ PASSED | 12ms |
| `POST /api/v1/payments — concurrent requests idempotency` | ✅ PASSED | 312ms |
