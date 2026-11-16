mock_provider "google" {
  override_during = plan

  mock_data "google_project" {
    defaults = {
      number = "123456789012"
    }
  }

  mock_data "google_dns_managed_zone" {
    defaults = {
      dns_name = "example.com."
    }
  }

  mock_resource "google_compute_global_address" {
    defaults = {
      address = "203.0.113.10"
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
}

run "a_dns_zone_points_the_hostname_at_the_load_balancer" {
  command = plan

  variables {
    dns_zone = "example"
  }

  assert {
    condition = (
      google_dns_record_set.lb[0].name == "memory.example.com." &&
      google_dns_record_set.lb[0].type == "A" &&
      google_dns_record_set.lb[0].rrdatas == tolist(["203.0.113.10"])
    )
    error_message = "The record must point hostname at the load balancer address."
  }

  assert {
    condition     = google_compute_managed_ssl_certificate.lb[0].managed[0].domains == tolist(["memory.example.com"])
    error_message = "The certificate must be for hostname."
  }
}

run "a_hostname_outside_the_zone_is_refused" {
  command = plan

  variables {
    hostname = "memory.example.org"
    dns_zone = "example"
  }

  expect_failures = [google_dns_record_set.lb]
}

run "a_hostname_is_required" {
  command = plan

  variables {
    hostname = ""
  }

  expect_failures = [var.hostname]
}
