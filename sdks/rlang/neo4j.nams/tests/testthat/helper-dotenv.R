# For local e2e runs; CI sets the variables directly.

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
  list(settings = list(endpoint = endpoint, api_key = api_key), skip_reason = NULL)
}

e2e_settings_or_skip <- function() {
  setup <- read_e2e_settings()
  if (is.null(setup$settings)) {
    testthat::skip(paste(setup$skip_reason, "— skipping e2e test"))
  }
  setup$settings
}
