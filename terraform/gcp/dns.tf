data "google_dns_managed_zone" "this" {
  count = var.dns_zone != "" ? 1 : 0

  project = var.project_id
  name    = var.dns_zone
}

resource "google_dns_record_set" "lb" {
  count = var.dns_zone != "" ? 1 : 0

  project      = var.project_id
  managed_zone = data.google_dns_managed_zone.this[0].name
  name         = "${var.hostname}."
  type         = "A"
  ttl          = 300
  rrdatas      = [google_compute_global_address.lb.address]

  lifecycle {
    precondition {
      condition     = endswith("${var.hostname}.", ".${data.google_dns_managed_zone.this[0].dns_name}") || "${var.hostname}." == data.google_dns_managed_zone.this[0].dns_name
      error_message = "hostname must be inside the dns_zone's domain."
    }
  }
}
