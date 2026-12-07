# Storms

Realistic supercell thunderstorms and tornadoes for **Minecraft 26.1.2** with **NeoForge**.

Storms roll in across the landscape with a dark base, a slowly rotating wall cloud, rain curtains and
a towering updraft. Some of them put down tornadoes. A tornado's funnel, wind field and damage all
come from the same physical model, so what you see matches what it does. Ropes stay thin, wedges
are huge, and a weak tornado is a funnel that never quite reaches the ground, sitting over a
swirling dust cloud.

## Features

- **Physically modelled tornadoes.** Each one is a Burgers–Rott vortex with:
  - a surface inflow layer and a core updraft;
  - optional suction vortices;
  - stronger winds on its right flank, where its forward motion adds to the spin.

  Wind speeds follow the Enhanced Fujita scale (EF0 to EF5).
- **A real condensation funnel.** The visible funnel is drawn wherever the vortex's pressure drop
  is enough to cool the air to saturation. That makes it wide near the cloud base and narrower
  toward the ground, and it only reaches the ground in strong tornadoes.
- **A life cycle.** A tornado forms under the wall cloud, matures, then ropes out: it thins,
  contorts and fades as the storm's outflow cuts it off.
- **Wind physics for everything.**
  - Players, mobs, items and falling blocks feel quadratic aerodynamic drag, based on their mass
    and the area they present to the wind.
  - Light things are lifted easily. A cow takes an EF3. Crouching players present less area.
  - Fall damage matches the speed you hit the ground at, and mobs slammed into walls get hurt.
- **Structural damage.**
  - Every block fails at a wind speed set by what it's made of: leaves and glass first, then wood,
    then masonry.
  - How exposed a block is matters as well. Roof edges and corners go before walls, and walls go
    before the ground.
  - Violent tornadoes strip the turf off the ground.
  - Torn-off blocks become tumbling debris that flies with the wind and injures whatever it hits
    (damage depends on its kinetic energy), then lands to leave a debris field.
- **Supercell weather.**
  - Rain, thunder and a darkened sky come only near a storm, so you can watch one approach from
    under a clear sky.
  - The storm has a heavy rain core ahead of it and a hail core along that core's edge.
  - Lightning strikes are concentrated under the storm.
  - Rain curtains wrap around the back of the circulation.
  - The vanilla cloud layer fades away while a storm is in view, because supercells grow in mostly
    clear air.
- **Effects.**
  - Volumetric clouds, funnel and debris cloud are drawn with depth-sorted, soft-edged sprites, so
    a tornado stays visible on the horizon past your render distance.
  - Inside the debris cloud the fog is thick and brown.
  - The camera shakes in violent wind.
  - A tornado's roar comes from its direction and is audible from far away.
- **Tornado warnings** in chat when one touches down nearby, with its distance, direction and
  speed.
- **Storm remnants and a weather controller.** Storms leave things behind that you can't get any
  other way. Collect them to build a weather controller, a block that sets the weather in its chunk.

## Storm remnants

| Item | How to get it |
|---|---|
| **Twisted Timber** | Left behind where a tornado tears apart something wooden: planks, logs, stairs, slabs, fences, gates, doors and trapdoors. Look through the debris field after a tornado has gone through a house or a wood. |
| **Hailstone** | Falls around you while you stand in a storm's hail core, the band of big hail just ahead of the updraft. Hailstones melt after a minute on the ground, so pick them up quickly (and wear a helmet: big hail hurts). |
| **Bottled Rain** | Stand out in a storm's rain and use an empty glass bottle on the rain, the way you'd collect dragon's breath. Ordinary rain doesn't count: it has to be a supercell's rain core, a thunderstorm, or a chunk whose weather controller is set to thunderstorm. Using the bottle on water still fills it with water. |

## The weather controller

Crafting it takes two steps.

**Storm Core**

| | | |
|---|---|---|
| Hailstone | Bottled Rain | Hailstone |
| Twisted Timber | Nether Star | Twisted Timber |
| Hailstone | Bottled Rain | Hailstone |

**Weather Controller**

| | | |
|---|---|---|
| Netherite Ingot | End Crystal | Netherite Ingot |
| Lightning Rod | Storm Core | Lightning Rod |
| Netherite Ingot | Heart of the Sea | Netherite Ingot |

Place it anywhere in a chunk and use it to cycle the chunk's weather. Sneak while using it to go
backwards.
- **Natural:** the controller is off and the chunk has the world's weather.
- **Clear skies:** no rain falls in the chunk, even in a world-wide storm. From inside it you can
  watch the rain come down just past the chunk's edge. It also shields the chunk: tornadoes can't
  damage its blocks or push anything inside it, and hail and storm lightning stay out.
- **Rain:** it rains in the chunk even when the rest of the world is dry. Crops get watered,
  cauldrons fill and fires go out.
- **Thunderstorm:** rain plus a lightning strike somewhere in the chunk every 12 seconds or so.
  Lightning starts fires, so put up a lightning rod to catch it. Rods in or near the chunk attract
  the strikes. A thunderstorm chunk also counts as storm rain for bottling.

Only one controller can run a chunk: switching one on switches off any other in the same chunk.
The block needs a diamond pickaxe to mine, resists explosions and can't be pushed by pistons.

All textures, sounds and the logo are generated procedurally by `tools/generate_assets.py`.

## Installing

1. Install NeoForge for Minecraft 26.1.2.
2. Build the mod (see below) or take a release jar.
3. Drop `storms-<version>.jar` into your `mods` folder.

The mod has to be installed on both the client and the server.

## Commands

| Command | What it does |
|---|---|
| `/storms tornado [EF0..EF5\|random] [x y z]` | Touches down a tornado. By default it appears 140 blocks in front of you and heads your way. |
| `/storms supercell [x y z]` | Starts a developing supercell, which may later produce tornadoes on its own. |
| `/storms list` | Lists the storms in this dimension. |
| `/storms info` | Reports the nearest tornado's rating, peak wind, width, distance, motion, life stage, central pressure drop and number of suction vortices. |
| `/storms wind` | Reports the wind speed where you stand. |
| `/storms dissipate` | Makes every tornado rope out. |
| `/storms clear` | Removes all storms immediately. |

The spawning, `dissipate` and `clear` subcommands need operator permission.

## Configuration

Server settings live in `serverconfig/storms-server.toml` (per world). Client settings are in
`config/storms-client.toml`. Both can also be edited in game, under **Mods → Storms → Config**.

**Storms**
- `naturalStorms` turns natural storm formation on or off.
- `maxStormsPerDimension` caps how many storms can exist at once.
- `spawnChanceThunder`, `spawnChanceRain` and `spawnChanceClear` set how often storms form in each
  kind of weather.
- `tornadoChance` controls how likely a storm is to produce a tornado.
- `speedMultiplier`, `lifetimeMultiplier` and `sizeMultiplier` scale how fast storms move, how long
  they last and how big they are.
- `efWeights` and `maxEF` control how strong natural tornadoes are. The defaults favour exciting
  tornadoes. Set `efWeights` to `[55, 30, 10, 3.5, 1, 0.1]` for real-world odds.
- `tornadoWarnings` turns the chat warnings on or off.

**Damage**
- `blockDamage` turns block damage on or off.
- `blockSamplesPerTick` trades performance against thoroughness.
- `damageBlockEntities` is off by default, so chests, furnaces, beds and signs are safe.
- `maxDebrisEntities` caps the number of flying debris blocks.
- `debrisPlaceChance` and `debrisDropChance` control what happens to debris when it lands.
- `twistedTimberChance` is the chance that a wooden block a tornado tears apart leaves twisted
  timber behind.

**Entities**
- `affectEntities` and `affectPlayers` control who the wind can push.
- `affectCreativePlayers` is off by default.
- `debrisHurts` and `impactDamage` control injuries from debris and from being slammed into walls.

**Weather**
- `lightning`, `lightningFire` and `hailDamage`.
- `hailstones` turns falling hailstones on or off.

**Weather controller**
- `controllerShield` lets a controller set to clear skies shield its chunk from storms.
- `controllerLightning` lets a controller set to thunderstorm call down lightning.

**Client**
- `funnelDetail` and `cloudDetail` set particle density. Lower them on slower computers.
- `debrisParticles` shows or hides small debris chunks.
- `localWeather` controls the rain and darkening near storms.
- `cameraShake` turns camera shake on or off.
- `renderDistance` sets how far away tornado effects are drawn.

Blocks in the `storms:tornado_proof` block tag are never damaged. Entities in
`storms:wind_immune` are never moved by the wind; this covers bosses, ghasts and armor stands by
default.

## The physics, briefly

- **Wind field.** Tangential wind follows the Burgers–Rott profile, peaking at the core radius.
  It is reduced by surface friction near the ground and fades out above the cloud base.
  - Near the surface, air spirals inward at about 35° to the circle.
  - It rises in the core and sinks a little in a ring around it.
  - The tornado's forward motion adds to the winds on its right flank.
  - Gusts come from about 24% fractal turbulence.
- **Funnel shape.** The pressure deficit comes from cyclostrophic balance. The funnel's edge at
  each height is where that deficit equals the pressure drop needed to lift air to its
  condensation level, ρ·g·(LCL − z). So the shape of the funnel is predicted by the model, not
  drawn by hand.
- **Drag.** Bodies feel drag F = ½ ρ C<sub>d</sub> A |v<sub>rel</sub>| v<sub>rel</sub>.
  - This is integrated implicitly, so even very light objects stay stable.
  - It is scaled to Minecraft's gravity, so terminal velocities match real ones.
  - It replaces vanilla's air friction while an entity is airborne.
- **Damage.** Each block's failure speed comes from:
  - indicators like those used in Enhanced Fujita surveys, for common materials;
  - its hardness and blast resistance, for everything else;
  - its exposure, as a multiplier.

## Building and testing

You need a JDK 25.

```bash
./gradlew build
```

The jar ends up in `build/libs/`. Unit tests for the vortex, drag and storm life-cycle physics run
as part of the build.

```bash
./gradlew runClient
```

That starts a development client.

```bash
./gradlew runAutotest
```

That runs an automated in-game check:
1. It creates a fresh world and spawns an EF4 tornado.
2. It flies the camera around the tornado and saves screenshots to
   `run-autotest/screenshots/`.
3. It places a weather controller and tries each setting. It checks where it rains, bottles some
   storm rain, and confirms the recipes are loaded.
4. It logs the simulation state, the remnants left on the ground and the frame rate, then quits.

The harness lives in `src/devtest` and is never packaged into the mod jar.

## License

MIT
