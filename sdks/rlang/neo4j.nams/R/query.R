#' @title QueryConsole — read-only Cypher query
#' @description Hosted service only. Executes read-only Cypher and returns
#'   one page `{ columns, rows, stats, offset, has_more, next_offset }` of up
#'   to 1000 rows from `offset`. NAMS runs the statement again for each page,
#'   so add ORDER BY for a stable order; read the next page from `next_offset`
#'   while `has_more` is TRUE. The offset is REST only: the bridge transport
#'   stops with a `nams_rest_only_error`, before any request.
#' @export
QueryConsole <- R6::R6Class("QueryConsole",
  public = list(
    initialize = function(transport) {
      private$transport <- transport
    },

    cypher = function(cypher, params = NULL, offset = NULL) {
      args <- list(cypher = cypher)
      # An empty R list serialises as a JSON array; the service needs an object.
      if (length(params) > 0) args$params <- params
      if (!is.null(offset)) args$offset <- as.integer(offset)
      result <- private$transport$request("cypher_query", args)
      list(
        columns = if (is.null(result$columns)) list() else result$columns,
        rows = if (is.null(result$rows)) list() else result$rows,
        stats = result$stats,
        offset = result$offset,
        has_more = result$has_more,
        next_offset = result$next_offset
      )
    }
  ),

  private = list(transport = NULL)
)
