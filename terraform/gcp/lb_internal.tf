# Every regional Envoy load balancer in a region and network shares one
# active proxy-only subnet.
resource "google_compute_subnetwork" "proxy" {
  count = local.internal && var.proxy_subnet_cidr != "" ? 1 : 0

  name          = "${var.name_prefix}-proxy-${var.region}"
  region        = var.region
  network       = local.network_id
  ip_cidr_range = var.proxy_subnet_cidr
  purpose       = "REGIONAL_MANAGED_PROXY"
  role          = "ACTIVE"
}

# Shared by the HTTPS rule and the HTTP redirect rule.
resource "google_compute_address" "internal_lb" {
  count = local.internal ? 1 : 0

  name         = "${var.name_prefix}-internal-lb"
  region       = var.region
  subnetwork   = local.subnetwork_id
  address_type = "INTERNAL"
  purpose      = "SHARED_LOADBALANCER_VIP"
}

resource "google_compute_region_security_policy" "armor" {
  count = local.internal && var.enable_cloud_armor ? 1 : 0

  name   = "${var.name_prefix}-armor"
  region = var.region
  type   = "CLOUD_ARMOR"

  rules {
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

resource "google_compute_region_backend_service" "run" {
  for_each = local.internal ? local.public_services : toset([])

  name                  = "${var.name_prefix}-${each.key}"
  region                = var.region
  load_balancing_scheme = "INTERNAL_MANAGED"
  protocol              = "HTTPS"
  security_policy       = var.enable_cloud_armor ? google_compute_region_security_policy.armor[0].id : null

  # The provider's default, CONNECTION, is refused for an HTTPS backend.
  backend {
    group           = google_compute_region_network_endpoint_group.run[each.key].id
    balancing_mode  = "UTILIZATION"
    capacity_scaler = 1.0
  }

  log_config {
    enable = true
  }
}

resource "google_compute_region_url_map" "internal_https" {
  count = local.internal ? 1 : 0

  name            = "${var.name_prefix}-internal-https"
  region          = var.region
  default_service = google_compute_region_backend_service.run["frontend"].id

  host_rule {
    hosts        = ["*"]
    path_matcher = "nams"
  }

  path_matcher {
    name            = "nams"
    default_service = google_compute_region_backend_service.run["frontend"].id

    dynamic "path_rule" {
      for_each = local.lb_routes
      content {
        paths   = path_rule.value.paths
        service = google_compute_region_backend_service.run[path_rule.value.service].id
      }
    }
  }
}

# A regional load balancer takes no classic managed certificate, and the CA
# cannot reach an internal address, so the certificate is authorized in DNS.
resource "google_certificate_manager_dns_authorization" "internal_lb" {
  count = local.internal ? 1 : 0

  name     = "${var.name_prefix}-${substr(sha1(var.hostname), 0, 8)}"
  location = var.region
  domain   = var.hostname
  type     = "PER_PROJECT_RECORD"

  depends_on = [google_project_service.apis]
}

resource "google_certificate_manager_certificate" "internal_lb" {
  count = local.internal ? 1 : 0

  name     = "${var.name_prefix}-${substr(sha1(var.hostname), 0, 8)}"
  location = var.region

  managed {
    domains            = [var.hostname]
    dns_authorizations = [google_certificate_manager_dns_authorization.internal_lb[0].id]
  }

  lifecycle {
    create_before_destroy = true
  }
}

resource "google_compute_region_target_https_proxy" "internal" {
  count = local.internal ? 1 : 0

  name                             = "${var.name_prefix}-internal-https"
  region                           = var.region
  url_map                          = google_compute_region_url_map.internal_https[0].id
  certificate_manager_certificates = [google_certificate_manager_certificate.internal_lb[0].id]
}

resource "google_compute_forwarding_rule" "internal_https" {
  count = local.internal ? 1 : 0

  name                  = "${var.name_prefix}-internal-https"
  region                = var.region
  load_balancing_scheme = "INTERNAL_MANAGED"
  ip_protocol           = "TCP"
  port_range            = "443"
  network               = local.network_id
  subnetwork            = local.subnetwork_id
  ip_address            = google_compute_address.internal_lb[0].id
  network_tier          = "PREMIUM"
  target                = google_compute_region_target_https_proxy.internal[0].id

  depends_on = [google_compute_subnetwork.proxy]
}

resource "google_compute_region_url_map" "internal_http_redirect" {
  count = local.internal ? 1 : 0

  name   = "${var.name_prefix}-internal-http-redirect"
  region = var.region

  default_url_redirect {
    https_redirect         = true
    redirect_response_code = "MOVED_PERMANENTLY_DEFAULT"
    strip_query            = false
  }
}

resource "google_compute_region_target_http_proxy" "internal_redirect" {
  count = local.internal ? 1 : 0

  name    = "${var.name_prefix}-internal-http"
  region  = var.region
  url_map = google_compute_region_url_map.internal_http_redirect[0].id
}

resource "google_compute_forwarding_rule" "internal_http" {
  count = local.internal ? 1 : 0

  name                  = "${var.name_prefix}-internal-http"
  region                = var.region
  load_balancing_scheme = "INTERNAL_MANAGED"
  ip_protocol           = "TCP"
  port_range            = "80"
  network               = local.network_id
  subnetwork            = local.subnetwork_id
  ip_address            = google_compute_address.internal_lb[0].id
  network_tier          = "PREMIUM"
  target                = google_compute_region_target_http_proxy.internal_redirect[0].id

  depends_on = [google_compute_subnetwork.proxy]
}
