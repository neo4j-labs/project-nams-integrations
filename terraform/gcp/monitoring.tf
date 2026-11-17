resource "google_monitoring_notification_channel" "email" {
  count = var.alert_email != "" ? 1 : 0

  display_name = "NAMS alerts"
  type         = "email"
  labels = {
    email_address = var.alert_email
  }

  depends_on = [google_project_service.apis]
}

resource "google_monitoring_alert_policy" "lb_5xx" {
  count = var.alert_email != "" ? 1 : 0

  display_name          = "NAMS: load balancer server errors"
  combiner              = "OR"
  notification_channels = [google_monitoring_notification_channel.email[0].id]

  conditions {
    display_name = "More than 25 5xx responses in 5 minutes"
    condition_threshold {
      filter          = "resource.type = \"${local.internal ? "internal_http_lb_rule" : "https_lb_rule"}\" AND metric.type = \"loadbalancing.googleapis.com/https/${local.internal ? "internal/" : ""}request_count\" AND metric.labels.response_code_class = 500 AND resource.labels.forwarding_rule_name = \"${one(concat(google_compute_global_forwarding_rule.https[*].name, google_compute_forwarding_rule.internal_https[*].name))}\""
      comparison      = "COMPARISON_GT"
      threshold_value = 25
      duration        = "0s"
      aggregations {
        alignment_period     = "300s"
        per_series_aligner   = "ALIGN_SUM"
        cross_series_reducer = "REDUCE_SUM"
      }
    }
  }
}

locals {
  instance_filters = var.alert_email == "" ? {} : merge(
    { for k, _ in local.services : k => "resource.type = \"cloud_run_revision\" AND resource.labels.service_name = \"${var.name_prefix}-${k}\"" },
    { worker = "resource.type = \"cloud_run_worker_pool\" AND resource.labels.worker_pool_name = \"${var.name_prefix}-worker\"" },
  )
}

# Every workload runs at least one instance, so zero means it is down. A
# workload with no instance stops reporting, so an absent metric alerts too.
resource "google_monitoring_alert_policy" "no_instance" {
  for_each = local.instance_filters

  display_name          = "NAMS ${each.key}: no instance running"
  combiner              = "OR"
  notification_channels = [google_monitoring_notification_channel.email[0].id]

  conditions {
    display_name = "No instance for 10 minutes"
    condition_threshold {
      filter          = "${each.value} AND metric.type = \"run.googleapis.com/container/instance_count\""
      comparison      = "COMPARISON_LT"
      threshold_value = 1
      duration        = "600s"
      aggregations {
        alignment_period     = "60s"
        per_series_aligner   = "ALIGN_MAX"
        cross_series_reducer = "REDUCE_SUM"
      }
    }
  }

  conditions {
    display_name = "No instance metric for 10 minutes"
    condition_absent {
      filter   = "${each.value} AND metric.type = \"run.googleapis.com/container/instance_count\""
      duration = "600s"
      aggregations {
        alignment_period     = "60s"
        per_series_aligner   = "ALIGN_MAX"
        cross_series_reducer = "REDUCE_SUM"
      }
    }
  }
}

# With noeviction a full Valkey refuses writes, and queued extraction work
# with them.
resource "google_monitoring_alert_policy" "redis_memory" {
  count = var.alert_email != "" && var.create_redis ? 1 : 0

  display_name          = "NAMS Valkey: memory above 80%"
  combiner              = "OR"
  notification_channels = [google_monitoring_notification_channel.email[0].id]

  conditions {
    display_name = "Memory above 80% for 10 minutes"
    condition_threshold {
      filter          = "resource.type = \"memorystore.googleapis.com/Instance\" AND resource.labels.instance_id = \"${google_memorystore_instance.redis[0].instance_id}\" AND metric.type = \"memorystore.googleapis.com/instance/memory/maximum_utilization\""
      comparison      = "COMPARISON_GT"
      threshold_value = 0.8
      duration        = "600s"
      aggregations {
        alignment_period   = "300s"
        per_series_aligner = "ALIGN_MAX"
      }
    }
  }
}
