# The workspace a client acts on, sent as X-Workspace-Id.

workspace <- "6f1c2a7e-0d4b-4c8e-9a51-3b7d2e8f4c10"
no_conversations <- list(status = 200L, body = '{"conversations":[]}')

for (call in list(
  list(name = "connect", run = function(c) c$connect()),
  list(name = "list_conversations", run = function(c) c$short_term$list_conversations())
)) {
  test_that(sprintf("workspace_id is sent as X-Workspace-Id on %s", call$name), {
    stub <- reply_stub(no_conversations)
    client <- stub_client(stub, workspace_id = workspace)

    call$run(client)

    expect_equal(stub_workspaces(stub), workspace)
  })
}

test_that("the workspace is read from MEMORY_WORKSPACE_ID when workspace_id is NULL", {
  saved <- Sys.getenv("MEMORY_WORKSPACE_ID", unset = NA)
  on.exit(if (is.na(saved)) Sys.unsetenv("MEMORY_WORKSPACE_ID") else Sys.setenv(MEMORY_WORKSPACE_ID = saved))
  Sys.setenv(MEMORY_WORKSPACE_ID = workspace)
  stub <- reply_stub(no_conversations)
  client <- stub_client(stub)

  client$short_term$list_conversations()

  expect_equal(stub_workspaces(stub), workspace)
})

test_that("no X-Workspace-Id is sent without a workspace", {
  saved <- Sys.getenv("MEMORY_WORKSPACE_ID", unset = NA)
  on.exit(if (is.na(saved)) Sys.unsetenv("MEMORY_WORKSPACE_ID") else Sys.setenv(MEMORY_WORKSPACE_ID = saved))
  Sys.unsetenv("MEMORY_WORKSPACE_ID")
  stub <- reply_stub(no_conversations)
  client <- stub_client(stub)

  client$short_term$list_conversations()

  expect_equal(stub_workspaces(stub), "")
})

test_that("an X-Workspace-Id of headers wins over workspace_id", {
  stub <- reply_stub(no_conversations)
  client <- stub_client(stub, workspace_id = workspace, headers = list(`x-workspace-id` = "explicit"))

  client$short_term$list_conversations()

  expect_equal(stub_workspaces(stub), "explicit")
})

keys <- list(status = 200L, body = '{"keys":[],"id":"k1","label":"ci","token":"t","refresh_token":"r"}')
for (call in list(
  list(name = "list_api_keys", run = function(c) c$auth$list_api_keys()),
  list(name = "create_api_key", run = function(c) c$auth$create_api_key("ci", "admin")),
  list(name = "revoke_api_key", run = function(c) c$auth$revoke_api_key("k1")),
  list(name = "reveal_api_key", run = function(c) c$auth$reveal_api_key("k1")),
  list(name = "rotate_api_key", run = function(c) c$auth$rotate_api_key("k1")),
  list(name = "refresh_access_token", run = function(c) c$auth$refresh_access_token("r1"))
)) {
  test_that(sprintf("no X-Workspace-Id goes to the account-level route of %s", call$name), {
    stub <- reply_stub(keys)
    client <- stub_client(stub, workspace_id = workspace)

    call$run(client)

    expect_equal(stub_workspaces(stub), "")
  })
}

one_workspace <- list(status = 200L,
  body = '{"id":"w2","name":"travel","status":"active","workspaces":[],"invitations":[],"invitation":{"id":"i1"}}')
for (call in list(
  list(name = "workspace$create", run = function(c) c$workspace$create("travel")),
  list(name = "workspace$list", run = function(c) c$workspace$list()),
  list(name = "workspace$list_my_invitations", run = function(c) c$workspace$list_my_invitations()),
  list(name = "workspace$accept_invitation", run = function(c) c$workspace$accept_invitation("i1")),
  list(name = "workspace$decline_invitation", run = function(c) c$workspace$decline_invitation("i1")),
  list(name = "workspace$leave", run = function(c) c$workspace$leave("w2"))
)) {
  test_that(sprintf("no X-Workspace-Id goes to the account-level route of %s", call$name), {
    stub <- reply_stub(one_workspace)
    client <- stub_client(stub, workspace_id = workspace)

    call$run(client)

    expect_equal(stub_workspaces(stub), "")
  })
}

for (call in list(
  list(name = "workspace$get", run = function(c) c$workspace$get()),
  list(name = "workspace$provision", run = function(c) c$workspace$provision()),
  list(name = "workspace$get_resolution_config", run = function(c) c$workspace$get_resolution_config())
)) {
  test_that(sprintf("workspace_id is sent as X-Workspace-Id on %s, which acts on the workspace", call$name), {
    stub <- reply_stub(one_workspace)
    client <- stub_client(stub, workspace_id = workspace)

    call$run(client)

    expect_equal(stub_workspaces(stub), workspace)
  })
}

test_that("the bridge transport, which has no workspaces, sends no X-Workspace-Id", {
  stub <- reply_stub(list(status = 200L, body = "[]"))
  client <- MemoryClient$new(endpoint = stub$url(""), workspace_id = workspace)

  client$short_term$list_sessions()

  expect_equal(stub_workspaces(stub), "")
})

test_that("switch_database reads the 202 of a managed database that is still starting, which provision continues", {
  accepted <- paste0('{"mode":"managed","status":"provisioning","retry":true,',
                     '"message":"Switched to managed; the database is still starting. ',
                     'Call POST /v1/workspace/provision to continue."}')
  expect_equal(contract_validate_response("PUT /v1/workspace/database", 202L, accepted), character(0))
  stub <- reply_stub(list(status = 202L, body = accepted))
  client <- stub_client(stub)

  result <- client$workspace$switch_database("managed")

  expect_equal(result, list(mode = "managed", status = "provisioning", retry = TRUE,
                            message = "Switched to managed; the database is still starting. Call POST /v1/workspace/provision to continue."))
})
