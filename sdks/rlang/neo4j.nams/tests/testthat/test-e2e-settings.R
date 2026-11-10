env_of <- function(values) {
  function(name) {
    value <- values[[name]]
    if (is.null(value)) "" else value
  }
}

dev <- "https://nams.development.example.test/v1"

test_that("e2e settings come from the environment", {
  setup <- read_e2e_settings(env_of(list(
    MEMORY_ENDPOINT = paste0(" ", dev, " "),
    MEMORY_API_KEY = " key ",
    MEMORY_E2E_USER_ID = "e2e-7-1-r"
  )))
  expect_null(setup$skip_reason)
  expect_equal(setup$settings, list(endpoint = dev, api_key = "key", user_id_prefix = "e2e-7-1-r"))
})

test_that("e2e settings use the suite prefix when none is set", {
  setup <- read_e2e_settings(env_of(list(MEMORY_ENDPOINT = dev, MEMORY_API_KEY = "key")))
  expect_equal(setup$settings$user_id_prefix, "tck-e2e-r")
})

test_that("e2e settings skip without an endpoint instead of using production", {
  setup <- read_e2e_settings(env_of(list(MEMORY_API_KEY = "key")))
  expect_null(setup$settings)
  expect_equal(setup$skip_reason, "MEMORY_ENDPOINT is not set")
})

test_that("e2e settings skip without a key", {
  setup <- read_e2e_settings(env_of(list(MEMORY_ENDPOINT = dev, MEMORY_API_KEY = "  ")))
  expect_equal(setup$skip_reason, "MEMORY_API_KEY is not set")
})

test_that("e2e settings name both variables when both are missing", {
  setup <- read_e2e_settings(env_of(list()))
  expect_equal(setup$skip_reason, "MEMORY_API_KEY and MEMORY_ENDPOINT are not set")
})
