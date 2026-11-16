# Every service sets invoker_iam_disabled, which a project enforcing this
# constraint refuses only at apply, after the network and Redis exist. The
# access token read here is stored in state; it expires within an hour.
data "google_client_config" "current" {
  count = var.check_invoker_iam_policy ? 1 : 0
}

data "http" "invoker_iam_policy" {
  count = var.check_invoker_iam_policy ? 1 : 0

  url = "https://orgpolicy.googleapis.com/v2/projects/${var.project_id}/policies/run.managed.requireInvokerIam:getEffectivePolicy"
  request_headers = {
    Authorization         = "Bearer ${data.google_client_config.current[0].access_token}"
    "x-goog-user-project" = var.project_id
  }

  lifecycle {
    postcondition {
      condition     = self.status_code == 200
      error_message = "Could not read the project's effective constraints/run.managed.requireInvokerIam policy (HTTP ${self.status_code}). Enable orgpolicy.googleapis.com and grant orgpolicy.policies.get, or set check_invoker_iam_policy = false."
    }
    postcondition {
      condition     = !anytrue([for rule in try(jsondecode(self.response_body).spec.rules, []) : try(rule.enforce, false)])
      error_message = "The project enforces constraints/run.managed.requireInvokerIam, which refuses the invoker_iam_disabled setting every NAMS service needs. Exempt the project from the constraint before applying."
    }
  }
}
