#' @title bulk_entity — an entity of a bulk add
#' @description An entity that `bulk_add_entities` takes. `properties` are
#'   its typed property values, strings only; a `NULL` `user_id` shares it.
#' @param name The entity's name.
#' @param type The entity's type, as the active ontology names it.
#' @param description A description of the entity, or `NULL`.
#' @param properties A named list of strings, or `NULL`.
#' @param user_id The user the entity belongs to, or `NULL`.
#' @return A named list without the `NULL` arguments.
#' @export
bulk_entity <- function(name, type, description = NULL, properties = NULL, user_id = NULL) {
  entity <- list(name = name, type = type, description = description, properties = properties, user_id = user_id)
  entity[!vapply(entity, is.null, logical(1))]
}

#' @title bulk_relationship — a relationship of a bulk add
#' @description A relationship that `bulk_add_relationships` takes. A `NULL`
#'   `confidence` leaves NAMS's 1; another is above 0 and at most 1.
#' @param source_id,target_id The ids of the entities that the relationship
#'   joins.
#' @param relationship_type The relationship's type.
#' @param confidence A number above 0 and at most 1, or `NULL`.
#' @param properties A named list of strings, or `NULL`.
#' @param user_id The user the relationship belongs to, or `NULL`.
#' @return A named list without the `NULL` arguments.
#' @export
bulk_relationship <- function(source_id, target_id, relationship_type, confidence = NULL, properties = NULL,
                             user_id = NULL) {
  relationship <- list(source_id = source_id, target_id = target_id, relationship_type = relationship_type,
                       confidence = confidence, properties = properties, user_id = user_id)
  relationship[!vapply(relationship, is.null, logical(1))]
}

# NAMS stores entity properties as strings.
string_properties <- function(method, properties) {
  for (key in names(properties)) {
    value <- properties[[key]]
    if (!is.character(value) || length(value) != 1L || is.na(value)) {
      stop(nams_condition(sprintf('%s: property "%s" must be a string', method, key), "nams_validation_error"))
    }
  }
  properties
}

# A time bound as RFC 3339 in UTC, which NAMS reads with Cypher datetime().
time_param <- function(method, name, value) {
  if (is.null(value)) return(NULL)
  if (!inherits(value, "POSIXct") || length(value) != 1L || is.na(value)) {
    stop(nams_condition(sprintf("%s: %s must be a POSIXct time", method, name), "nams_validation_error"))
  }
  seconds <- as.numeric(value)
  whole <- floor(seconds)
  micros <- round((seconds - whole) * 1e6)
  if (micros == 1e6) {
    whole <- whole + 1
    micros <- 0
  }
  stamp <- format(as.POSIXct(whole, origin = "1970-01-01", tz = "UTC"), "%Y-%m-%dT%H:%M:%S", tz = "UTC")
  fraction <- if (micros > 0) sub("0+$", "", sprintf(".%06d", as.integer(micros))) else ""
  paste0(stamp, fraction, "Z")
}

# NAMS refuses a confidence of 0 or below or above 1, and JSON cannot carry NaN
# or an infinity.
relationship_confidence <- function(method, confidence) {
  if (is.null(confidence)) return(NULL)
  if (!is.numeric(confidence) || length(confidence) != 1L || !is.finite(confidence) ||
      confidence <= 0 || confidence > 1) {
    stop(nams_condition(sprintf("%s: confidence must be above 0 and at most 1", method),
                        "nams_validation_error"))
  }
  confidence
}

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
    # properties (REST only) are the entity's typed property values, strings
    # only, sent with their keys as written.
    # With user_id (REST only), the entity belongs to that user's memory and
    # resolves only against it; without, it is shared.
    add_entity = function(name, entity_type, description = NULL, properties = NULL, user_id = NULL) {
      result <- private$transport$request("add_entity", list(
        name = name,
        entity_type = entity_type,
        type = entity_type,
        description = description,
        properties = string_properties("add_entity", properties),
        user_id = user_param("add_entity", user_id)
      ))
      if (!identical(result$resolution, "merged")) return(parse_entity(result))

      merged_into <- if (is.null(result$merged_into) || !nzchar(result$merged_into)) result$id else result$merged_into
      resolution <- list(outcome = "merged", merged_into = merged_into, confidence = result$confidence)
      entity <- tryCatch(self$get_entity(merged_into, user_id = user_id), nams_transport_error = function(e) {
        if (!identical(e$status, 404L)) stop(e)
        parse_entity(list(id = merged_into, name = name, type = entity_type, user_id = user_id))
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

    # type (REST only) keeps the matches of that type. With user_id (REST
    # only), only that user's entities, so shared ones are left out; without,
    # every user's and the shared ones.
    search_entities = function(query, limit = 10L, type = NULL, user_id = NULL) {
      result <- private$transport$request("search_entities", list(
        query = query,
        limit = as.integer(limit),
        type = type,
        user_id = user_param("search_entities", user_id)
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

    # type (REST only) keeps the matches of that type, and user_id (REST only)
    # those of that user's memory.
    get_entity_by_name = function(name, type = NULL, user_id = NULL) {
      result <- private$transport$request("get_entity_by_name", list(
        name = name,
        type = type,
        user_id = user_param("get_entity_by_name", user_id)
      ))
      if (is.null(result)) return(NULL)
      parse_entity(result)
    },

    # The entities that relationships between entities reach from entity_id,
    # in both directions, up to depth hops. NAMS returns them nearest first,
    # each with its hops, at most limit of them (50 by default, 200 at most),
    # and truncated is TRUE when it reached more. The REST transport refuses a
    # depth outside 1 to 3. With user_id (REST only), only that user's memory:
    # an entity outside it fails with NAMS's 404. limit is REST only.
    get_related_entities = function(entity_id, relationship_type = NULL, depth = 1L, limit = NULL,
                                    user_id = NULL) {
      result <- private$transport$request("get_related_entities", list(
        entity_id = as.character(entity_id),
        relationship_type = relationship_type,
        depth = as.integer(depth),
        limit = if (!is.null(limit)) as.integer(limit) else NULL,
        user_id = user_param("get_related_entities", user_id)
      ))
      parse_related_entity_list(result)
    },

    # confidence (REST only) is from above 0 to 1, and NAMS takes 1 when it is
    # NULL; one of 0 or below or above 1, NaN or an infinity is refused before
    # any request. With user_id (REST only), both entities must belong
    # to that user's memory; without, both to one user's, or both shared.
    add_relationship = function(source_id, target_id, relationship_type, properties = NULL, confidence = NULL,
                                user_id = NULL) {
      result <- private$transport$request("add_relationship", list(
        source_id = as.character(source_id),
        target_id = as.character(target_id),
        relationship_type = relationship_type,
        confidence = relationship_confidence("add_relationship", confidence),
        properties = properties,
        user_id = user_param("add_relationship", user_id)
      ))
      parse_relationship(result)
    },

    # Creates the bulk_entity() items in one request, in order: each one is
    # resolved against those before it, so a duplicate in the list merges. An
    # entity that NAMS does not write has its error in its result, and the
    # others are written. NAMS takes at most 100 entities per call, and refuses
    # a longer or empty list with its 400. REST only.
    bulk_add_entities = function(entities) {
      items <- lapply(entities, function(e) list(
        name = e$name,
        type = e$type,
        description = e$description,
        properties = string_properties("bulk_add_entities", e$properties),
        user_id = user_param("bulk_add_entities", e$user_id)
      ))
      private$transport$request("bulk_add_entities", list(entities = items))
    },

    # Creates the bulk_relationship() items in one request. A relationship that
    # NAMS does not write has its error in its result, and the others are
    # written. NAMS takes at most 100 relationships per call, and refuses a
    # longer or empty list with its 400. A confidence that add_relationship
    # refuses stops the whole call, before any request. REST only.
    bulk_add_relationships = function(relationships) {
      items <- lapply(relationships, function(r) list(
        source_id = as.character(r$source_id),
        target_id = as.character(r$target_id),
        relationship_type = r$relationship_type,
        confidence = relationship_confidence("bulk_add_relationships", r$confidence),
        properties = r$properties,
        user_id = user_param("bulk_add_relationships", r$user_id)
      ))
      result <- private$transport$request("bulk_add_relationships", list(relationships = items))
      # NAMS leaves created out for a relationship that it did not create.
      result$results <- lapply(result$results, function(item) {
        if (is.null(item$created)) item$created <- FALSE
        item
      })
      result
    },

    # The neighbourhood of a node of any memory label, up to depth hops (1 to
    # 3; NAMS walks 1 when it is NULL): its new neighbours, and the
    # relationships among them, the node and loaded_ids, with truncated, total
    # and shown. NAMS returns 200 new neighbours at most, and takes 1000
    # loaded_ids at most. With user_id, only that user's memory. REST only.
    expand_graph = function(node_id, loaded_ids = NULL, depth = NULL, user_id = NULL) {
      # Built first, so that a blank user is refused before the bridge refuses the method.
      params <- list(
        node_id = as.character(node_id),
        loaded_ids = as.list(as.character(loaded_ids)),
        depth = if (!is.null(depth)) as.integer(depth) else NULL,
        user_id = user_param("expand_graph", user_id)
      )
      private$transport$request("expand_graph", params)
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

    # One page of entities, most recently updated first unless sort ("name",
    # "type", "confidence" or "updatedAt") and order ("asc" or "desc") say
    # otherwise, leaving out those merged into another. NAMS returns at most
    # limit of them (50 by default, 200 at most); pass the page's next_cursor
    # as cursor to read the next one, with the same sort, order and filters.
    # from and to, POSIXct times, keep the entities created at or after, and at
    # or before, them. With user_id, only that user's entities. All but type
    # and limit are REST only.
    list_entities = function(type = NULL, limit = NULL, user_id = NULL, sort = NULL, order = NULL,
                             cursor = NULL, from = NULL, to = NULL) {
      result <- private$transport$request("list_entities", list(
        type = type,
        limit = if (!is.null(limit)) as.integer(limit) else NULL,
        user_id = user_param("list_entities", user_id),
        sort = sort,
        order = order,
        cursor = cursor,
        from = time_param("list_entities", "from", from),
        to = time_param("list_entities", "to", to)
      ))
      parse_entity_page(result)
    },

    # With user_id (REST only), an entity outside that user's memory is not
    # found.
    get_entity = function(entity_id, user_id = NULL) {
      result <- private$transport$request("get_entity", list(
        entity_id = as.character(entity_id),
        user_id = user_param("get_entity", user_id)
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

    # With user_id (REST only), an entity outside that user's memory has no
    # history, and only that user's conversations are read.
    get_entity_history = function(entity_id, user_id = NULL) {
      result <- private$transport$request("get_entity_history", list(
        entity_id = as.character(entity_id),
        user_id = user_param("get_entity_history", user_id)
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

    # The number of entities, leaving out those merged into another; with
    # user_id, only that user's. REST only.
    count_entities = function(user_id = NULL) {
      params <- list(user_id = user_param("count_entities", user_id))
      result <- private$transport$request("count_entities", params)
      as.integer(result$count)
    },

    # NAMS returns at most limit nodes (250 by default, 1000 at most), the most
    # recently updated; truncated tells that the graph may have more. With
    # user_id, only that user's entities and the relationships among them;
    # type keeps the entities of one type ("__other__": those whose type the
    # active ontology does not declare), and from and to are read as in
    # list_entities. Every argument is REST only.
    get_entity_graph = function(limit = NULL, user_id = NULL, type = NULL, from = NULL, to = NULL) {
      params <- list(
        limit = if (is.null(limit)) NULL else as.integer(limit),
        user_id = user_param("get_entity_graph", user_id),
        type = type,
        from = time_param("get_entity_graph", "from", from),
        to = time_param("get_entity_graph", "to", to)
      )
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
