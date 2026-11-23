#' @title ReviewsClient — the entity-resolution review queue
#' @description The pairs of entities that NAMS's resolver found alike but not
#'   alike enough to merge on its own. Hosted service only: on the bridge
#'   transport each method stops with a `nams_rest_only_error` before any
#'   request. The queue spans every user's memory in the workspace, and lists
#'   a pending pair only while its two entities share a neighbouring entity.
#'   Each result names its fields in snake_case, in the order that NAMS sent
#'   them.
#' @export
ReviewsClient <- R6::R6Class("ReviewsClient",
  public = list(
    initialize = function(transport) {
      private$transport <- transport
    },

    # One page of the review queue: `pairs` and `truncated`, set when NAMS
    # returned as many pairs as the limit (50 when none is given). `status` is
    # "pending" (NAMS's default), "decided" or "skipped"; `band`
    # ("type_conflict" or "similarity") keeps one band of the pending queue,
    # and NAMS ignores it for decided and skipped pairs. `limit` is 1 to 200.
    # Needs the entities:read scope.
    list = function(status = NULL, band = NULL, limit = NULL, offset = NULL) {
      private$transport$request("list_reviews", list(
        status = status,
        band = band,
        limit = if (is.null(limit)) NULL else as.integer(limit),
        offset = if (is.null(offset)) NULL else as.integer(offset)
      ))
    },

    # The queue's counts, its most frequent type conflicts and its confidence
    # distribution. Needs the entities:read scope.
    get_stats = function() {
      private$transport$request("get_review_stats", list())
    },

    # Decides the pending pair source_id → target_id. `action` is "confirm"
    # (merge the source into the target), "merge_into" (merge it into
    # `merge_into` instead), "reject" or "skip" (take it out of the queue
    # without a decision, with `skip_reason`). `resolved_type`, with a confirm
    # or a merge_into onto the target, is the type that the merged entity
    # gets: the source's or the target's. A merge moves the source's other
    # pending pairs onto the entity it was merged into. NAMS answers HTTP 409
    # for a pair that is not pending, and 422 (cross_user_merge) for a merge
    # of two users' entities. Needs the entities:write scope.
    decide = function(source_id, target_id, action, merge_into = NULL, resolved_type = NULL,
                      skip_reason = NULL) {
      private$transport$request("decide_review", list(
        pair_id = review_pair_id(source_id, target_id),
        source_id = as.character(source_id),
        target_id = as.character(target_id),
        action = action,
        merge_into = merge_into,
        resolved_type = resolved_type,
        skip_reason = skip_reason
      ))
    },

    # Puts the pair source_id → target_id back in the queue, reversing its
    # merge and any type it set; a pending pair stays as it is. NAMS answers
    # HTTP 404 for a pair it does not have, and 409 when the source has since
    # been merged into another entity or the target's type has changed. Needs
    # the entities:write scope.
    reopen = function(source_id, target_id) {
      private$transport$request("reopen_review", list(
        pair_id = review_pair_id(source_id, target_id),
        source_id = as.character(source_id),
        target_id = as.character(target_id)
      ))
    }
  ),
  private = list(
    transport = NULL
  )
)

# The id that NAMS names the pair source_id → target_id by: the first 8 bytes
# of sha256 of "<source_id>→<target_id>", in hex.
review_pair_id <- function(source_id, target_id) {
  text <- enc2utf8(paste0(source_id, "\u2192", target_id))
  paste(as.character(openssl::sha256(charToRaw(text))[1:8]), collapse = "")
}
