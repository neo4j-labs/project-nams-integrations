#' @title skill_scope — the slice of memory that a skill is distilled from
#' @description `type` is "workspace", "conversations", "traces", "entity",
#'   "ontology_class" or "time". Each type but "workspace" needs its argument:
#'   `conversation_ids`, `trace_ids` (reasoning traces, their steps and the
#'   messages they brought), `entity_id`, `ontology_class`, or `from` and `to`
#'   (ISO 8601). `user_id` reads only that user's memory, with any type, and
#'   `focus_entity_ids` narrows a re-distill to one community of steps.
#' @export
skill_scope <- function(type, user_id = NULL, conversation_ids = NULL, trace_ids = NULL,
                        entity_id = NULL, ontology_class = NULL, from = NULL, to = NULL,
                        focus_entity_ids = NULL) {
  ids <- function(x) if (is.null(x)) NULL else as.list(as.character(x))
  scope <- list(
    type = type,
    user_id = user_id,
    conversation_ids = ids(conversation_ids),
    trace_ids = ids(trace_ids),
    entity_id = entity_id,
    ontology_class = ontology_class,
    from = from,
    to = to,
    focus_entity_ids = ids(focus_entity_ids)
  )
  scope[!vapply(scope, is.null, logical(1))]
}

#' @title SkillsClient — skills distilled from the workspace's memory
#' @description Procedures that NAMS distills from a workspace's memory, each
#'   grounded in the reasoning, messages and entities it came from, and served
#'   as an agentskills.io `SKILL.md` package once a person approves and
#'   publishes it. Hosted service only: on the bridge transport each method
#'   stops with a `nams_rest_only_error` before any request. The pinned spec
#'   declares each Skills response as an open object with no fields, so each
#'   method returns the list that NAMS's JSON parses to, with NAMS's names.
#' @export
SkillsClient <- R6::R6Class("SkillsClient",
  public = list(
    initialize = function(transport) {
      private$transport <- transport
    },

    # The skill features that this NAMS enables (distillation, composition,
    # autosuggest, attestationConfigured) and the publish thresholds
    # (groundingThreshold, coverageThreshold). A call to a feature that is off
    # fails with HTTP 501.
    get_capabilities = function() {
      private$transport$request("get_skill_capabilities", list())
    },

    # Starts distilling a skill from `scope`, a skill_scope(). NAMS answers at
    # once with the runId to follow with get_run(). The same scope and skill
    # sent again within two minutes, while that run is in flight, return that
    # run with deduplicated. `skill_id` distills a new version of that skill,
    # and `procedure_format` ("graph" or "prose") overrides the run's format.
    generate = function(scope, name_hint = NULL, skill_id = NULL, procedure_format = NULL) {
      private$transport$request("generate_skill", list(
        scope = scope,
        name_hint = name_hint,
        skill_id = skill_id,
        procedure_format = procedure_format
      ))
    },

    # A distillation run: its status (queued, then the stage it is in, then
    # succeeded or failed), its progress, and once it succeeds its scores and
    # the skillId and skillVersionId it made.
    get_run = function(run_id) {
      private$transport$request("get_skill_run", list(run_id = as.character(run_id)))
    },

    # The workspace's skills, each with a summary of its latest version, under
    # skills.
    list = function() {
      private$transport$request("list_skills", list())
    },

    # A skill (skill, with the SKILL.md of its served version), its versions,
    # and the steps of its served version.
    get = function(skill_id) {
      private$transport$request("get_skill", list(skill_id = as.character(skill_id)))
    },

    # Approves or rejects ("approve" or "reject") the latest version of a
    # skill, which must be pending review: a second decision fails with HTTP
    # 409. An approved version can be published; a rejected skill returns to
    # draft. `feedback` is kept with the version.
    review = function(skill_id, decision, feedback = NULL) {
      private$transport$request("review_skill", list(
        skill_id = as.character(skill_id),
        decision = decision,
        feedback = feedback
      ))
    },

    # Publishes the latest version of a skill, which must be approved, as must
    # every skill that it calls (HTTP 409 otherwise). NAMS signs it when it has
    # an attestation key.
    publish = function(skill_id) {
      private$transport$request("publish_skill", list(skill_id = as.character(skill_id)))
    },

    # Deletes a skill with all its versions; the memory it came from stays.
    # NAMS refuses with HTTP 409 while another skill calls it or a run for it
    # is in flight.
    delete = function(skill_id) {
      private$transport$request("delete_skill", list(skill_id = as.character(skill_id)))
    },

    # The workspace's published skills as an agentskills.io discovery list:
    # each with its served version, digest, whether it is attested, and its
    # download path.
    list_published = function() {
      private$transport$request("list_published_skills", list())
    },

    # The skill's package as a raw vector of zip bytes: SKILL.md,
    # references/*.md and provenance.json, and attestation.jws when the version
    # was signed. Without `version`, the served version: the published one,
    # else the latest.
    download = function(skill_id, version = NULL) {
      result <- private$transport$request("download_skill", private$version_params(skill_id, version))
      if (is.null(result)) raw(0) else result
    },

    # Whether a version's attestation verifies and binds its current digest:
    # verified, and a reason when it does not. Without `version`, the served
    # version.
    verify = function(skill_id, version = NULL) {
      private$transport$request("verify_skill", private$version_params(skill_id, version))
    },

    # Each claim and step of a version with the decisions, entities and
    # messages that ground it. Without `version`, the served version.
    explain_provenance = function(skill_id, version = NULL) {
      private$transport$request("explain_skill_provenance", private$version_params(skill_id, version))
    },

    # A version's provenance checked against the memory now: the claims and
    # steps whose sources were deleted or merged, a sign to distill it again.
    # Without `version`, the served version.
    get_drift = function(skill_id, version = NULL) {
      private$transport$request("get_skill_drift", private$version_params(skill_id, version))
    },

    # An audit of the workspace's skills: ungrounded steps, published skills
    # with no validation, skills that share sources (reuseCandidates) or nearly
    # all of them (duplicateSkills), and the drifted ones.
    get_governance = function() {
      private$transport$request("get_skill_governance", list())
    }
  ),

  private = list(
    transport = NULL,

    version_params = function(skill_id, version) {
      list(skill_id = as.character(skill_id), version = version)
    }
  )
)
