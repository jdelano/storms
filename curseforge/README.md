# The CurseForge page

Everything for the mod's [CurseForge](https://www.curseforge.com/minecraft) project page:

- `description.md`: the page's description, in Markdown.
- `avatar.png`: the project's avatar, 400×400 as CurseForge requires. It's drawn by
  `tools/generate_assets.py` (change `avatar()` there and run it, don't edit the PNG).
- `gallery/`: in-game screenshots for the page's gallery, from the autotest run
  (`./gradlew runAutotest`), with captions below.

## The project's settings

| Setting | Value |
|---|---|
| Game and class | Minecraft, Mods |
| Name | Storms |
| Summary | Realistic supercells and tornadoes, hurricanes, blizzards, sand storms, earthquakes and tsunamis, with real wind physics and destruction. |
| Description | `description.md`, with the editor set to Markdown |
| Avatar | `avatar.png` |
| Main category | Miscellaneous |
| Other categories | Adventure and RPG, Mobs |
| License | MIT |
| Source | https://github.com/jdelano/storms |
| Issues | https://github.com/jdelano/storms/issues |

CurseForge doesn't allow download links outside CurseForge on the page, so the description links
to the source code and the issue tracker but not to the `downloads` branch.

## Gallery captions

| Image | Title | Description |
|---|---|---|
| `01-tornado.jpg` | Touchdown | A tornado touches down at the edge of a lake, under the storm's rain curtains. |
| `02-supercell.jpg` | A supercell | The storm's tower and anvil, its rain core, and a funnel lowering from the cloud base. |
| `03-damage-path.jpg` | The damage path | A strip of bare ground and stripped trunks where a tornado went through a forest. |
| `04-radar.jpg` | Weather radar | A supercell's hook echo and hail core on the radar, with a tornado warning. |
| `05-hurricane.jpg` | A hurricane coming ashore | Its rain bands coming in off the sea. |
| `06-hurricane-radar.jpg` | A hurricane on the radar | Rain bands spiralling in to the calm eye. |
| `07-earthquake.jpg` | Magnitude 8 | The chasm an earthquake tore through a forest, still settling in dust. |
| `08-tsunami.jpg` | Tsunami | The front of a tsunami racing in across the sea. |
| `09-before-the-tsunami.jpg` | Before the tsunami | A beach with a wooden house, two oaks, and a yard walled in stone bricks two blocks thick. |
| `10-after-the-tsunami.jpg` | After the tsunami | The house is wrecked and the trees and animals carried off, but the thick stone wall held and the yard behind it stayed dry. |
| `11-sand-storm.jpg` | Sand storm | A wall of dust rolling over the desert. |
| `12-weather-controller.jpg` | The weather controller | On a coast it can call up every kind of storm: here a Category 5 hurricane. |
| `13-twisted-wood.jpg` | Twisted wood | Twisted logs and timber, left where a tornado wrenched the wood. |

## Uploading files

Each release goes to CurseForge by itself: `tools/publish_downloads.sh` publishes the jar to the
`downloads` branch and then runs `tools/publish_curseforge.sh` with the same notes, which uploads
that jar to the project in `curseforge_project_id` (in `gradle.properties`) as a release for
Minecraft, NeoForge, Java, client and server. CurseForge's moderators review each file before it
goes live. To upload a version that's already on the `downloads` branch, or to retry a failed
upload:

```bash
tools/publish_curseforge.sh "what's new in this version"
```

Add `--dry-run` to see what it would upload without uploading anything.

The upload needs an API token, made at https://authors.curseforge.com/#/settings/api-tokens. On
your own computer, put it in `CURSEFORGE_TOKEN`. In a Claude Code cloud session it's saved as the
environment's network secret for `minecraft.curseforge.com` (header `X-Api-Token`), and the
session's proxy adds it to the requests, so the token never appears in the session.
