**Realistic storms and natural disasters for Minecraft 26.1.2 on NeoForge.**

Supercell thunderstorms roll in across the landscape and put down tornadoes that tear apart
whatever is in their way. Hurricanes come ashore from the open sea, blizzards bury snowy places
and sand storms sweep the desert. The ground isn't safe either: earthquakes up to magnitude 10
split it open, and tsunamis flood the coast. Wildfires race through the grass and the woods, and
volcanoes heave up whole mountains out of flat land and bury the country in lava and ash.
Meteors streak in and blast out craters, mountainsides come down in landslides and avalanches,
and the ground opens up in sinkholes.

A tornado's funnel, its winds and the damage it does all come from the same physical model, so
what you see matches what it does: ropes stay thin, wedges are huge, and a weak tornado is a
funnel that never quite reaches the ground.

Storms has its own graphics shaders, so it looks the part without a shader pack. Funnels are
solid, turning columns of cloud with a churning debris cloud at their foot. Lightning is a thin,
branching, blinding channel that lights up the clouds. Storm winds whip the sea into whitecaps,
a tsunami draws the sea back off the shore and comes in as real moving water, and out in the rain, drops land on
your screen and run down it like rain on a windshield. Flames lick up in tongues of glowing gas
under boiling columns of smoke that the fire lights orange from below, and lava pours down a
volcano's flanks as a smooth, oozing river of orange melt under drifting black crust, cooled dark
at the edges.

**Requirements:** NeoForge for Minecraft 26.1.2. Install the mod on the client **and** on the
server. It needs no other mods. Storms show with shader packs (through Iris): the funnels, fire,
lava, lightning and the rest are drawn with Storms' own shaders on top of the pack's picture, and
storm clouds with fewer particles there to keep the frame rate up. They show with Improved
Transparency too.

## Tornadoes

- **Rated EF0 to EF5** by their winds, on the Enhanced Fujita scale. They form under the storm's
  rotating wall cloud, mature, then rope out and fade. The funnel rises up into the lowered,
  slowly turning wall cloud with no line where funnel ends and cloud begins.
- **The funnel is condensed air.** It's drawn wherever the vortex's pressure drop cools the air
  enough, so it's wide at the cloud base, narrow toward the ground, and only reaches the ground in
  strong tornadoes. Its cloud turns with the vortex and creeps up it in billows and fine
  striations, ragged at the edges, and the debris cloud churns at its foot in the colour of the
  ground it's tearing up. It stays visible on the horizon past your render distance.
- **Wind pushes everything** by its weight and size. Light things fly easily; a cow takes an EF3.
  Crouching helps. Get caught in a strong tornado's core and you're carried up the funnel, circling
  it, and thrown out of the top.
- **Buildings come apart realistically.** Each block gives way at a wind speed set by what it's
  made of: leaves and glass first, then wood, then stone. Roof edges and corners go before walls.
  Torn-off blocks fly as debris and hurt whatever they hit, then land as a debris field.
- **Shelter works.** Walls and a roof keep you in place until the tornado tears them away. Down
  in a mine or a cellar the wind can't reach you at all.
- **Twisted wood.** Wood the tornado wrenches but doesn't carry off is left twisted where it
  stands, as twisted logs and twisted timber.
- **Tornado watches and warnings.** A watch goes out when a storm forms that will make a tornado,
  and a warning when one touches down nearby.
- **Sleep through storms.** You can sleep while a storm thunders overhead, by day or night, unless
  a tornado watch or warning is in effect.

## Storms

- **Supercells** have a flat dark base, a towering updraft and an anvil, a heavy rain core with a
  band of hail along its edge, and lightning concentrated underneath: jagged, branching bolts
  that light up the cloud, seen from far off, with lightning flickering inside the cloud and
  crawling along its base between strokes, and thunder arriving after it. Rain, thunder and a
  dark sky come only near a storm, so you can watch one approach from under a clear sky.
- **Rain storms** are the everyday kind: a wide grey deck, gusty wind, rain in heavier cells and
  often thunder.
- **Blizzards** form where it snows. Wind-driven snow closes the view in to a few blocks and piles
  up in drifts.
- **Sand storms** form over deserts and badlands: a wall of dust hundreds of blocks long. Inside
  it the air turns brown and you can see only about 16 blocks.
- **Hurricanes** form over the open ocean and come ashore on coasts and islands. They're Category 1
  to 5, 1400 to 1900 blocks across, with a calm, clear eye, a towering eyewall with the worst wind
  and rain, and rain bands spiralling in. Their wind whips the sea into heaving waves, whitecaps
  and streaks of foam. Over land they weaken and break up. Their **storm surge** piles the sea up
  over low-lying coasts, pouring in over the low ground as drawn muddy water that carries you
  along, cracks walls and breaks through thin floors, then drains back out.
- **A prevailing wind** that changes every day. Supercells, rain storms and blizzards drift with
  it, most often from the south-west or the west, now and then from anywhere. `/storms wind` tells
  you which way storms are moving today.

## Earthquakes and tsunamis

- **Earthquakes** run from magnitude 1 to 10. Small ones rattle the camera; big ones shake the land
  for up to a minute and bring down ceilings, roofs, bridges and overhangs that have nothing
  underneath them.
- **The ground splits open** from magnitude 6.5, faster than you can run: a crack at 7, a chasm at
  8, a gorge at 9, and at 10 an abyss that goes right through the bottom of the world.
  Aftershocks follow.
- **Shaken sand.** Every earthquake you feel settles some of the sand around you into shaken
  sand: the top block here and there in light shaking, more of it and deeper the harder it shakes.
- **Tsunamis** follow big earthquakes at sea, with a warning of when the wave will arrive and how
  high it will be. Near the coast it runs on 2D shallow-water physics over the real sea bed: the
  sea draws back off the shore first, baring the bottom, then three waves come in as straight
  walls of water, slowing and
  growing in the shallows, breaking into churning white water and running up the land, up to
  twenty blocks or more for a magnitude 9, pouring round houses, between the trees and round
  headlands and hills (never through them), scouring the shore a little and draining back out to
  sea. The
  water is drawn as real water: a rolling surface reflecting the sky, laced with foam streaming
  along the current, a brown torrent of mud over the land. It's drawn, not built of blocks, so
  it never looks blocky and hardly lags, yet it sweeps you along, drowns you if you're held
  under, and pours real water into caves through floors it breaks.
- **Flood water knocks things down** with its weight and the push of its current: a fast,
  breaking rush hits far harder than still water. Plants and glass go first, then planks, logs,
  fences and doors, brick, stone and iron only in deep, fast water, and single obsidian only
  under a thirty-block wave. Thicker walls hold more: obsidian three thick holds back any
  tsunami. A wall about to go sprays water through the cracks between its blocks, then bursts,
  and a thin floor over a cave gives way under the water's weight. Trees snap and go over, their trunks left lying downstream as driftwood. It stops at
  higher ground and at walls too strong for it. People and animals caught in it are swept along.
- **Flood water drains away** afterwards, so it never leaves new lakes behind.

## Firestorms and volcanoes

- **Wildfires** break out in hot, dry country and where dry lightning strikes, and run before the
  wind: fast downwind, slowly against it, never across water or bare ground. The crowns of a wood
  burn in flames taller than the trees. Sparks stream off the flames, ash drifts down in the smoke
  for a long way downwind, and a brown haze closes in under the plume. At night a big fire lights
  the whole sky around it orange-red, the trees standing black against the glow.
- **What burns stays burned:** grass to bare dirt, plants and leaves away, trunks to smouldering
  charred logs that glow and pulse in their cracks and burn your feet like magma until they cool.
- **Rain puts a fire out** in huge plumes of white-grey steam and smoke, rising a hundred blocks
  and more, spreading into a cloud of ash over the burn.
- **Volcanoes.** On flat land the ground shakes like a great earthquake and a mountain 60 blocks
  high heaves up out of it, its summit caving in to a caldera full of magma. Then it erupts. The
  lava lake is near-black crust in drifting plates with glowing orange seams, churning where the
  crust founders. Over it plays a lava fountain of hundreds of incandescent clots, each on its own
  arc, cooling from yellow-orange to deep red as they fall back. Lava bombs fly out on their arcs,
  crusted dark over their glow and trailing smoke, and an ash column nearly 300 blocks high
  crackling with lightning, and a cloud of ash spreading over the land, turning the day to a grey
  gloom and burying it in layers of volcanic ash.
- **Lava flows** creep down the flanks and on across the land as one smooth surface, not blocks:
  thick, lumpy and rubbly, a channel of orange melt streaked by the flow between levees of dark
  clinker glowing red through a few of their cracks, crusting over as it cools and leaving a
  tongue of rock behind. The woods beside them
  burst into a wildfire, and where one reaches the sea it's quenched in billows of steam.
- **Pyroclastic flows,** boiling avalanches of searing ash, pour down the mountain's sides faster
  than you can run.

## Meteors, landslides, avalanches and sinkholes

- **Meteors** from half a block to sixteen across streak in as blinding fireballs with glowing
  trails, seen from a thousand blocks off by day or night, breaking up as they come, and strike in a flash, a fireball and a column of dust, a ring
  of dust racing out over the ground. They blast out craters with the meteorite at the bottom,
  still glowing hot (smelt it into iron), set the land around alight and set off earthquakes: the
  bigger the meteor, the louder the boom, the further it's heard and the stronger the quake. A big
  one into the sea sends a tsunami ashore.
- **Landslides** bring down steep slopes in heavy rain, earthquakes and near big impacts: soil and
  rock racing down under a cloud of dust, piling up at the bottom.
- **Avalanches** come down snowy mountains under towering white powder clouds, snapping trees, and
  run out far across the flat in deep snow.
- **Sinkholes** crack and rumble, then swallow the ground in a deep, sheer shaft, trees tumbling
  in; low-lying ones flood.

## Blocks and items

- **Weather radar.** Shows the storms around it the way a weather service does: rain and hail,
  snow, dust, hurricanes, Doppler winds, hook echoes and tornado markers. It sounds an alert and
  gives off a redstone signal when a tornado comes near.
- **Tornado siren.** Winds up and wails across the land while a tornado is within 320 blocks, and
  warns nearby players to take shelter. A redstone signal sets it off too.
- **Weather controller.** Sets the weather in its own chunk (natural, clear, rain, thunderstorm or
  snow), and calls up any storm, earthquake or tsunami that could happen where it stands: a
  tornado of any EF rating, a hurricane of any category, an earthquake of magnitude 5 to 10, a
  tsunami from 3 to 30 blocks high. Storms that can't happen there are greyed out, with the
  reason.
- **Storm remnants**, the ingredients of the weather controller, which you can only get from
  storms and earthquakes:

| Item | How to get it |
|---|---|
| Hailstone | Falls in a supercell's hail core. Pick it up within three minutes, before it melts. |
| Bottled Rain | Use an empty bottle on the rain of a thunderstorm or a supercell's rain core. |
| Lightning in a Bottle | Use an empty bottle on a charged creeper. |
| Twisted Logs and Twisted Timber | Left standing where a tornado tore through wood. |
| Charged Ender Pearl | Dropped by a charged enderman when you kill it. |
| Shaken Sand | Sand an earthquake shook. Every earthquake you feel settles some of the sand around you. |

- **Charged endermen.** Lightning turns an enderman into a tougher, crackling charged enderman,
  and they roam during thunderstorms.

### Crafting the weather controller

**Storm Core**

| | | |
|---|---|---|
| Hailstone | Bottled Rain | Hailstone |
| Twisted Planks | Nether Star | Twisted Planks |
| Shaken Sand | Lightning in a Bottle | Shaken Sand |

**Weather Controller**

| | | |
|---|---|---|
| Netherite Ingot | End Crystal | Netherite Ingot |
| Charged Ender Pearl | Storm Core | Charged Ender Pearl |
| Netherite Ingot | Heart of the Sea | Netherite Ingot |

## Commands

Operators can start anything on demand. `list`, `info` and `wind` are for everyone.

| Command | What it does |
|---|---|
| `/storms tornado [EF0..EF5]` | Touches down a tornado 140 blocks in front of you, heading your way. |
| `/storms supercell`, `rainstorm`, `blizzard`, `sandstorm` | Starts that kind of storm near you. |
| `/storms hurricane [1..5]` | Starts a hurricane out at sea, heading for you. |
| `/storms earthquake <magnitude>` | An earthquake just in front of you, its fault across your view. |
| `/storms tsunami [height]` | Sends a tsunami ashore. |
| `/storms firestorm` | Sets the land alight 40 blocks in front of you. |
| `/storms meteor [diameter]` | Sends a meteor 0.5 to 16 blocks across down in front of you. |
| `/storms landslide`, `avalanche` | Brings down the steepest slope near you, or the snow on a snowy one. |
| `/storms sinkhole [radius]` | Opens a sinkhole in front of you. |
| `/storms volcano` | Wakes a volcano 180 blocks in front of you, raising a mountain if there's none. |
| `/storms supercell <x y z> pinned <radius> [EF0..EF5]` (and `hurricane`, `rainstorm`, `blizzard`, `sandstorm`) | A pinned storm: it stays within that many blocks of where it was placed and never dies away. A pinned hurricane keeps its strength over land, and a pinned supercell given a lowest rating makes tornadoes of at least that rating one after another. |
| `/storms unpin <id>` | Lets a pinned storm go on its way. |
| `/storms list`, `info`, `wind` | What's around, the nearest tornado's details, the wind where you stand and which way storms are moving. |
| `/storms dissipate`, `clear` | Ropes out every tornado, or clears everything away. |

Every command that starts a storm returns its ID. Pinned storms bring no tornado watch (their
tornadoes still bring warnings), stay through a night slept away, and take no natural or
called storm's place.

## Configuration

Almost everything can be tuned or turned off, in game under **Mods → Storms → Config**: how
often and how strong storms are, natural earthquakes, tsunamis and wildfires, block damage from
wind, shaking, floods, fire and volcanoes, whether the wind pushes players (and players flying with another mod's
flight), what the weather controller may call up, and particle detail for slower computers.
Chests, furnaces, beds and signs are safe from tornadoes by default.

**For modpacks:** the `dimensions` setting chooses which dimensions have storms, earthquakes and
floods. By default that's only the overworld. List dimensions by ID, or use `somemod:*` for every
dimension a mod adds and `*` for all of them (those two only take in dimensions with an open sky).
`dimensionFrequencies` then sets how often natural weather comes to each, with entries like
`"somemod:skylands 0"` or `"othermod:* 3"`: a multiplier from 0 (none at all, though commands and
the weather controller still work) to 100.

## For other mods

Storms works with other mods and datapacks without either depending on the other.

- **Attributes**, on every living entity, from 0 to 1: `storms:wind_resistance` (how much of the
  wind's push it shrugs off; at 1 the wind never moves it), `storms:quake_resistance` (how much
  less earthquakes jostle it, and for a player how much less their view shakes) and
  `storms:storm_sight` (how well a player sees through the fog and blowing sand and snow of a
  storm). Set them with `/attribute`, equipment, effects or modifiers; they work on servers too.
- **Storm lightning** carries the entity tag `storms.storm_lightning`.
- **Damage types**: `storms:tornado`, `storms:flying_debris`, `storms:hail` and `storms:tsunami`.
- **Tags**: `storms:wind_immune` (entity types the wind never moves), `storms:tornado_proof` and
  `storms:quake_proof` (blocks storms and earthquakes never touch).

## Links

- [Source code](https://github.com/jdelano/storms)
- [Report a bug or suggest something](https://github.com/jdelano/storms/issues)

Storms is open source under the MIT license.
