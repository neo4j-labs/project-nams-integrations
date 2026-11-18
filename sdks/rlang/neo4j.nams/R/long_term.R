#' @title Long-Term Memory Client
#' @description Manages entities, preferences, facts, relationships, and the
#'   hosted graph operations.
#' @export
LongTermMemory <- R6::R6Class("LongTermMemory",
  public = list(
    initialize = function(transport) {
      private$transport <- transport
    },

    # When NAMS merges the name onto an existing entity, returns that entity,
    # read with get_entity, with `resolution` (outcome, merged_into,
    # confidence); when that entity is gone, the name and type sent, under its
    # id.
    add_entity = function(name, entity_type, description = NULL) {
      result <- private$transport$request("add_entity", list(
        name = name,
        entity_type = entity_type,
        type = entity_type,
        description = description
      ))
      if (!identical(result$resolution, "merged")) return(parse_entity(result))

      merged_into <- if (is.null(result$merged_into) || !nzchar(result$merged_into)) result$id else result$merged_into
      resolution <- list(outcome = "merged", merged_into = merged_into, confidence = result$confidence)
      entity <- tryCatch(self$get_entity(merged_into), nams_transport_error = function(e) {
        if (!identical(e$status, 404L)) stop(e)
        parse_entity(list(id = merged_into, name = name, type = entity_type))
      })
      entity$resolution <- resolution
      entity
    },

    add_preference = function(category, preference, context = NULL) {
      result <- private$transport$request("add_preference", list(
        category = category,
        preference = preference,
        context = context
      ))
      parse_preference(result)
    },

    add_fact = function(subject, predicate, obj) {
      result <- private$transport$request("add_fact", list(
        subject = subject,
        predicate = predicate,
        obj = obj
      ))
      parse_fact(result)
    },

    search_entities = function(query, limit = 10L, type = NULL) {
      result <- private$transport$request("search_entities", list(
        query = query,
        limit = as.integer(limit),
        type = type
      ))
      if (is.null(result)) return(list())
      lapply(result, parse_entity)
    },

    search_preferences = function(query, category = NULL, limit = 10L) {
      result <- private$transport$request("search_preferences", list(
        query = query,
        category = category,
        limit = as.integer(limit)
      ))
      if (is.null(result)) return(list())
      lapply(result, parse_preference)
    },

    get_entity_by_name = function(name) {
      result <- private$transport$request("get_entity_by_name", list(name = name))
      if (is.null(result)) return(NULL)
      parse_entity(result)
    },

    get_related_entities = function(entity_id, relationship_type = NULL, depth = 1L) {
      result <- private$transport$request("get_related_entities", list(
        entity_id = as.character(entity_id),
        relationship_type = relationship_type,
        depth = as.integer(depth)
      ))
      if (is.null(result)) return(list())
      lapply(result, parse_entity)
    },

    add_relationship = function(source_id, target_id, relationship_type, properties = NULL) {
      result <- private$transport$request("add_relationship", list(
        source_id = as.character(source_id),
        target_id = as.character(target_id),
        relationship_type = relationship_type,
        properties = properties
      ))
      parse_relationship(result)
    },

    # Merges source_id into target_id, and returns the entity that remains.
    #
    # On the REST transport this is two requests when canonical_name is given:
    # the merge, then a PUT that names the entity that remains. NAMS may
    # resolve the target to its canonical entity, which is then the entity
    # that remains and gets the name. When the PUT fails, the merge has
    # happened, and the call stops with the error of the PUT.
    merge_duplicate_entities = function(source_id, target_id, canonical_name = NULL) {
      result <- private$transport$request("merge_duplicate_entities", list(
        source_id = as.character(source_id),
        target_id = as.character(target_id),
        canonical_name = canonical_name
      ))
      parse_entity(result)
    },

    # ---- Volume 5 / hosted-native ----------------------------------------

    # Entities, most recently updated first. NAMS returns at most limit of them
    # (50 by default, 200 at most) and has no cursor; truncated tells that there
    # may be more.
    list_entities = function(type = NULL, limit = NULL) {
      result <- private$transport$request("list_entities", list(
        type = type,
        limit = if (!is.null(limit)) as.integer(limit) else NULL
      ))
      parse_entity_list(result)
    },

    get_entity = function(entity_id) {
      result <- private$transport$request("get_entity", list(
        entity_id = as.character(entity_id)
      ))
      parse_entity(result)
    },

    # Updates an entity's name and/or description, and returns it as it is
    # after the update.
    update_entity = function(entity_id, name = NULL, description = NULL) {
      result <- private$transport$request("update_entity", list(
        entity_id = as.character(entity_id),
        name = name,
        description = description
      ))
      parse_entity(result)
    },

    delete_entity = function(entity_id) {
      private$transport$request("delete_entity", list(
        entity_id = as.character(entity_id)
      ))
      invisible(NULL)
    },

    set_entity_feedback = function(entity_id, user_score, confirmed) {
      result <- private$transport$request("set_entity_feedback", list(
        entity_id = as.character(entity_id),
        user_score = as.numeric(user_score),
        confirmed = isTRUE(confirmed)
      ))
      list(id = result$id, updated = isTRUE(result$updated))
    },

    get_entity_history = function(entity_id) {
      result <- private$transport$request("get_entity_history", list(
        entity_id = as.character(entity_id)
      ))
      parse_entity_history(result)
    },

    merge_entities = function(source_id, target_id) {
      result <- private$transport$request("merge_entities", list(
        source_id = as.character(source_id),
        target_id = as.character(target_id)
      ))
      list(
        source_id = result$source_id,
        target_id = result$target_id,
        status = result$status
      )
    },

    # NAMS returns at most limit nodes (250 by default, 1000 at most);
    # truncated tells that the graph may have more.
    get_entity_graph = function(limit = NULL) {
      params <- if (is.null(limit)) NULL else list(limit = as.integer(limit))
      result <- private$transport$request("get_entity_graph", params)
      list(
        nodes = if (is.null(result$nodes)) list() else result$nodes,
        edges = if (is.null(result$edges)) list() else result$edges,
        truncated = result$truncated
      )
    }
  ),

  private = list(transport = NULL)
)
