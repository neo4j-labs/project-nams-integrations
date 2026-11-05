resource "google_compute_global_address" "lb" {
  name = "${var.name_prefix}-lb"

  depends_on = [google_project_service.apis]
}

locals {
  public_services = toset(["frontend", "auth", "api", "mcp"])
}

resource "google_compute_region_network_endpoint_group" "run" {
  for_each = local.public_services

  name                  = "${var.name_prefix}-${each.key}"
  region                = var.region
  network_endpoint_type = "SERVERLESS"

  cloud_run {
    service = google_cloud_run_v2_service.svc[each.key].name
  }
}

resource "google_compute_security_policy" "armor" {
  count = var.enable_cloud_armor ? 1 : 0

  name = "${var.name_prefix}-armor"
  type = "CLOUD_ARMOR"

  rule {
    action   = "allow"
    priority = 2147483647
    match {
      versioned_expr = "SRC_IPS_V1"
      config {
        src_ip_ranges = ["*"]
      }
    }
    description = "default allow"
  }
}

resource "google_compute_backend_service" "run" {
  for_each = local.public_services

  name                  = "${var.name_prefix}-${each.key}"
  load_balancing_scheme = "EXTERNAL_MANAGED"
  protocol              = "HTTPS"
  security_policy       = var.enable_cloud_armor ? google_compute_security_policy.armor[0].id : null

  backend {
    group = google_compute_region_network_endpoint_group.run[each.key].id
  }

  log_config {
    enable = true
  }
}

resource "google_compute_url_map" "https" {
  name            = "${var.name_prefix}-https"
  default_service = google_compute_backend_service.run["frontend"].id

  host_rule {
    hosts        = ["*"]
    path_matcher = "nams"
  }

  # Path rules take the longest match, so /v1/auth/* wins over /v1/*.
  path_matcher {
    name            = "nams"
    default_service = google_compute_backend_service.run["frontend"].id

    path_rule {
      paths   = ["/v1/auth/*", "/.well-known/jwks.json"]
      service = google_compute_backend_service.run["auth"].id
    }
    path_rule {
      paths = [
        "/mcp", "/mcp/*",
        "/.well-known/oauth-authorization-server",
        "/.well-known/oauth-protected-resource", "/.well-known/oauth-protected-resource/*",
      ]
      service = google_compute_backend_service.run["mcp"].id
    }
    path_rule {
      paths   = ["/v1/*", "/.well-known/skill-attest-jwks.json"]
      service = google_compute_backend_service.run["api"].id
    }
  }
}

resource "google_compute_managed_ssl_certificate" "lb" {
  name = "${var.name_prefix}-${substr(sha1(local.hostname), 0, 8)}"

  managed {
    domains = [local.hostname]
  }

  lifecycle {
    create_before_destroy = true
  }
}

resource "google_compute_target_https_proxy" "lb" {
  name             = "${var.name_prefix}-https"
  url_map          = google_compute_url_map.https.id
  ssl_certificates = [google_compute_managed_ssl_certificate.lb.id]
}

resource "google_compute_global_forwarding_rule" "https" {
  name                  = "${var.name_prefix}-https"
  load_balancing_scheme = "EXTERNAL_MANAGED"
  ip_address            = google_compute_global_address.lb.id
  port_range            = "443"
  target                = google_compute_target_https_proxy.lb.id
}

resource "google_compute_url_map" "http_redirect" {
  name = "${var.name_prefix}-http-redirect"

  default_url_redirect {
    https_redirect         = true
    redirect_response_code = "MOVED_PERMANENTLY_DEFAULT"
    strip_query            = false
  }
}

resource "google_compute_target_http_proxy" "redirect" {
  name    = "${var.name_prefix}-http"
  url_map = google_compute_url_map.http_redirect.id
}

resource "google_compute_global_forwarding_rule" "http" {
  name                  = "${var.name_prefix}-http"
  load_balancing_scheme = "EXTERNAL_MANAGED"
  ip_address            = google_compute_global_address.lb.id
  port_range            = "80"
  target                = google_compute_target_http_proxy.redirect.id
}
