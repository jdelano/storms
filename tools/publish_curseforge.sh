#!/usr/bin/env bash
# Uploads a released jar to the mod's CurseForge project.
#
#   tools/publish_curseforge.sh [--dry-run] "What's new in this version"
#
# The jar is the one for mod_version on the `downloads` branch, so CurseForge gets exactly the file
# published there: run tools/publish_downloads.sh first (it calls this script itself once
# curseforge_project_id is set). It goes to the project curseforge_project_id in
# gradle.properties as a release, tagged for minecraft_version, NeoForge, the Java version the mod
# is built for, client and server, with the notes as its changelog. CurseForge publishes it once
# its moderators have approved it. With --dry-run it only shows what it would upload.
#
# The API token (made at https://authors.curseforge.com/#/settings/api-tokens) is read from
# $CURSEFORGE_TOKEN. In a Claude Code cloud session it can be saved instead as the environment's
# network secret for minecraft.curseforge.com (header X-Api-Token), which the proxy adds itself.
set -euo pipefail

API=https://minecraft.curseforge.com

dry_run=0
if [[ "${1:-}" == "--dry-run" ]]; then
    dry_run=1
    shift
fi
notes="${1:-}"
if [[ -z "$notes" ]]; then
    echo "usage: $0 [--dry-run] \"what's new in this version\"" >&2
    exit 2
fi
for tool in curl jq git; do
    command -v "$tool" >/dev/null || { echo "$tool is needed" >&2; exit 2; }
done

root="$(git rev-parse --show-toplevel)"
cd "$root"
prop() { sed -n "s/^$1=//p" gradle.properties; }
version="$(prop mod_version)"
mc="$(prop minecraft_version)"
project="$(prop curseforge_project_id)"
java="$(sed -n 's/.*JavaLanguageVersion.of(\([0-9]*\)).*/\1/p' build.gradle)"
jar_name="storms-${version}.jar"
if [[ ! "$project" =~ ^[0-9]+$ ]]; then
    echo "set curseforge_project_id in gradle.properties to the project's ID first" >&2
    exit 2
fi

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
git fetch -q origin downloads
if ! git cat-file -e "FETCH_HEAD:$jar_name" 2>/dev/null; then
    echo "$jar_name isn't on the downloads branch: publish it with tools/publish_downloads.sh first" >&2
    exit 1
fi
git show "FETCH_HEAD:$jar_name" > "$work/$jar_name"

# The token goes in a header file, so it never shows on a command line.
auth=()
if [[ -n "${CURSEFORGE_TOKEN:-}" ]]; then
    printf 'X-Api-Token: %s\n' "$CURSEFORGE_TOKEN" > "$work/auth"
    auth=(-H "@$work/auth")
fi

# Calls the API, saving the body to $work/body and printing the HTTP status.
call() {
    curl -sS -o "$work/body" -w '%{http_code}' ${auth[@]+"${auth[@]}"} "$@"
}
fail() {
    echo "CurseForge said $1 to $2:" >&2
    cat "$work/body" >&2
    echo >&2
    if [[ "$1" == 401 || "$1" == 403 ]]; then
        echo "the API token is missing or wrong: set CURSEFORGE_TOKEN to a token from" >&2
        echo "https://authors.curseforge.com/#/settings/api-tokens" >&2
    fi
    exit 1
}

status="$(call "$API/api/game/version-types")"
[[ "$status" == 200 ]] || fail "$status" "the game version types request"
mv "$work/body" "$work/types.json"
status="$(call "$API/api/game/versions")"
[[ "$status" == 200 ]] || fail "$status" "the game versions request"
mv "$work/body" "$work/versions.json"

# The ID of the game version called $1, of a type whose slug matches the pattern $2. Prints
# nothing if there is none.
version_id() {
    jq -r --arg name "$1" --arg type "$2" --slurpfile types "$work/types.json" '
        ($types[0] | map(select(.slug | test($type))) | map(.id)) as $ids
        | map(select(.name == $name and (.gameVersionTypeID as $t | $ids | index($t))))
        | first | .id // empty' "$work/versions.json"
}
ids=()
tags=()
tag() {
    local id
    id="$(version_id "$1" "$2")"
    if [[ -n "$id" ]]; then
        ids+=("$id")
        tags+=("$1")
    elif [[ "$3" == required ]]; then
        echo "CurseForge has no game version \"$1\" (type ${2}) to tag the file with" >&2
        exit 1
    else
        echo "warning: CurseForge has no game version \"$1\"; the file won't be tagged with it" >&2
    fi
}
tag "$mc" '^minecraft-[0-9]' required
tag NeoForge '^modloader$' required
tag "Java $java" '^java$' optional
tag Client '^environment$' optional
tag Server '^environment$' optional

metadata="$(jq -n --arg changelog "$notes" --arg name "Storms $version" \
    --argjson versions "$(printf '%s\n' "${ids[@]}" | jq -s 'map(tonumber)')" \
    '{changelog: $changelog, changelogType: "markdown", displayName: $name,
      gameVersions: $versions, releaseType: "release"}')"
echo "$jar_name for $(IFS=,; echo "${tags[*]}" | sed 's/,/, /g') to CurseForge project $project:"
echo "$metadata"
if (( dry_run )); then
    echo "dry run: nothing uploaded"
    exit 0
fi

status="$(call -X POST "$API/api/projects/$project/upload-file" \
    --form-string "metadata=$metadata" \
    -F "file=@$work/$jar_name;type=application/java-archive")"
[[ "$status" == 200 || "$status" == 201 ]] || fail "$status" "the upload"
file_id="$(jq -r '.id // empty' "$work/body")"
echo "uploaded $jar_name to CurseForge project $project as file ${file_id:-?}: it goes live once CurseForge's moderators approve it"
