# Claude gate fixtures

The data that [`claude-gate.test.js`](../../claude-gate.test.js) replays. It
was taken from `neo4j-labs/project-nams-integrations` on 2026-11-19 and
trimmed to the fields that the gate reads.

## From the REST API

Each file is the response to one request, trimmed:

| File | Request |
| --- | --- |
| `commit-pulls-merge-54.json` | `GET /repos/{repo}/commits/3b1e237…/pulls`, the merge commit of #54 |
| `pull-13.json`, `pull-54.json`, `pull-56.json` | `GET /repos/{repo}/pulls/{number}` |
| `pull-10-review-comments.json` | `GET /repos/{repo}/pulls/10/comments` |
| `pull-10-reviews.json` | `GET /repos/{repo}/pulls/10/reviews` |
| `pull-13-issue-comments.json` | `GET /repos/{repo}/issues/13/comments` |
| `permission-<login>.json` | `GET /repos/{repo}/collaborators/{login}/permission` |
| `user-github-actions-bot.json` | `GET /users/github-actions[bot]` |

## Built, not received as workflow events

GitHub gave no workflow run of `claude.yml` an event yet, so the three event
payloads are built in the webhook's shape:

- `event-push.json`: `before`, `after` and `head_commit` come from the merge
  commit of #54, and `repository`, `pusher` and `sender` from the REST API.
  `ref`, `created`, `deleted` and `forced` are written by hand. It has no
  `commits` or `compare`.
- `event-issue-comment.json`: `action`, `issue` and `comment` come from the
  Events API's `IssueCommentEvent` for a comment on #13, whose payload is
  close to the webhook's. `repository` and `sender` come from the REST API.
- `event-workflow-dispatch.json` is written by hand.

## Changed in the tests

The repository has no bot PR, no fork and no triage user, so the tests change
the recorded data in code:

- `asBotPull` gives a PR the bot branch, the `nams-sync` label and the
  `nams-sdk-sync[bot]` author. The App does not exist yet, so its ID is made up.
- Tests change a PR's state, head repository, base, author or labels, and a
  comment's body, author or issue number.
- The triage permission of `octocat` is made up; the recorded one is `none`.
- The coverage manifests are written in the tests.
