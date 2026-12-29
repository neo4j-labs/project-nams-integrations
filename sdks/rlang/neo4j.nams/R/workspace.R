#' @title database_connection — an external Neo4j
#' @description The connection that `switch_database` and
#'   `test_database_connection` take. A `NULL` `database` is the instance's
#'   home database.
#' @param uri The Neo4j URI, such as `neo4j+s://<host>`.
#' @param username,password The credentials of the Neo4j user.
#' @param database The database's name, or `NULL`.
#' @return A named list without the `NULL` arguments.
#' @export
database_connection <- function(uri, username, password, database = NULL) {
  connection <- list(uri = uri, username = username, password = password, database = database)
  connection[!vapply(connection, is.null, logical(1))]
}

#' @title WorkspaceClient — workspace administration
#' @description Creating and provisioning workspaces, their members and
#'   invitations, their database, and their resolution and relations
#'   settings. Hosted service only: on the bridge transport each method stops
#'   with a `nams_rest_only_error` before any request. NAMS decides which
#'   credential may call each method. Most refuse an API key with 403 (a
#'   `nams_forbidden_error`) and need a user token, which the client sends
#'   where it sends an API key: `api_key`, or `token_provider`.
#' @export
WorkspaceClient <- R6::R6Class("WorkspaceClient",
  public = list(
    initialize = function(transport) {
      private$transport <- transport
    },

    #' @description
    #' Create a workspace, owned by the caller, with status `pending`. A managed
    #' workspace has no database until `provision()`. Needs a user token, an
    #' Admin API key or a Lifecycle API key. A Lifecycle API key must send
    #' `delete_after_minutes`: without it NAMS answers 400
    #' `invalid_delete_after_minutes` (a `nams_bad_request_error`). A self-hosted
    #' NAMS answers a deadline, and a Lifecycle API key, with 409
    #' `managed_provisioning_disabled` (a `nams_conflict_error`).
    #' @param name The workspace's name, unique per owner. A deleted workspace
    #'   keeps its own: NAMS answers 409 `name_taken` (a `nams_conflict_error`)
    #'   for a name that is in use or was.
    #' @param delete_after_minutes Makes the workspace temporary: once this many
    #'   minutes have passed, NAMS deletes it and its database, with no snapshot.
    #'   NAMS looks for such workspaces about once an hour, so one can live
    #'   longer. A whole number from 5 to 1440, or `NULL` for a workspace that
    #'   stays. Another value stops with a `nams_validation_error` before any
    #'   request.
    #' @return The workspace's `id`, `name`, `status` and, with a deadline,
    #'   `delete_at`, the time from which NAMS deletes it.
    create = function(name, delete_after_minutes = NULL) {
      private$transport$request("create_workspace", list(name = name, delete_after_minutes = delete_after_minutes))
    },

    # The workspaces that the caller is a member of, with the caller's role. A
    # Workspace API key sees only its own workspace.
    list = function() {
      private$transport$request("list_workspaces", list())
    },

    # The client's workspace. Needs a user token or an Admin API key.
    get = function() {
      private$transport$request("get_workspace", list())
    },

    # Needs a user token of an owner or admin.
    rename = function(name) {
      private$transport$request("rename_workspace", list(name = name))
      invisible(NULL)
    },

    #' @description
    #' Delete the client's workspace, and a managed database with it,
    #' permanently, and revoke the API keys bound to it. NAMS keeps a user's last
    #' workspace. Needs a user token of an owner, or an API key of one: the key
    #' that created the workspace, or a key rotated from it. An Admin API key
    #' also deletes a workspace that has no creating key on record, such as one
    #' that a user made.
    #' @return `NULL`, invisibly.
    delete = function() {
      private$transport$request("delete_workspace", list())
      invisible(NULL)
    },

    #' @description
    #' Create the workspace's managed database, and answer once it serves. A
    #' self-hosted NAMS has no managed database, and answers 409
    #' `managed_provisioning_disabled` (a `nams_conflict_error`). Needs a user
    #' token or an Admin API key of an owner or admin; a Workspace API key
    #' created with `allow_provision`; or the Lifecycle API key that created the
    #' workspace, or a key rotated from it. A Workspace or Lifecycle API key
    #' cannot choose a snapshot.
    #' @param restore_from_archive A snapshot id from `list_archives()`, restored
    #'   into the new database, or `NULL`.
    #' @return The database's `status`. When it is still starting, `retry` is
    #'   `TRUE`: call again, and that call continues.
    provision = function(restore_from_archive = NULL) {
      private$transport$request("provision_workspace", list(restore_from_archive = restore_from_archive))
    },

    #' @description
    #' Bring back a workspace whose database failed or was deleted for
    #' inactivity, as `provision()` does. A Workspace or Lifecycle API key
    #' restores the newest snapshot, and cannot choose one.
    #' @param restore_from_archive A snapshot id from `list_archives()`, restored
    #'   into the new database, or `NULL`.
    #' @return As `provision()`.
    reprovision = function(restore_from_archive = NULL) {
      private$transport$request("reprovision_workspace", list(restore_from_archive = restore_from_archive))
    },

    # The snapshots that provision() can restore, newest first. Needs a user
    # token or an Admin API key.
    list_archives = function() {
      private$transport$request("list_workspace_archives", list())
    },

    # Needs a user token or an Admin API key.
    list_members = function() {
      private$transport$request("list_workspace_members", list())
    },

    # Invites a user by `email` or by `user_id`, or gives a member a new role:
    # "admin", "developer" or "viewer". A user becomes a member only by
    # accepting. Needs a user token of an owner or admin. On the REST
    # transport, a call with neither or both stops with a
    # nams_validation_error before any request.
    invite_member = function(role, email = NULL, user_id = NULL) {
      private$transport$request("invite_workspace_member", list(role = role, email = email, user_id = user_id))
    },

    # Needs a user token of an owner or admin.
    remove_member = function(user_id) {
      private$transport$request("remove_workspace_member", list(user_id = as.character(user_id)))
      invisible(NULL)
    },

    # The workspace's open invitations, newest first. Needs a user token of an
    # owner or admin.
    list_invitations = function() {
      private$transport$request("list_workspace_invitations", list())
    },

    # Closes a pending invitation. Needs a user token of an owner or admin.
    revoke_invitation = function(invitation_id) {
      private$transport$request("revoke_workspace_invitation", list(invitation_id = as.character(invitation_id)))
      invisible(NULL)
    },

    # The invitations that the caller can accept. An API key lists those of
    # its owner.
    list_my_invitations = function() {
      private$transport$request("list_my_invitations", list())
    },

    # Joins the workspace of an invitation addressed to the caller. Needs a
    # user token.
    accept_invitation = function(invitation_id) {
      private$transport$request("accept_invitation", list(invitation_id = as.character(invitation_id)))
    },

    # Closes an invitation addressed to the caller. Needs a user token.
    decline_invitation = function(invitation_id) {
      private$transport$request("decline_invitation", list(invitation_id = as.character(invitation_id)))
      invisible(NULL)
    },

    # Needs a user token. NAMS keeps a workspace's last owner.
    leave = function(workspace_id) {
      private$transport$request("leave_workspace", list(workspace_id = as.character(workspace_id)))
      invisible(NULL)
    },

    # The workspace's database mode and connection, without the password.
    # Needs a user token or an Admin API key.
    get_database = function() {
      private$transport$request("get_workspace_database", list())
    },

    # Switches between "managed" and "external", a database_connection().
    # NAMS tests an external one before it switches, and copies no data. When
    # a managed database is still starting, the result has retry: the
    # workspace is managed, and provision() continues the work. A self-hosted
    # NAMS answers a switch to managed with 409 managed_provisioning_disabled. Needs a user token of an owner or admin.
    # On the REST transport, a switch to external without `connection` stops
    # with a nams_validation_error before any request.
    switch_database = function(mode, connection = NULL) {
      private$transport$request("switch_workspace_database", list(mode = mode, connection = connection))
    },

    # Tests a database_connection() without storing anything. Needs a user
    # token of an owner or admin.
    test_database_connection = function(connection) {
      private$transport$request("test_workspace_database_connection", connection)
    },

    # The workspace's database with its password. NAMS audits each call. The
    # client never logs a response body, and keeps no copy: do not log the
    # result. Needs a user token of an owner or admin.
    reveal_database_credentials = function() {
      private$transport$request("reveal_workspace_database_credentials", list())
    },

    # The workspace's entity-resolution thresholds, or NAMS's defaults.
    get_resolution_config = function() {
      private$transport$request("get_resolution_config", list())
    },

    # Sets the thresholds from `config`, a named list as
    # get_resolution_config() returns it. A field left out takes NAMS's
    # default, not its stored value. NAMS corrects a combination that cannot
    # work, and returns what it stored. Needs a user token of an owner or
    # admin.
    set_resolution_config = function(config) {
      private$transport$request("set_resolution_config", config)
    },

    # The workspace's typed-relation allowlist, or NAMS's defaults, with what
    # the active ontology adds.
    get_relations_config = function() {
      private$transport$request("get_relations_config", list())
    },

    # Sets the allowlist from `config`, a named list as get_relations_config()
    # returns it. A field left out takes NAMS's default, not its stored value;
    # ontology_types and effective_allowed_types are not sent. Needs a user
    # token of an owner or admin.
    set_relations_config = function(config) {
      params <- config
      if (!is.null(params$allowed_types)) params$allowed_types <- as.list(as.character(params$allowed_types))
      if (!is.null(params$custom_descriptions)) params$custom_descriptions <- as.list(params$custom_descriptions)
      private$transport$request("set_relations_config", params)
    }
  ),

  private = list(transport = NULL)
)
