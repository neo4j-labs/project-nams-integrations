#' @title AuthClient — API key & OAuth refresh management
#' @description Hosted service only: on the bridge transport each method stops
#'   with a `nams_rest_only_error` before any request. NAMS decides which
#'   credential may call each key method, and refuses another with 403 (a
#'   `nams_forbidden_error`). A user token may call them all; a Workspace API
#'   key or an MCP OAuth token, none.
#' @export
AuthClient <- R6::R6Class("AuthClient",
  public = list(
    initialize = function(transport) {
      private$transport <- transport
    },

    #' @description
    #' The caller's API keys, of every workspace, without their plaintext.
    #' Needs a user token or an Admin API key.
    #' @return A list of keys.
    list_api_keys = function() {
      result <- private$transport$request("list_api_keys", list())
      if (is.null(result)) list() else result
    },

    #' @description
    #' Create an API key. NAMS sets its scopes from `category`. Needs a user
    #' token, or an Admin API key that does not expire before the new key: for
    #' a later expiry NAMS answers 400 `invalid_expires_in_minutes` (a
    #' `nams_bad_request_error`). A Lifecycle API key creates only workspace
    #' keys, for workspaces that it created.
    #' @param label The key's label.
    #' @param category The kind of the key. A `"workspace"` key is bound to one
    #'   workspace; an `"admin"` key acts on the whole account; a `"lifecycle"`
    #'   key creates, provisions and deletes workspaces, and creates workspace
    #'   keys for them, but reads and writes no memory.
    #' @param workspace_id The workspace of a workspace key, which needs one;
    #'   NAMS refuses it for another key.
    #' @param allow_provision Lets a workspace key provision its workspace's
    #'   managed database; NAMS refuses it for another key.
    #' @param expires_in_minutes The key's lifetime, a whole number from 5 to
    #'   1440, or `NULL` for 90 days. Another value stops with a
    #'   `nams_validation_error` before any request.
    #' @return The key, with its plaintext in `key` and its expiry in
    #'   `expires_at`.
    create_api_key = function(label, category, workspace_id = NULL, allow_provision = NULL,
                              expires_in_minutes = NULL) {
      private$transport$request("create_api_key", list(
        label = label,
        category = category,
        workspace_id = workspace_id,
        allow_provision = allow_provision,
        expires_in_minutes = expires_in_minutes
      ))
    },

    #' @description
    #' Revoke an API key. Needs a user token or an Admin API key.
    #' @param key_id The id of the key.
    #' @return `NULL`, invisibly.
    revoke_api_key = function(key_id) {
      private$transport$request("revoke_api_key", list(
        key_id = as.character(key_id)
      ))
      invisible(NULL)
    },

    #' @description
    #' Mint a key with the label and scopes of `key_id`, and its lifetime from
    #' the start, and revoke `key_id`. Needs a user token: no API key can
    #' rotate a key, itself included.
    #' @param key_id The id of the key to replace.
    #' @return The new key, with its plaintext in `key` and its expiry in
    #'   `expires_at`.
    rotate_api_key = function(key_id) {
      private$transport$request("rotate_api_key", list(
        key_id = as.character(key_id)
      ))
    },

    #' @description
    #' The plaintext of a stored API key. Needs a user token, or an Admin API
    #' key that reveals itself.
    #' @param key_id The id of the key.
    #' @return The key's `id` and its plaintext in `key`.
    reveal_api_key = function(key_id) {
      private$transport$request("reveal_api_key", list(
        key_id = as.character(key_id)
      ))
    },

    #' @description
    #' Exchange a refresh token for a new pair of tokens. A refresh token that
    #' NAMS refuses, such as one from an MCP OAuth grant, stops with a
    #' `nams_authentication_error`.
    #' @param refresh_token The refresh token.
    #' @return A list of `access_token` and `refresh_token`; `expires_in` is
    #'   `NULL` on REST, as NAMS does not send it.
    refresh_access_token = function(refresh_token) {
      private$transport$request("refresh_access_token", list(
        refresh_token = refresh_token
      ))
    }
  ),

  private = list(transport = NULL)
)
