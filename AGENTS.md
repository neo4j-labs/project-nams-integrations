# AGENTS.md - project-nams-integrations

Instructions for AI agents when working in this repository. A template with
constraints of its own keeps them in its `AGENTS.md`; read it before you change
the template.

## Source Comments

- Skip obvious comments. Write one only where the WHY is non-obvious: a hidden constraint, a subtle invariant, a workaround for a specific bug. Never restate what well-named code already says.
- Never narrate the current task, incident or fix. Why a change was made belongs in the commit message or the PR, not in the file.
- No future work in a comment: no "a later refactor could ...", no TODO for something nobody has committed to.
- No editorialising a decision you just made ("this exposure is accepted"). State the constraint, not the deliberation.

## Terraform templates

- **Every directory under `terraform/` is a root module for one cloud**, and
  `.github/workflows/terraform.yml` runs `fmt`, `validate`, `tflint` and
  `terraform test` on each. A new directory is picked up without a workflow
  change.
- **The templates follow NAMS, not the other way round.** A setting that a
  self-hosted NAMS deployment requires must be written by every template here,
  or a deployment does not start. A NAMS release that adds one needs a change
  to each template, which then names that release as its minimum.
- **Nothing here links to or names the private NAMS repository**: none of its
  documents, file paths, function names, issues or pull requests, in files,
  commit messages or PR descriptions. This repository is meant to be public and
  that one never will be. Name a NAMS release, a setting or a behaviour instead.
- **The templates read the same variables where the concept is the same**
  (`name_prefix`, `deployment_size`, `secret_version`, `image_repository`,
  `image_version`, `allowed_database_cidrs`, `oidc_*`).
- **Generated keys and supplied passwords never reach the state.** Generated
  keys are ephemeral values written as write-only secret versions, supplied
  passwords are ephemeral variables, and `for_each` runs over secret names,
  never values. The credential encryption key is written once: a new value
  makes every stored workspace-database password unreadable.
