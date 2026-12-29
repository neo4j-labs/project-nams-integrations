#!/usr/bin/env bash
# Publishes VERSION to one registry, from the artifacts that release.yml
# downloads into the checkout. With --dry-run it runs the same commands and
# uploads nothing: release.yml rehearses each target that way before it
# publishes the first one.
set -euo pipefail

usage() {
  echo 'usage: publish.sh npm|nuget|maven|go|github-release [--dry-run]' >&2
  exit 2
}

# A release that is run again skips what its registry has. A rehearsal is for a
# version that is not released yet.
already_published() {
  if [ "$GITHUB_EVENT_NAME" = workflow_dispatch ]; then
    echo "::error::$1 is already published. Set a new version before the rehearsal."
    exit 1
  fi
  echo "$1 is already published."
}

publish_npm() {
  local npm_version package name
  npm_version=$(npm --version)
  if [ "$(printf '%s\n' 11.5.1 "$npm_version" | sort -V | head -n 1)" != 11.5.1 ]; then
    echo "::error::npm $npm_version cannot use trusted publishing; it needs 11.5.1 or later."
    exit 1
  fi
  # The provider has a peer dependency on the SDK, so the SDK goes first.
  for package in nams nams-ai-provider; do
    name="@neo4j-labs/$package"
    if npm view "$name@$VERSION" version >/dev/null 2>&1; then
      already_published "$name $VERSION"
      continue
    fi
    # Without the ./, npm takes npm/<file> for a GitHub repository.
    npm publish "./npm/neo4j-labs-$package-$VERSION.tgz" --access public --provenance ${dry_run:+--dry-run}
  done
}

publish_nuget() {
  local source=https://api.nuget.org/v3/index.json
  # NuGet has no dry run. A push to a folder reads the package and uploads nothing.
  [ -z "$dry_run" ] || source=$(mktemp -d)
  dotnet nuget push './nuget/*.nupkg' --api-key "${NUGET_API_KEY:-}" --source "$source" --skip-duplicate
}

# JReleaser signs also in a dry run, and wants a Central login that it does not use.
use_throwaway_key() {
  GNUPGHOME=$(mktemp -d)
  export GNUPGHOME
  export JRELEASER_GPG_PASSPHRASE=dry-run
  export JRELEASER_MAVENCENTRAL_USERNAME=dry-run
  export JRELEASER_MAVENCENTRAL_PASSWORD=dry-run
  local gpg=(gpg --batch --quiet --armor --pinentry-mode loopback --passphrase "$JRELEASER_GPG_PASSPHRASE")
  "${gpg[@]}" --quick-generate-key 'Dry run <dry-run@example.invalid>' rsa3072 sign 1d
  JRELEASER_GPG_PUBLIC_KEY=$("${gpg[@]}" --export)
  JRELEASER_GPG_SECRET_KEY=$("${gpg[@]}" --export-secret-keys)
  export JRELEASER_GPG_PUBLIC_KEY JRELEASER_GPG_SECRET_KEY
  gpgconf --kill gpg-agent
}

publish_maven() {
  local pom="https://repo1.maven.org/maven2/com/neo4jlabs/neo4j-nams/$VERSION/neo4j-nams-$VERSION.pom"
  if curl -sfI "$pom" >/dev/null; then
    already_published "com.neo4jlabs:neo4j-nams $VERSION"
    return
  fi
  [ -z "$dry_run" ] || use_throwaway_key
  cd sdks/java
  mvn -B -ntp -Prelease -pl neo4j-nams jreleaser:deploy ${dry_run:+-Djreleaser.dry.run=true}
}

# Go reads a module in a subdirectory from tags prefixed with its path.
publish_go() {
  local tag="sdks/go/v$VERSION" existing
  existing=$(git ls-remote origin "refs/tags/$tag" | cut -f1)
  if [ -z "$existing" ]; then
    git push ${dry_run:+--dry-run} origin "$GITHUB_SHA:refs/tags/$tag"
  elif [ "$existing" != "$GITHUB_SHA" ]; then
    echo "::error::$tag already points to $existing, not to $GITHUB_SHA."
    exit 1
  else
    already_published "$tag"
  fi
  [ -z "$dry_run" ] || return 0
  cd "$RUNNER_TEMP"
  GOPROXY=https://proxy.golang.org go list -m "$GO_MODULE@v$VERSION"
}

# WITHOUT_NUGET is set when the release has no NuGet package.
publish_github_release() {
  local tag="v$VERSION" notes assets previous command
  local staged="sdks/java/neo4j-nams/target/staging-deploy/com/neo4jlabs/neo4j-nams/$VERSION"
  assets=$(mktemp -d)
  cp "r/neo4j.nams_$VERSION.tar.gz" "$staged/neo4j-nams-$VERSION"{.jar,-sources.jar,-javadoc.jar,.pom} "$assets"
  (cd "$assets" && sha256sum -- * > SHA256SUMS && cat SHA256SUMS)

  notes=$(mktemp)
  node .github/scripts/release-notes.js "$tag" ${WITHOUT_NUGET:+--without-nuget} > "$notes"

  if gh release view "$tag" >/dev/null 2>&1; then
    already_published "The GitHub Release $tag"
    command=(gh release upload "$tag" "$assets"/* --clobber)
  else
    previous=$(git describe --tags --abbrev=0 --match 'v[0-9]*.[0-9]*.[0-9]*' "$GITHUB_SHA^" 2>/dev/null || true)
    command=(gh release create "$tag" "$assets"/*
      --verify-tag
      --latest
      --title "NAMS SDKs $VERSION"
      --notes-file "$notes"
      --generate-notes
      ${previous:+--notes-start-tag "$previous"})
  fi
  if [ -n "$dry_run" ]; then
    cat "$notes"
    echo "${command[*]}"
  else
    "${command[@]}"
  fi
}

[ $# -le 2 ] || usage
case "${2:-}" in
  '') dry_run= ;;
  --dry-run) dry_run=1 ;;
  *) usage ;;
esac
case "${1:-}" in
  npm) publish_npm ;;
  nuget) publish_nuget ;;
  maven) publish_maven ;;
  go) publish_go ;;
  github-release) publish_github_release ;;
  *) usage ;;
esac
