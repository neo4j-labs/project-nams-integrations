mock_provider "google" {
  mock_data "google_project" {
    defaults = {
      number = "123456789012"
    }
  }
}

mock_provider "http" {
  mock_data "http" {
    defaults = {
      status_code   = 200
      response_body = "{\"spec\":{\"rules\":[{\"enforce\":false}]}}"
    }
  }
}

variables {
  project_id         = "nams-test"
  region             = "europe-west1"
  hostname           = "memory.example.com"
  image_repository   = "europe-west1-docker.pkg.dev/nams-test/nams"
  image_version      = "test"
  ops_db_uri         = "neo4j+s://ops.example.com"
  ops_db_password    = "unused"
  oidc_issuer        = "https://accounts.google.com"
  oidc_client_id     = "client"
  oidc_client_secret = "unused"
}

run "a_project_that_allows_the_services_setting_plans" {
  command = plan

  assert {
    condition     = length(data.http.invoker_iam_policy) == 1
    error_message = "The plan must read the project's effective run.managed.requireInvokerIam policy."
  }
}

run "an_enforced_policy_fails_the_plan" {
  command = plan

  override_data {
    target = data.http.invoker_iam_policy[0]
    values = {
      status_code   = 200
      response_body = "{\"spec\":{\"rules\":[{\"enforce\":true}]}}"
    }
  }

  expect_failures = [data.http.invoker_iam_policy]
}

run "a_policy_that_cannot_be_read_fails_the_plan" {
  command = plan

  override_data {
    target = data.http.invoker_iam_policy[0]
    values = {
      status_code   = 403
      response_body = "{}"
    }
  }

  expect_failures = [data.http.invoker_iam_policy]
}

run "the_check_can_be_turned_off" {
  command = plan

  variables {
    check_invoker_iam_policy = false
  }

  assert {
    condition     = length(data.http.invoker_iam_policy) == 0 && length(data.google_client_config.current) == 0
    error_message = "With the check off, the plan reads neither the policy nor an access token."
  }
}
