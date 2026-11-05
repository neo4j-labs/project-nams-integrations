data "google_project" "this" {
  project_id = var.project_id
}

locals {
  apis = toset([
    "aiplatform.googleapis.com",
    "compute.googleapis.com",
    "logging.googleapis.com",
    "memorystore.googleapis.com",
    "monitoring.googleapis.com",
    "networkconnectivity.googleapis.com",
    "run.googleapis.com",
    "secretmanager.googleapis.com",
    "serviceconsumermanagement.googleapis.com",
  ])

  hostname = var.hostname != "" ? var.hostname : "${replace(google_compute_global_address.lb.address, ".", "-")}.sslip.io"
  origin   = "https://${local.hostname}"

  # Cloud Run service URLs are deterministic, so services can name each other
  # without a dependency cycle.
  run_url = { for k in keys(local.images) : k => "https://${var.name_prefix}-${k}-${data.google_project.this.number}.${var.region}.run.app" }

  sizes = {
    small = {
      default    = { cpu = "1", memory = "1Gi", min = 1, max = 3 }
      extraction = { cpu = "2", memory = "6Gi", min = 1, max = 2 }
      worker     = { cpu = "1", memory = "1Gi", count = 1 }
    }
    medium = {
      default    = { cpu = "1", memory = "2Gi", min = 1, max = 6 }
      extraction = { cpu = "4", memory = "12Gi", min = 2, max = 4 }
      worker     = { cpu = "2", memory = "2Gi", count = 2 }
    }
    large = {
      default    = { cpu = "2", memory = "4Gi", min = 2, max = 10 }
      extraction = { cpu = "8", memory = "16Gi", min = 3, max = 8 }
      worker     = { cpu = "2", memory = "4Gi", count = 4 }
    }
  }
  size = local.sizes[var.deployment_size]
}

resource "google_project_service" "apis" {
  for_each = local.apis

  project            = var.project_id
  service            = each.value
  disable_on_destroy = false
}
