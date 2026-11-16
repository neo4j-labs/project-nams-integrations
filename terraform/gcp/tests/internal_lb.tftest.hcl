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

  mock_resource "google_compute_address" {
    defaults = {
      address = "10.10.0.50"
    }
  }

  mock_resource "google_certificate_manager_dns_authorization" {
    defaults = {
      dns_resource_record = [{
        name = "_acme-challenge_abc.memory.example.com."
        type = "CNAME"
        data = "abc.1.authorize.certificatemanager.goog."
      }]
    }
  }
}

variables {
  project_id               = "nams-test"
  region                   = "europe-west1"
  hostname                 = "memory.example.com"
  image_repository         = "europe-west1-docker.pkg.dev/nams-test/nams"
  image_version            = "test"
  ops_db_uri               = "neo4j+s://ops.example.com"
  ops_db_password          = "unused"
  oidc_issuer              = "https://accounts.google.com"
  oidc_client_id           = "client"
  oidc_client_secret       = "unused"
  check_invoker_iam_policy = false
  load_balancer            = "internal"
}

run "an_internal_load_balancer_serves_only_the_network" {
  command = plan

  assert {
    condition = alltrue([
      for name in ["frontend", "auth", "api", "mcp"] :
      google_cloud_run_v2_service.svc[name].ingress == "INGRESS_TRAFFIC_INTERNAL_ONLY"
    ])
    error_message = "Behind an internal load balancer the public services must take internal traffic only."
  }

  assert {
    condition = (
      length(google_compute_global_forwarding_rule.https) == 0 &&
      length(google_compute_global_address.lb) == 0 &&
      length(google_compute_managed_ssl_certificate.lb) == 0
    )
    error_message = "An internal deployment must create no external load balancer."
  }

  assert {
    condition = (
      google_compute_forwarding_rule.internal_https[0].load_balancing_scheme == "INTERNAL_MANAGED" &&
      google_compute_forwarding_rule.internal_https[0].port_range == "443" &&
      google_compute_forwarding_rule.internal_https[0].ip_address == google_compute_address.internal_lb[0].id
    )
    error_message = "The internal load balancer must serve HTTPS on its reserved internal address."
  }

  assert {
    condition = (
      google_certificate_manager_certificate.internal_lb[0].location == "europe-west1" &&
      google_certificate_manager_certificate.internal_lb[0].managed[0].domains == tolist(["memory.example.com"])
    )
    error_message = "The internal load balancer's certificate must be a regional Certificate Manager certificate for hostname."
  }

  assert {
    condition     = google_compute_subnetwork.proxy[0].purpose == "REGIONAL_MANAGED_PROXY" && google_compute_subnetwork.proxy[0].role == "ACTIVE"
    error_message = "An internal load balancer needs an active proxy-only subnet."
  }
}

run "dns_records_split_between_the_private_and_public_zones" {
  command = plan

  variables {
    dns_zone         = "example-public"
    private_dns_zone = "example-private"
  }

  assert {
    condition = (
      google_dns_record_set.lb[0].managed_zone == "example-private" &&
      google_dns_record_set.lb[0].rrdatas == tolist(["10.10.0.50"])
    )
    error_message = "hostname must resolve to the internal address in the private zone."
  }

  assert {
    condition = (
      google_dns_record_set.certificate_authorization[0].managed_zone == "example-public" &&
      google_dns_record_set.certificate_authorization[0].type == "CNAME" &&
      google_dns_record_set.certificate_authorization[0].name == "_acme-challenge_abc.memory.example.com."
    )
    error_message = "The certificate's DNS authorization record must be published in the public zone."
  }
}

run "an_existing_proxy_only_subnet_is_reused" {
  command = plan

  variables {
    proxy_subnet_cidr = ""
  }

  assert {
    condition     = length(google_compute_subnetwork.proxy) == 0
    error_message = "An empty proxy_subnet_cidr must create no proxy-only subnet."
  }
}

run "a_private_zone_needs_the_internal_load_balancer" {
  command = plan

  variables {
    load_balancer    = "external"
    private_dns_zone = "example-private"
  }

  expect_failures = [var.private_dns_zone]
}

run "the_server_error_alert_watches_the_internal_load_balancer" {
  command = plan

  variables {
    alert_email = "ops@example.com"
  }

  assert {
    condition = alltrue([
      strcontains(google_monitoring_alert_policy.lb_5xx[0].conditions[0].condition_threshold[0].filter, "resource.type = \"internal_http_lb_rule\""),
      strcontains(google_monitoring_alert_policy.lb_5xx[0].conditions[0].condition_threshold[0].filter, "loadbalancing.googleapis.com/https/internal/request_count"),
      strcontains(google_monitoring_alert_policy.lb_5xx[0].conditions[0].condition_threshold[0].filter, "resource.labels.forwarding_rule_name = \"nams-internal-https\""),
    ])
    error_message = "The 5xx alert must read the internal load balancer's request count."
  }
}
