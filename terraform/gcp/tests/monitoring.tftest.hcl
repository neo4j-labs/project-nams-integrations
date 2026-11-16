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
  alert_email              = "ops@example.com"
}

run "every_workload_alerts_when_it_has_no_instance" {
  command = plan

  assert {
    condition     = toset(keys(google_monitoring_alert_policy.no_instance)) == toset(concat(keys(google_cloud_run_v2_service.svc), ["worker"]))
    error_message = "Every Cloud Run service and the worker pool must alert when no instance runs."
  }

  assert {
    condition = alltrue([
      strcontains(google_monitoring_alert_policy.no_instance["worker"].conditions[0].condition_threshold[0].filter, "resource.type = \"cloud_run_worker_pool\""),
      strcontains(google_monitoring_alert_policy.no_instance["worker"].conditions[0].condition_threshold[0].filter, "resource.labels.worker_pool_name = \"nams-worker\""),
      strcontains(google_monitoring_alert_policy.no_instance["api"].conditions[0].condition_threshold[0].filter, "resource.labels.service_name = \"nams-api\""),
    ])
    error_message = "Each policy must watch its own workload."
  }

  assert {
    condition     = length(google_monitoring_alert_policy.redis_memory) == 1
    error_message = "A created Memorystore must alert on memory, because a full instance refuses writes."
  }
}

run "an_existing_redis_has_no_memory_alert" {
  command = plan

  variables {
    create_redis = false
    redis_url    = "redis://10.0.0.5:6379"
  }

  assert {
    condition     = length(google_monitoring_alert_policy.redis_memory) == 0
    error_message = "The module cannot watch a Redis it did not create."
  }
}

run "no_alert_email_creates_no_alerting" {
  command = plan

  variables {
    alert_email = ""
  }

  assert {
    condition     = length(google_monitoring_alert_policy.no_instance) == 0 && length(google_monitoring_alert_policy.redis_memory) == 0 && length(google_monitoring_alert_policy.lb_5xx) == 0
    error_message = "Without alert_email there is nowhere to send an alert."
  }
}
