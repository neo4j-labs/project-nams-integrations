#' @title snake_case ↔ camelCase translation
#'
#' @description
#' Walks lists/objects, rewriting names from one convention to the other,
#' except inside the caller's own data. Used
#' by `RestTransport` to bridge the TCK bridge protocol's snake_case calls and
#' the hosted service's camelCase API.
#' @name casing_helpers
NULL

snake_to_camel_key <- function(s) {
  parts <- strsplit(s, "_", fixed = TRUE)[[1]]
  if (length(parts) <= 1) return(s)
  paste0(parts[1], paste0(toupper(substr(parts[-1], 1, 1)),
    substr(parts[-1], 2, nchar(parts[-1])), collapse = ""))
}

camel_to_snake_key <- function(s) {
  out <- ""
  chars <- strsplit(s, "", fixed = TRUE)[[1]]
  for (i in seq_along(chars)) {
    c <- chars[i]
    if (i > 1 && c %in% LETTERS) {
      out <- paste0(out, "_", tolower(c))
    } else {
      out <- paste0(out, tolower(c))
    }
  }
  out
}

# Names whose value is the caller's own data, with names that NAMS uses as
# written: metadata, entity and relationship properties, Cypher params and
# result rows, tool-call payloads and trace metrics. The value passes through
# unchanged, nested names included.
user_data_keys <- c("metadata", "properties", "params", "rows", "input",
                    "output", "arguments", "result", "metrics")

convert_keys <- function(value, convert_key) {
  if (!is.list(value)) return(value)
  keys <- names(value)
  if (is.null(keys) || all(keys == "")) {
    return(lapply(value, convert_keys, convert_key))
  }
  out <- Map(function(v, k) {
    if (k %in% user_data_keys) v else convert_keys(v, convert_key)
  }, value, keys)
  names(out) <- vapply(keys, convert_key, character(1), USE.NAMES = FALSE)
  out
}

#' @export
snake_to_camel <- function(value) convert_keys(value, snake_to_camel_key)

#' @export
camel_to_snake <- function(value) convert_keys(value, camel_to_snake_key)
