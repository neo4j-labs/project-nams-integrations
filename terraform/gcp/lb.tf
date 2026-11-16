locals {
  internal        = var.load_balancer == "internal"
  public_services = toset(["frontend", "auth", "api", "mcp"])

  # Path rules take the longest match, so /v1/auth/* wins over /v1/*.
  lb_routes = [
    { service = "auth", paths = ["/v1/auth/*", "/.well-known/jwks.json"] },
    { service = "mcp", paths = [
      "/mcp", "/mcp/*",
      "/.well-known/oauth-authorization-server",
      "/.well-known/oauth-protected-resource", "/.well-known/oauth-protected-resource/*",
    ] },
    { service = "api", paths = ["/v1/*", "/.well-known/skill-attest-jwks.json"] },
  ]

  lb_address = one(concat(google_compute_global_address.lb[*].address, google_compute_address.internal_lb[*].address))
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

resource "google_compute_global_address" "lb" {
  count = local.internal ? 0 : 1

  name = "${var.name_prefix}-lb"

  depends_on = [google_project_service.apis]
}

resource "google_compute_security_policy" "armor" {
  count = var.enable_cloud_armor && !local.internal ? 1 : 0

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
  for_each = local.internal ? toset([]) : local.public_services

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
  count = local.internal ? 0 : 1

  name            = "${var.name_prefix}-https"
  default_service = google_compute_backend_service.run["frontend"].id

  host_rule {
    hosts        = ["*"]
    path_matcher = "nams"
  }

  path_matcher {
    name            = "nams"
    default_service = google_compute_backend_service.run["frontend"].id

    dynamic "path_rule" {
      for_each = local.lb_routes
      content {
        paths   = path_rule.value.paths
        service = google_compute_backend_service.run[path_rule.value.service].id
      }
    }
  }
}

resource "google_compute_managed_ssl_certificate" "lb" {
  count = local.internal ? 0 : 1

  name = "${var.name_prefix}-${substr(sha1(var.hostname), 0, 8)}"

  managed {
    domains = [var.hostname]
  }

  lifecycle {
    create_before_destroy = true
  }
}

resource "google_compute_target_https_proxy" "lb" {
  count = local.internal ? 0 : 1

  name             = "${var.name_prefix}-https"
  url_map          = google_compute_url_map.https[0].id
  ssl_certificates = [google_compute_managed_ssl_certificate.lb[0].id]
}

resource "google_compute_global_forwarding_rule" "https" {
  count = local.internal ? 0 : 1

  name                  = "${var.name_prefix}-https"
  load_balancing_scheme = "EXTERNAL_MANAGED"
  ip_address            = google_compute_global_address.lb[0].id
  port_range            = "443"
  target                = google_compute_target_https_proxy.lb[0].id
}

resource "google_compute_url_map" "http_redirect" {
  count = local.internal ? 0 : 1

  name = "${var.name_prefix}-http-redirect"

  default_url_redirect {
    https_redirect         = true
    redirect_response_code = "MOVED_PERMANENTLY_DEFAULT"
    strip_query            = false
  }
}

resource "google_compute_target_http_proxy" "redirect" {
  count = local.internal ? 0 : 1

  name    = "${var.name_prefix}-http"
  url_map = google_compute_url_map.http_redirect[0].id
}

resource "google_compute_global_forwarding_rule" "http" {
  count = local.internal ? 0 : 1

  name                  = "${var.name_prefix}-http"
  load_balancing_scheme = "EXTERNAL_MANAGED"
  ip_address            = google_compute_global_address.lb[0].id
  port_range            = "80"
  target                = google_compute_target_http_proxy.redirect[0].id
}

moved {
  from = google_compute_global_address.lb
  to   = google_compute_global_address.lb[0]
}

moved {
  from = google_compute_url_map.https
  to   = google_compute_url_map.https[0]
}

moved {
  from = google_compute_managed_ssl_certificate.lb
  to   = google_compute_managed_ssl_certificate.lb[0]
}

moved {
  from = google_compute_target_https_proxy.lb
  to   = google_compute_target_https_proxy.lb[0]
}

moved {
  from = google_compute_global_forwarding_rule.https
  to   = google_compute_global_forwarding_rule.https[0]
}

moved {
  from = google_compute_url_map.http_redirect
  to   = google_compute_url_map.http_redirect[0]
}

moved {
  from = google_compute_target_http_proxy.redirect
  to   = google_compute_target_http_proxy.redirect[0]
}

moved {
  from = google_compute_global_forwarding_rule.http
  to   = google_compute_global_forwarding_rule.http[0]
}
