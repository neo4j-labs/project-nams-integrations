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

test_that("the bridge transport, which has no workspaces, sends no X-Workspace-Id", {
  stub <- reply_stub(list(status = 200L, body = "[]"))
  client <- MemoryClient$new(endpoint = stub$url(""), workspace_id = workspace)

  client$short_term$list_sessions()

  expect_equal(stub_workspaces(stub), "")
})
