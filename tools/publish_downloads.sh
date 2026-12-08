#!/usr/bin/env bash
# Builds the mod and publishes its jar to the `downloads` branch.
#
#   tools/publish_downloads.sh "What's new in this version"
#
# The version comes from mod_version in gradle.properties: bump it first. The jar is added to the
# branch next to the older ones, with a row in the branch's README, and pushed. A version that is
# already on the branch is never overwritten. Your working tree is left alone: the branch is
# checked out in a temporary git worktree. Lines in $RELEASE_COMMIT_TRAILER, if set, end the
# commit message. Then, if curseforge_project_id is set in gradle.properties, the same jar goes
# to CurseForge with the notes as its changelog (see tools/publish_curseforge.sh).
set -euo pipefail

notes="${1:-}"
if [[ -z "$notes" ]]; then
    echo "usage: $0 \"what's new in this version\"" >&2
    exit 2
fi
if [[ "$notes" == *"|"* ]]; then
    echo "the notes go in a table, so they can't contain '|'" >&2
    exit 2
fi

root="$(git rev-parse --show-toplevel)"
cd "$root"
prop() { sed -n "s/^$1=//p" gradle.properties; }
version="$(prop mod_version)"
mc="$(prop minecraft_version)"
neo="$(prop neo_version)"
jar_name="storms-${version}.jar"
branch=downloads

if ! git diff --quiet HEAD -- src gradle.properties build.gradle settings.gradle; then
    echo "warning: the jar is built from uncommitted changes" >&2
fi

./gradlew build
jar="build/libs/${jar_name}"
[[ -f "$jar" ]] || { echo "build did not produce $jar" >&2; exit 1; }

worktree="$(mktemp -d)"
cleanup() { git worktree remove --force "$worktree" >/dev/null 2>&1 || rm -rf "$worktree"; }
trap cleanup EXIT

if git fetch origin "$branch" 2>/dev/null; then
    git worktree add --force -B "$branch" "$worktree" FETCH_HEAD
else
    echo "creating the $branch branch"
    rmdir "$worktree"
    git worktree add --orphan -b "$branch" "$worktree"
fi

if [[ -f "$worktree/$jar_name" ]]; then
    echo "$jar_name is already on $branch; bump mod_version in gradle.properties first" >&2
    exit 1
fi
cp "$jar" "$worktree/$jar_name"

readme="$worktree/README.md"
if [[ ! -f "$readme" ]]; then
    cat > "$readme" <<'EOF'
# Storms downloads

Ready-to-use jars of [Storms](https://github.com/jdelano/storms), a mod that adds realistic
supercell thunderstorms and tornadoes to Minecraft. This branch holds only the jars: the source
code is on the other branches.

## Installing

1. Install [NeoForge](https://neoforged.net/) for the Minecraft version in the table below, and
   run the game once with it.
2. Click the jar you want in the table, then click the download button (**Download raw file**)
   on the page that opens. The newest version is at the top.
3. Put the jar in the `mods` folder of your Minecraft directory, and remove any older
   `storms-*.jar` from there.
4. Start Minecraft with the NeoForge profile.

On a server, install the same jar on the server and on every player's computer.

## Versions

| Version | Minecraft | NeoForge | What's new | Jar |
|---|---|---|---|---|
EOF
fi

row="| ${version} | ${mc} | ${neo} | ${notes} | [${jar_name}](${jar_name}) |"
# Newest first: the new row goes right under the table's header.
awk -v row="$row" '{ print } /^\|---/ && !done { print row; done = 1 }' "$readme" > "$readme.new"
mv "$readme.new" "$readme"

git -C "$worktree" add "$jar_name" README.md
message=(-m "Storms ${version} for Minecraft ${mc}" -m "$notes")
if [[ -n "${RELEASE_COMMIT_TRAILER:-}" ]]; then
    message+=(-m "$RELEASE_COMMIT_TRAILER")
fi
git -C "$worktree" commit "${message[@]}"
pushed=0
for attempt in 1 2 3 4; do
    if git -C "$worktree" push -u origin "$branch"; then
        pushed=1
        break
    fi
    sleep $((attempt * 2))
done
if (( ! pushed )); then
    echo "push failed; the commit is on the local $branch branch" >&2
    exit 1
fi
echo "published $jar_name to $branch"

if [[ -z "$(prop curseforge_project_id)" ]]; then
    echo "no curseforge_project_id in gradle.properties: not uploaded to CurseForge"
    exit 0
fi
if ! tools/publish_curseforge.sh "$notes"; then
    echo "the CurseForge upload failed: once it's fixed, run tools/publish_curseforge.sh \"<notes>\"" >&2
    exit 1
fi
