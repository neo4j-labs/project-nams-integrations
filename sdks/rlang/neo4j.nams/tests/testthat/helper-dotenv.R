# Walks up from the package root looking for a `.env` file and loads each
# `KEY=VALUE` line into the process environment. Used by e2e tests to pick
# up MEMORY_ENDPOINT and MEMORY_API_KEY locally; CI sets the variables
# directly so this is a no-op there.

load_dotenv_walking_up <- function() {
  dir <- normalizePath(getwd(), mustWork = FALSE)
  for (i in seq_len(8)) {
    candidate <- file.path(dir, ".env")
    if (file.exists(candidate)) {
      lines <- readLines(candidate, warn = FALSE)
      for (line in lines) {
        line <- trimws(line)
        if (nchar(line) == 0 || startsWith(line, "#")) next
        eq <- regexpr("=", line, fixed = TRUE)
        if (eq < 1) next
        key <- substring(line, 1, eq - 1)
        val <- substring(line, eq + 1)
        # Strip surrounding quotes
        if (nchar(val) >= 2 && substr(val, 1, 1) == "\"" &&
            substr(val, nchar(val), nchar(val)) == "\"") {
          val <- substr(val, 2, nchar(val) - 1)
        }
        if (Sys.getenv(key, "") == "") {
          do.call(Sys.setenv, setNames(list(val), key))
        }
      }
      return(invisible(candidate))
    }
    parent <- dirname(dir)
    if (parent == dir) break
    dir <- parent
  }
  invisible(NULL)
}

load_dotenv_walking_up()

# Settings for the e2e suite. There is no default endpoint, so a run never
# sends e2e traffic to production by accident: without MEMORY_ENDPOINT or
# MEMORY_API_KEY the suite skips, and the reason says which one is missing.
# CI sets MEMORY_ENDPOINT to the NAMS dev API and MEMORY_E2E_USER_ID to a
# prefix unique to the run.
read_e2e_settings <- function(getenv = function(name) Sys.getenv(name, "")) {
  api_key <- trimws(getenv("MEMORY_API_KEY"))
  endpoint <- trimws(getenv("MEMORY_ENDPOINT"))
  missing <- c(
    if (!nzchar(api_key)) "MEMORY_API_KEY",
    if (!nzchar(endpoint)) "MEMORY_ENDPOINT"
  )
  if (length(missing) > 0) {
    verb <- if (length(missing) > 1) "are" else "is"
    return(list(
      settings = NULL,
      skip_reason = paste(paste(missing, collapse = " and "), verb, "not set")
    ))
  }
  prefix <- trimws(getenv("MEMORY_E2E_USER_ID"))
  if (!nzchar(prefix)) prefix <- "tck-e2e-r"
  list(
    settings = list(endpoint = endpoint, api_key = api_key, user_id_prefix = prefix),
    skip_reason = NULL
  )
}

# The e2e settings, or a skip that names what is missing.
e2e_settings <- function() {
  setup <- read_e2e_settings()
  if (is.null(setup$settings)) {
    testthat::skip(paste(setup$skip_reason, "— skipping e2e test"))
  }
  setup$settings
}
