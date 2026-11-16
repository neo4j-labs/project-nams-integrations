mock_provider "google" {
  mock_data "google_project" {
    defaults = {
      number = "123456789012"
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

  check_invoker_iam_policy = false
  secret_version           = 2
}

run "rotation_keeps_the_credential_encryption_key" {
  command = plan

  assert {
    condition     = tonumber(google_secret_manager_secret_version.wo["credential-encryption-key"].secret_data_wo_version) == 1
    error_message = "credential-encryption-key decrypts every stored workspace-database password, so secret_version must not rewrite it."
  }

  assert {
    condition     = tonumber(google_secret_manager_secret_version.wo["jwt-private-key"].secret_data_wo_version) == 2
    error_message = "secret_version must still rotate the other generated keys."
  }
}
