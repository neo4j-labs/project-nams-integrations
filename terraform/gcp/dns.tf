data "google_dns_managed_zone" "this" {
  count = var.dns_zone != "" ? 1 : 0

  project = var.project_id
  name    = var.dns_zone
}

data "google_dns_managed_zone" "private" {
  count = var.private_dns_zone != "" ? 1 : 0

  project = var.project_id
  name    = var.private_dns_zone
}

locals {
  address_zone = one(local.internal ? data.google_dns_managed_zone.private[*] : data.google_dns_managed_zone.this[*])
}

resource "google_dns_record_set" "lb" {
  count = (local.internal ? var.private_dns_zone : var.dns_zone) != "" ? 1 : 0

  project      = var.project_id
  managed_zone = local.address_zone.name
  name         = "${var.hostname}."
  type         = "A"
  ttl          = 300
  rrdatas      = [local.lb_address]

  lifecycle {
    precondition {
      condition     = endswith("${var.hostname}.", ".${local.address_zone.dns_name}") || "${var.hostname}." == local.address_zone.dns_name
      error_message = "hostname must be inside the domain of the zone that holds its A record."
    }
  }
}

resource "google_dns_record_set" "certificate_authorization" {
  count = local.internal && var.dns_zone != "" ? 1 : 0

  project      = var.project_id
  managed_zone = data.google_dns_managed_zone.this[0].name
  name         = google_certificate_manager_dns_authorization.internal_lb[0].dns_resource_record[0].name
  type         = google_certificate_manager_dns_authorization.internal_lb[0].dns_resource_record[0].type
  ttl          = 300
  rrdatas      = [google_certificate_manager_dns_authorization.internal_lb[0].dns_resource_record[0].data]

  lifecycle {
    precondition {
      condition     = endswith("${var.hostname}.", ".${data.google_dns_managed_zone.this[0].dns_name}") || "${var.hostname}." == data.google_dns_managed_zone.this[0].dns_name
      error_message = "hostname must be inside the dns_zone's domain."
    }
  }
}
