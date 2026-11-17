#' @title AuthClient — API key & OAuth refresh management
#' @description Hosted service only. The key methods accept a user token or
#'   an admin key: NAMS answers a workspace key or an MCP OAuth token with 403
#'   (a `nams_forbidden_error`).
#' @export
AuthClient <- R6::R6Class("AuthClient",
  public = list(
    initialize = function(transport) {
      private$transport <- transport
    },

    # The caller's API keys, of every workspace, without their plaintext.
    list_api_keys = function() {
      result <- private$transport$request("list_api_keys", list())
      if (is.null(result)) list() else result
    },

    # NAMS sets the key's scopes from `category`, "workspace" or "admin". A
    # workspace key needs `workspace_id`; NAMS refuses `workspace_id` and
    # `allow_provision` for an admin key. `allow_provision` lets a workspace
    # key provision its workspace's managed database.
    create_api_key = function(label, category, workspace_id = NULL, allow_provision = NULL) {
      private$transport$request("create_api_key", list(
        label = label,
        category = category,
        workspace_id = workspace_id,
        allow_provision = allow_provision
      ))
    },

    revoke_api_key = function(key_id) {
      private$transport$request("revoke_api_key", list(
        key_id = as.character(key_id)
      ))
      invisible(NULL)
    },

    # Mints a key with the label and scopes of `key_id`, revokes `key_id`, and
    # returns the new key with its plaintext.
    rotate_api_key = function(key_id) {
      private$transport$request("rotate_api_key", list(
        key_id = as.character(key_id)
      ))
    },

    reveal_api_key = function(key_id) {
      private$transport$request("reveal_api_key", list(
        key_id = as.character(key_id)
      ))
    },

    # Returns access_token and refresh_token; expires_in is NULL on REST, as
    # NAMS does not send it. A refresh token that NAMS refuses, such as one
    # from an MCP OAuth grant, signals a nams_authentication_error.
    refresh_access_token = function(refresh_token) {
      private$transport$request("refresh_access_token", list(
        refresh_token = refresh_token
      ))
    }
  ),

  private = list(transport = NULL)
)
