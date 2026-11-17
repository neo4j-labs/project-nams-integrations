terraform {
  # Ephemeral resources and write-only attributes keep generated keys out of
  # state and plan files.
  required_version = ">= 1.11"

  required_providers {
    google = {
      source  = "hashicorp/google"
      version = "~> 8.9"
    }
    http = {
      source  = "hashicorp/http"
      version = "~> 3.6"
    }
    random = {
      source  = "hashicorp/random"
      version = "~> 3.7"
    }
    tls = {
      source  = "hashicorp/tls"
      version = "~> 4.1"
    }
  }
}

provider "google" {
  project = var.project_id
  region  = var.region

  # Application-default user credentials carry Google's shared quota project,
  # which some APIs refuse; bill calls to the deployment project instead.
  user_project_override = true
  billing_project       = var.project_id
}
