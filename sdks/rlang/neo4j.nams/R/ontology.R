#' @title OntologyClient — the ontologies that extraction validates against
#' @description Hosted service only: on the bridge transport each method stops
#'   with a `nams_rest_only_error` before any request. A schema is a list
#'   named as NAMS names its fields: `domain`, `entity_types`,
#'   `relationships` and `extraction_aliases`.
#' @export
OntologyClient <- R6::R6Class("OntologyClient",
  public = list(
    initialize = function(transport) {
      private$transport <- transport
    },

    # The system templates and the workspace's own ontologies.
    list = function() {
      result <- private$transport$request("list_ontologies", list())
      if (is.null(result)) list() else result
    },

    # One ontology, system or workspace-owned, with its version history.
    get = function(ontology_id) {
      private$transport$request("get_ontology", list(ontology_id = ontology_id))
    },

    # One revision of an ontology, with its document.
    get_version = function(ontology_id, revision) {
      private$transport$request("get_ontology_version", list(ontology_id = ontology_id, revision = revision))
    },

    # The active document and the version it is bound to, which can be older
    # than the ontology's latest revision.
    get_active = function() {
      private$transport$request("get_active_ontology", list())
    },

    # Copies a system template into a workspace-owned ontology, and returns
    # its first revision.
    clone_template = function(template_name) {
      private$transport$request("clone_ontology", list(template_name = template_name))
    },

    # NAMS takes the ontology's identity from `schema$domain`. `message` is a
    # commit-style note on the revision.
    create = function(schema, validation_mode = NULL, message = NULL) {
      private$transport$request("create_ontology", list(
        ontology = schema,
        validation_mode = validation_mode,
        message = message
      ))
    },

    # Stores `schema` as the next revision of a workspace-owned ontology.
    update = function(ontology_id, schema, validation_mode = NULL, message = NULL) {
      private$transport$request("update_ontology", list(
        ontology_id = ontology_id,
        ontology = schema,
        validation_mode = validation_mode,
        message = message
      ))
    },

    # Binds a version: extraction validates against it from now on.
    activate = function(version_id) {
      private$transport$request("activate_ontology", list(version_id = version_id))
    },

    delete = function(ontology_id) {
      private$transport$request("delete_ontology", list(ontology_id = ontology_id))
      invisible(NULL)
    },

    # Converts an Arrows, Neo4j Data Importer, RDF, GraphQL, Cypher, LinkML or
    # native document into a draft, which NAMS does not store; pass its
    # `document` to create(). Give `content`, or a `url` that NAMS fetches
    # (https only). `format` names the converter; NAMS detects it when NULL.
    import_document = function(content = NULL, url = NULL, format = NULL) {
      if (is.null(content) && is.null(url)) {
        stop(nams_condition("import_document: content or url is required", "nams_validation_error"))
      }
      private$transport$request("import_ontology", list(content = content, url = url, format = format))
    },

    diff = function(ontology_id, from_revision, to_revision) {
      private$transport$request("diff_ontology", list(
        ontology_id = ontology_id,
        from_revision = as.integer(from_revision),
        to_revision = as.integer(to_revision)
      ))
    },

    # Queues a migration that re-labels the entities of the graph, and returns
    # its job; poll get_migration() for its progress. Each type mapping is a
    # list of `from` and `to`, and optionally `match_by` and `to_pole`. A dry
    # run only counts.
    migrate = function(ontology_id, from_version_id, to_version_id, type_mappings,
                       dry_run = FALSE, batch_size = NULL, dedup_by_name = NULL) {
      private$transport$request("migrate_ontology", list(
        ontology_id = ontology_id,
        spec = list(
          from_version_id = from_version_id,
          to_version_id = to_version_id,
          type_mappings = type_mappings,
          batch_size = if (is.null(batch_size)) NULL else as.integer(batch_size),
          dry_run = isTRUE(dry_run),
          dedup_by_name = dedup_by_name
        )
      ))
    },

    get_migration = function(job_id) {
      private$transport$request("get_ontology_migration", list(job_id = job_id))
    },

    # The pending types that extraction met under the workspace's active
    # version, or with `ontology_id` under any version of that ontology, the
    # most often seen first. A pending type's `status` is pending, review,
    # rejected or mapped, as NAMS names it; a status that NAMS adds reads as
    # it is. A blank `ontology_id` stops with a `nams_validation_error` before
    # any request.
    list_pending_types = function(ontology_id = NULL) {
      # The transport reads an empty id as none, which would list the active
      # version's types instead.
      if (is.character(ontology_id) && length(ontology_id) == 1L && !nzchar(trimws(ontology_id))) {
        stop(nams_condition("list_pending_types: ontology_id must not be blank", "nams_validation_error"))
      }
      result <- private$transport$request("list_pending_types", list(ontology_id = ontology_id))
      if (is.null(result)) list() else result
    },

    # Maps a pending type to `target`, an entity type that the ontology
    # declares: NAMS stores a new revision with the type's label as an
    # extraction alias of `target`, and marks the type mapped. The revision is
    # not active until activate() binds it. A pending type that was not met
    # under a version of this ontology stops with NAMS's 404, a system
    # template with a `nams_forbidden_error`, and a target that the ontology
    # does not declare with a `nams_unprocessable_entity_error`.
    map_pending_type = function(ontology_id, pending_type_id, target) {
      private$transport$request("map_pending_type", list(
        ontology_id = ontology_id,
        pending_type_id = pending_type_id,
        target = target
      ))
    }
  ),

  private = list(transport = NULL)
)
