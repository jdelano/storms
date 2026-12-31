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
| 1.13.0 | 26.1.2 | 26.1.2.130 | Works with shader packs: fire, tornado funnels, lava, meteors, lightning and waves are drawn on top of an Iris shader pack's picture (they used to vanish with Complementary and others). Tornado funnels rise into a slowly turning wall cloud with no seam at the cloud base. Realistic volcanoes: a lava lake of dark crust plates with glowing seams, a lava fountain of hundreds of incandescent clots on their own arcs, crusted lava bombs, lava flows as orange channels between dark cracked levees. Volcanoes no longer erupt from floating islands. Meteors are seen from over a thousand blocks off, by day and night, with a long glowing train and smoke trail. | [storms-1.13.0.jar](storms-1.13.0.jar) |
| 1.12.0 | 26.1.2 | 26.1.2.130 | A new look, and new disasters. Tornado funnels, lightning, the stormy sea and tsunami waves are drawn by the mod's own shaders, no shader pack needed, and raindrops run down the screen in the rain. Firestorms: wildfires that run before the wind, with real-looking flames, glowing smoke, ash and embers, an orange night sky and smouldering charred logs; rain puts them out in plumes of steam. Volcanoes: a mountain rises out of flat land with a caldera and erupts, with a lava fountain, lava bombs, an ash column and cloud, smooth glowing lava flows and pyroclastic flows. Meteors from half a block to 16 across, with craters, meteorites, fires, earthquakes and tsunamis. Landslides, avalanches and sinkholes. New blocks: charred log, volcanic ash and meteorite. | [storms-1.12.0.jar](storms-1.12.0.jar) |
| 1.11.1 | 26.1.2 | 26.1.2.130 | The weather controller leaves pinned storms out of maxStormsPerDimension, as natural spawning does, so pinned storms no longer keep it from calling up storms. | [storms-1.11.1.jar](storms-1.11.1.jar) |
| 1.11.0 | 26.1.2 | 26.1.2.130 | Pinned storms: the supercell, hurricane, rain storm, blizzard and sand storm commands take pinned and a radius to hold a storm within that many blocks of where it was placed, never dying away, until /storms unpin lets it go. A pinned hurricane keeps its strength over land, and a pinned supercell given a lowest rating makes tornadoes of at least that rating one after another. Commands that start a storm return its ID, and /storms list shows each hurricane's eye and eyewall. A dimensionFrequencies setting makes natural storms and earthquakes more or less common in each dimension, or stops them while commands still work. Other mods can shelter a player or mob from the wind, earthquakes and a storm's fog with three new attributes, and tell a storm's lightning by its storms.storm_lightning tag. | [storms-1.11.0.jar](storms-1.11.0.jar) |
| 1.10.0 | 26.1.2 | 26.1.2.130 | Tornado watches and warnings; sleep through storms unless one is in effect; no wind underground | [storms-1.10.0.jar](storms-1.10.0.jar) |
| 1.9.0 | 26.1.2 | 26.1.2.130 | A prevailing wind that shifts each day, and storms travel with it. A dimensions setting picks which dimensions have storms and earthquakes (only the overworld by default). The wind can push survival players flying with another mod's flight. Every felt earthquake settles some sand into shaken sand, which now goes into the Storm Core. Storms show with shader packs through Iris, drawn with fewer sprites to keep the frame rate up, and stay in front of the water with Improved Transparency. | [storms-1.9.0.jar](storms-1.9.0.jar) |
| 1.8.0 | 26.1.2 | 26.1.2.130 | Tsunamis and storm surge knock down what they flood, carry off trees, sweep people and animals inland, and stop at higher ground. The weather controller can call up every storm, earthquake and tsunami that suits its chunk, and greys out the rest with the reason. Hail stays on the ground longer, and the tornado siren holds its tone before it winds down. | [storms-1.8.0.jar](storms-1.8.0.jar) |
| 1.7.0 | 26.1.2 | 26.1.2.130 | Earthquakes on the moment magnitude scale up to 10.0: strong ones split the ground open along the fault, and a 10 opens a bottomless abyss. Tsunamis after earthquakes at or near the sea, and storm surge flooding when hurricanes come ashore. The flood water drains away afterwards. | [storms-1.7.0.jar](storms-1.7.0.jar) |
| 1.6.0 | 26.1.2 | 26.1.2.130 | Hurricanes: they form over the open ocean and come ashore near players on coasts and islands. A calm, clear eye ringed by a towering eyewall of torrential rain and the strongest wind, rain bands spiralling in, Category 1 to 5 on the radar, and they weaken once over land. New /storms hurricane command and naturalHurricanes, hurricaneFrequency and hurricaneDamage settings. | [storms-1.6.0.jar](storms-1.6.0.jar) |
| 1.5.0 | 26.1.2 | 26.1.2.130 | Snow storms (blizzards, and a Snowstorm mode on the weather controller), ordinary rain storms, sand storms over deserts and badlands, a craftable tornado siren, tornadoes that carry you up the funnel and throw you out the top, shelter from the wind indoors, at most 50 items left by tornadoes, and hail that sinks in water. | [storms-1.5.0.jar](storms-1.5.0.jar) |
| 1.4.0 | 26.1.2 | 26.1.2.130 | Weather radar block: rain and Doppler wind views, storm tracks, tornado warnings and a redstone alarm. Storm clouds are much denser: a solid flat base, a filled-in tower and an anvil. | [storms-1.4.0.jar](storms-1.4.0.jar) |
| 1.3.0 | 26.1.2 | 26.1.2.130 | Pick the tornado's strength, EF0 to EF5, in the weather controller. Called tornadoes come out at exactly the rating picked; an EF5 touches down about 260 blocks away. New server setting controllerMaxEF. | [storms-1.3.0.jar](storms-1.3.0.jar) |
| 1.2.0 | 26.1.2 | 26.1.2.130 | Tornadoes leave twisted logs and twisted timber standing (no more despawning drops), new swirled-grain Twisted Planks, storm core now takes twisted planks | [storms-1.2.0.jar](storms-1.2.0.jar) |
| 1.1.0 | 26.1.2 | 26.1.2.130 | Charged endermen and charged ender pearls, lightning in a bottle, a screen for the weather controller (with a tornado button that asks twice), harder controller recipe | [storms-1.1.0.jar](storms-1.1.0.jar) |
