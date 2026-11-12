# The contract harness accepts what the pinned spec declares, and rejects the rest.

auth <- list(authorization = "Bearer nams_contract-test")

test_that("the harness accepts a request that the pinned spec declares", {
  req <- list(method = "POST", path = "/v1/conversations/c-1/search", headers = auth,
              body = '{"query":"hotels","limit":5}')
  expect_equal(contract_operation_of(req$method, req$path), "POST /v1/conversations/{id}/search")
  expect_equal(contract_validate_request(req), character(0))
})

test_that("the harness rejects what the pinned spec does not declare", {
  rejected <- function(req, named) {
    errors <- paste(contract_validate_request(req), collapse = "\n")
    expect_match(errors, named, fixed = TRUE)
  }
  rejected(list(method = "POST", path = "/v1/conversations/c-1/search", headers = auth,
                body = '{"query":"hotels","threshold":0.5}'), "threshold")
  rejected(list(method = "GET", path = "/v1/conversations/c-1/messages", headers = auth,
                query = list(limit = "many")), "limit")
  rejected(list(method = "GET", path = "/v1/auth/api-keys", headers = auth,
                query = list(workspace_id = "w-1")), "workspace_id")
  rejected(list(method = "GET", path = "/v1/conversations/c-1/messages"), "Authorization")
  rejected(list(method = "GET", path = "/v1/nowhere", headers = auth),
           "no operation of the pinned spec matches")
})

test_that("the harness checks a response body against the spec", {
  f <- contract_fixture("POST /v1/conversations/{id}/search")
  expect_equal(contract_validate_response(f$operation, f$status, f$body), character(0))
  errors <- contract_validate_response(f$operation, 200, '{"messages":[{"id":1}]}')
  expect_match(paste(errors, collapse = "\n"), "id", fixed = TRUE)
})
