# Contract-test harness: validates captured REST requests, and response
# bodies, against the pinned spec (contract/nams-openapi.json). The spec is
# loaded on first use, so the other test files do not need jsonvalidate. The
# contract directory sits above the package, so a test that needs it skips in
# a check of the built package, CRAN's among them.

contract_dir <- function() {
  dir <- normalizePath(getwd())
  while (!file.exists(file.path(dir, "contract", "nams-openapi.json"))) {
    parent <- dirname(dir)
    if (identical(parent, dir)) testthat::skip("contract/nams-openapi.json is not above the tests")
    dir <- parent
  }
  file.path(dir, "contract")
}

.contract <- new.env(parent = emptyenv())

contract_http_methods <- c("get", "put", "post", "delete", "options", "head", "patch", "trace")

# The spec as jsonvalidate's ajv validates it. Each object schema that lists
# properties, and sets no additionalProperties, is made closed: NAMS decodes
# request bodies strictly, and the spec cannot say so. An exclusive bound,
# which OpenAPI 3.0 writes as `exclusiveMinimum: true` beside `minimum`, is
# written as JSON Schema draft-07 writes it, the bound itself, because ajv
# reads draft-07.
contract_for_validator <- function(spec) {
  convert <- function(s) {
    if (!is.list(s) || is.null(names(s))) return(s)
    bounds <- c(exclusiveMinimum = "minimum", exclusiveMaximum = "maximum")
    for (exclusive in names(bounds)) {
      bound <- bounds[[exclusive]]
      if (isTRUE(s[[exclusive]])) {
        s[[exclusive]] <- s[[bound]]
        s[[bound]] <- NULL
      } else if (isFALSE(s[[exclusive]])) {
        s[[exclusive]] <- NULL
      }
    }
    if (is.list(s$properties) && length(s$properties) > 0) {
      if (is.null(s$additionalProperties)) s$additionalProperties <- FALSE
      s$properties <- lapply(s$properties, convert)
    }
    if (is.list(s$additionalProperties) && !is.null(names(s$additionalProperties))) {
      s$additionalProperties <- convert(s$additionalProperties)
    }
    if (!is.null(s$items)) s$items <- convert(s$items)
    for (key in c("allOf", "oneOf", "anyOf")) {
      if (!is.null(s[[key]])) s[[key]] <- lapply(s[[key]], convert)
    }
    s
  }
  spec$components$schemas <- lapply(spec$components$schemas, convert)
  for (p in names(spec$paths)) {
    for (m in intersect(names(spec$paths[[p]]), contract_http_methods)) {
      op <- spec$paths[[p]][[m]]
      if (!is.null(op$parameters)) {
        op$parameters <- lapply(op$parameters, function(x) { x$schema <- convert(x$schema); x })
      }
      for (media in names(op$requestBody$content)) {
        op$requestBody$content[[media]]$schema <- convert(op$requestBody$content[[media]]$schema)
      }
      for (code in names(op$responses)) {
        for (media in names(op$responses[[code]]$content)) {
          op$responses[[code]]$content[[media]]$schema <- convert(op$responses[[code]]$content[[media]]$schema)
        }
      }
      spec$paths[[p]][[m]] <- op
    }
  }
  spec
}

contract_json <- function(x) {
  jsonlite::toJSON(x, auto_unbox = TRUE, null = "null", digits = NA)
}

contract_load <- function() {
  if (!is.null(.contract$spec)) return(invisible(.contract))
  text <- paste(readLines(file.path(contract_dir(), "nams-openapi.json"), warn = FALSE), collapse = "\n")
  spec <- contract_for_validator(jsonlite::fromJSON(text, simplifyVector = FALSE))
  templates <- names(spec$paths)
  # A literal segment wins over a parameter: /v1/entities/graph over /v1/entities/{id}.
  templates <- templates[order(lengths(regmatches(templates, gregexpr("\\{", templates))), templates, method = "radix")]
  .contract$spec <- spec
  .contract$templates <- templates
  .contract$patterns <- vapply(templates, function(t) {
    parts <- strsplit(t, "/", fixed = TRUE)[[1]]
    parts <- ifelse(grepl("^\\{.*\\}$", parts), "[^/]+", gsub("([.|()\\^{}+$*?\\[\\]\\\\])", "\\\\\\1", parts))
    paste0("^", paste(parts, collapse = "/"), "$")
  }, character(1))
  .contract$components <- contract_json(spec$components)
  .contract$validators <- list()
  invisible(.contract)
}

contract_operation_of <- function(method, path) {
  template <- contract_match(method, path)
  if (is.null(template)) NULL else paste(toupper(method), template)
}

contract_match <- function(method, path) {
  contract_load()
  for (i in seq_along(.contract$templates)) {
    t <- .contract$templates[[i]]
    if (grepl(.contract$patterns[[i]], path) && !is.null(.contract$spec$paths[[t]][[tolower(method)]])) {
      return(t)
    }
  }
  NULL
}

# The ways a JSON text breaks a schema of the pinned spec.
contract_check_json <- function(schema, json) {
  contract_load()
  schema_json <- contract_json(schema)
  key <- as.character(schema_json)
  validate <- .contract$validators[[key]]
  if (is.null(validate)) {
    document <- paste0('{"allOf":[', schema_json, '],"components":', .contract$components, "}")
    validate <- jsonvalidate::json_validator(document, engine = "ajv")
    .contract$validators[[key]] <- validate
  }
  result <- validate(json, verbose = TRUE, greedy = TRUE)
  if (isTRUE(result)) return(character(0))
  errors <- attr(result, "errors")
  extra <- errors$params$additionalProperty
  detail <- ifelse(is.na(extra %||% NA), "", paste0(" ", extra))
  unique(paste0(ifelse(nzchar(errors$instancePath), errors$instancePath, "/"), ": ", errors$message, detail))
}

contract_parameter_json <- function(schema, value) {
  type <- schema$type %||% "string"
  if (type == "integer" && grepl("^-?[0-9]+$", value)) return(value)
  if (type == "number" && !is.na(suppressWarnings(as.numeric(value)))) return(value)
  if (type == "boolean" && value %in% c("true", "false")) return(value)
  as.character(contract_json(value))
}

# The ways a request breaks the spec: empty when it matches. `req` is a list
# of method, path, query (named list), headers (named list) and body (JSON text).
contract_validate_request <- function(req) {
  template <- contract_match(req$method, req$path)
  if (is.null(template)) {
    return(sprintf("%s %s: no operation of the pinned spec matches", req$method, req$path))
  }
  op <- .contract$spec$paths[[template]][[tolower(req$method)]]
  errors <- character(0)
  query <- req$query %||% list()
  headers <- req$headers %||% list()
  names(headers) <- tolower(names(headers))
  segments <- strsplit(req$path, "/", fixed = TRUE)[[1]]
  template_segments <- strsplit(template, "/", fixed = TRUE)[[1]]

  for (p in op$parameters %||% list()) {
    value <- switch(p[["in"]],
      path = utils::URLdecode(segments[[match(paste0("{", p$name, "}"), template_segments)]]),
      query = query[[p$name]],
      header = headers[[tolower(p$name)]],
      NULL)
    if (is.null(value)) {
      if (isTRUE(p$required)) errors <- c(errors, sprintf("%s parameter %s is required", p[["in"]], p$name))
      next
    }
    found <- contract_check_json(p$schema, contract_parameter_json(p$schema, as.character(value)))
    if (length(found)) errors <- c(errors, sprintf("%s parameter %s: %s", p[["in"]], p$name, found))
  }
  declared <- vapply(Filter(function(p) identical(p[["in"]], "query"), op$parameters %||% list()),
                     function(p) p$name, character(1))
  for (name in setdiff(names(query), declared)) {
    errors <- c(errors, sprintf("query parameter %s is not declared", name))
  }

  if (!contract_satisfies_security(op, headers)) {
    errors <- c(errors, "the Authorization header that the operation's security requires is missing")
  }

  body_schema <- op$requestBody$content[["application/json"]]$schema
  if (!is.null(req$body)) {
    if (is.null(body_schema)) {
      errors <- c(errors, sprintf("%s %s declares no request body", req$method, template))
    } else {
      errors <- c(errors, contract_check_json(body_schema, req$body))
    }
  } else if (isTRUE(op$requestBody$required)) {
    errors <- c(errors, sprintf("%s %s requires a request body", req$method, template))
  }
  errors
}

contract_satisfies_security <- function(op, headers) {
  requirements <- op$security %||% .contract$spec$security
  if (length(requirements) == 0) return(TRUE)
  schemes <- .contract$spec$components$securitySchemes
  any(vapply(requirements, function(requirement) {
    all(vapply(names(requirement), function(name) {
      s <- schemes[[name]]
      if (!identical(s$type, "apiKey") || !identical(s[["in"]], "header")) return(TRUE)
      tolower(s$name) %in% names(headers)
    }, logical(1)))
  }, logical(1)))
}

# The ways a response body (JSON text) breaks the schema of one status of an operation.
contract_validate_response <- function(operation, status, body) {
  contract_load()
  parts <- strsplit(operation, " ", fixed = TRUE)[[1]]
  op <- .contract$spec$paths[[parts[[2]]]][[tolower(parts[[1]])]]
  if (is.null(op)) return(paste("the pinned spec has no", operation))
  response <- op$responses[[as.character(status)]]
  if (is.null(response)) return(sprintf("%s declares no %d response", operation, status))
  schema <- response$content[["application/json"]]$schema
  if (is.null(schema)) {
    return(if (is.null(body) || identical(body, "null")) character(0) else sprintf("%s %d declares no body", operation, status))
  }
  contract_check_json(schema, body)
}

contract_fixture_name <- function(operation) {
  parts <- strsplit(operation, " ", fixed = TRUE)[[1]]
  paste0(tolower(parts[[1]]), gsub("/", "-", gsub("[{}]", "", parts[[2]])), ".json")
}

# A fixture, with its body as the JSON text that the file holds.
contract_fixture <- function(operation) {
  path <- file.path(contract_dir(), "fixtures", contract_fixture_name(operation))
  if (!file.exists(path)) return(NULL)
  text <- paste(readLines(path, warn = FALSE), collapse = "\n")
  ctx <- V8::v8()
  ctx$assign("text", text)
  parsed <- jsonlite::fromJSON(text, simplifyVector = FALSE)
  body <- ctx$get("JSON.stringify(JSON.parse(text).body)")
  list(operation = parsed$operation, status = parsed$status, body = if (identical(body, "null")) NULL else body)
}

# The methods that coverage.json maps for a language, each with its operation.
# A method that sends two operations has one entry for each, named
# "method (OPERATION)".
contract_coverage <- function(language) {
  manifest <- jsonlite::fromJSON(file.path(contract_dir(), "coverage.json"), simplifyVector = FALSE)
  by_method <- list()
  for (operation in names(manifest)) {
    method <- manifest[[operation]][[language]]
    if (!is.null(method) && !identical(method, "pending")) by_method[[method]] <- c(by_method[[method]], operation)
  }
  tests <- list()
  for (method in names(by_method)) {
    operations <- by_method[[method]]
    for (operation in operations) {
      name <- if (length(operations) == 1) method else sprintf("%s (%s)", method, operation)
      tests[[name]] <- operation
    }
  }
  tests
}

# A local NAMS stand-in in a webfakes process: it captures each request, and
# answers it with the fixture of the operation it matches (404 when there is
# none). GET /__captured returns the requests, and DELETE /__captured forgets them.
contract_stub <- function() {
  contract_load()
  routes <- list()
  for (i in seq_along(.contract$templates)) {
    t <- .contract$templates[[i]]
    for (m in intersect(names(.contract$spec$paths[[t]]), contract_http_methods)) {
      f <- contract_fixture(paste(toupper(m), t))
      if (is.null(f)) next
      routes[[length(routes) + 1]] <- list(method = toupper(m), pattern = .contract$patterns[[i]],
                                           status = f$status, body = f$body)
    }
  }
  app <- webfakes::new_app()
  app$locals$routes <- routes
  app$locals$captured <- list()
  app$get("/__captured", function(req, res) {
    res$set_type("application/json")$send(
      as.character(jsonlite::toJSON(req$app$locals$captured, auto_unbox = TRUE, null = "null")))
  })
  app$delete("/__captured", function(req, res) {
    req$app$locals$captured <- list()
    res$send_status(204L)
  })
  app$all(webfakes::new_regexp(".*"), function(req, res) {
    body <- if (length(req$.body)) rawToChar(req$.body) else NULL
    req$app$locals$captured[[length(req$app$locals$captured) + 1]] <- list(
      method = req$method, path = req$path, query = as.list(req$query),
      headers = as.list(req$headers), body = body)
    for (r in req$app$locals$routes) {
      if (identical(r$method, toupper(req$method)) && grepl(r$pattern, req$path)) {
        if (is.null(r$body)) return(res$send_status(r$status))
        return(res$set_status(r$status)$set_type("application/json")$send(r$body))
      }
    }
    res$set_status(404L)$set_type("application/json")$send('{"error":"no fixture"}')
  })
  webfakes::new_app_process(app)
}

contract_captured <- function(stub) {
  resp <- httr2::request(stub$url("/__captured")) |> httr2::req_perform()
  requests <- httr2::resp_body_json(resp, simplifyVector = FALSE)
  lapply(requests, function(r) {
    r$query <- if (length(r$query)) r$query else list()
    r$headers <- if (length(r$headers)) r$headers else list()
    r
  })
}

contract_reset <- function(stub) {
  httr2::request(stub$url("/__captured")) |> httr2::req_method("DELETE") |> httr2::req_perform()
  invisible(NULL)
}

# Runs code that is expected to fail because of a gap that a later plan item
# fixes, and fails when the code passes, so that the item's PR removes the marker.
expect_gap <- function(item, code) {
  failed <- tryCatch({
    force(code)
    FALSE
  }, expectation_failure = function(e) TRUE, error = function(e) TRUE)
  if (failed) {
    testthat::succeed(sprintf("expected to fail until %s", item))
  } else {
    testthat::fail(sprintf("passes, so the gap that %s fixes is gone: remove the gap marker", item))
  }
}
