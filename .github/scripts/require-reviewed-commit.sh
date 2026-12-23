#!/usr/bin/env bash
# Refuses to publish a commit that did not go through main. Every publishing workflow runs it from a
# checkout of main with full history, never from the commit being published, and builds the commit it
# prints as "commit=" so that a branch or tag that moves afterwards changes nothing.
#
# PUBLISH_REF      what is about to be built: a commit SHA, a branch or a tag
# PUBLISH_VERSION  "dev", or the release version, with or without the leading v
# RUN_REF          github.ref of the run, which is also what the image signature names
# EXPECTED_COMMIT  optional commit the caller claims to publish
#
# "dev" must be reachable from main. A release version must be the commit of tag v<version> and be
# what release-prepare.yml produces: one parent, reachable from main, that differs only in the
# version element of pom.xml files.
set -euo pipefail

refuse() {
  echo "::error::Refusing to publish: $*" >&2
  exit 1
}

: "${PUBLISH_REF:?}" "${PUBLISH_VERSION:?}" "${RUN_REF:?}" "${GITHUB_OUTPUT:?}"

PUBLISH_VERSION=${PUBLISH_VERSION#v}
main=refs/remotes/origin/main
git rev-parse -q --verify "${main}^{commit}" > /dev/null || refuse "origin/main is not available"
[ "$(git rev-parse --is-shallow-repository)" = "false" ] || refuse "the history is shallow"

case "$RUN_REF" in
  refs/heads/main | refs/tags/v*) ;;
  *) refuse "the run is on ${RUN_REF}, publish from main or from a v* tag" ;;
esac

resolve() {
  git rev-parse -q --verify --end-of-options "$1^{commit}"
}

case "$PUBLISH_REF" in
  refs/heads/*) commit=$(resolve "refs/remotes/origin/${PUBLISH_REF#refs/heads/}") || commit="" ;;
  refs/*) commit=$(resolve "$PUBLISH_REF") || commit="" ;;
  *) commit=$(resolve "refs/tags/${PUBLISH_REF}" || resolve "refs/remotes/origin/${PUBLISH_REF}" || resolve "$PUBLISH_REF") || commit="" ;;
esac
[ -n "$commit" ] || refuse "${PUBLISH_REF} is not a commit of a branch or tag of this repository"

if [ -n "${EXPECTED_COMMIT:-}" ] && [ "$EXPECTED_COMMIT" != "$commit" ]; then
  refuse "the caller expects ${EXPECTED_COMMIT} and ${PUBLISH_REF} is ${commit}"
fi

on_main() {
  git merge-base --is-ancestor "$1" "$main"
}

project_version() {
  git show "$1:pom.xml" | sed -n 's|^[[:space:]]*<version>\([^<]*\)</version>[[:space:]]*$|\1|p' | sed -n 1p
}

require_release_commit() {
  local tag="v${PUBLISH_VERSION}" tagged parents parent previous changes old_mode new_mode status path expected
  tagged=$(resolve "refs/tags/${tag}") || refuse "there is no tag ${tag}"
  [ "$tagged" = "$commit" ] || refuse "tag ${tag} is ${tagged}, not ${commit}"

  read -r -a parents <<< "$(git rev-list --parents -n 1 "$commit")"
  [ "${#parents[@]}" -eq 2 ] || refuse "${commit} is not a release commit: it must have exactly one parent"
  parent=${parents[1]}
  on_main "$parent" || refuse "the parent ${parent} of the release commit is not on main"

  previous=$(project_version "$parent")
  [[ "$previous" =~ ^[0-9A-Za-z.-]+$ ]] || refuse "no project version in pom.xml of ${parent}"

  changes=$(git -c core.quotePath=true diff-tree -r --no-renames "$parent" "$commit")
  [ -n "$changes" ] || refuse "the release commit changes nothing"
  while IFS=$' \t' read -r old_mode new_mode _ _ status path; do
    [ "$status" = "M" ] || refuse "the release commit adds or removes ${path}"
    [ "${old_mode} ${new_mode}" = ":100644 100644" ] || refuse "unexpected file mode of ${path}"
    [[ "$path" =~ ^([A-Za-z0-9._-]+/)*pom\.xml$ ]] || refuse "the release commit changes ${path}"
    expected=$(git show "${parent}:${path}" \
      | sed "s|<version>${previous//./\\.}</version>|<version>${PUBLISH_VERSION}</version>|g" \
      | git hash-object --stdin)
    [ "$expected" = "$(git rev-parse "${commit}:${path}")" ] \
      || refuse "the release commit changes more than the version in ${path}"
  done <<< "$changes"
}

if [ "$PUBLISH_VERSION" = "dev" ]; then
  on_main "$commit" || refuse "${commit} is not reachable from main"
elif [[ "$PUBLISH_VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+([.-][0-9A-Za-z.-]+)?$ ]]; then
  require_release_commit
else
  refuse "the version must be dev or a release version, not ${PUBLISH_VERSION}"
fi

echo "commit=${commit}" >> "$GITHUB_OUTPUT"
echo "Publishing ${commit} (${PUBLISH_VERSION}) was allowed" >> "${GITHUB_STEP_SUMMARY:-/dev/stdout}"
