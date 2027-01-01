# Storms

Realistic supercell thunderstorms and tornadoes for **Minecraft 26.1.2** with **NeoForge**, along
with ordinary rain storms, blizzards in snowy places, sand storms in the desert and hurricanes on
the coast. The ground isn't safe either: earthquakes up to magnitude 10 split it open, and
tsunamis and storm surge flood the coast.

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
  - Caught in a strong tornado's core, you're carried up the funnel, circling it, and thrown out of
    its top. The fall is deadly without an elytra, slow falling or water to land in.
  - Walls and a roof shelter you. Indoors you stay put until the tornado tears your shelter away,
    instead of being dragged through the walls.
  - The wind only reaches you along open air from the sky. It fades a few blocks into a cave or a
    tunnel, and down in a mine or a sealed cellar there is none at all, and no wind noise either.
- **Structural damage.**
  - Every block fails at a wind speed set by what it's made of: leaves and glass first, then wood,
    then masonry.
  - How exposed a block is matters as well. Roof edges and corners go before walls, and walls go
    before the ground.
  - Violent tornadoes strip the turf off the ground.
  - Torn-off blocks become tumbling debris that flies with the wind and injures whatever it hits
    (damage depends on its kinetic energy), then lands to leave a debris field.
  - Tornadoes leave at most 50 dropped items lying around at once, and those despawn after two
    minutes, so a big tornado doesn't flood the world with items and make it lag. What spills out
    of a chest is never thrown away.
- **Supercell weather.**
  - Rain, thunder and a darkened sky come only near a storm, so you can watch one approach from
    under a clear sky.
  - The storm has a heavy rain core ahead of it and a hail core along that core's edge.
  - Lightning strikes are concentrated under the storm.
  - Rain curtains wrap around the back of the circulation.
  - The vanilla cloud layer fades away while a storm is in view, because supercells grow in mostly
    clear air.
- **More kinds of storm.**
  - **Rain storms** are the everyday kind: a wide, grey deck with rain falling in heavier cells,
    gusty wind, and thunder and lightning in about two out of three. They never make hail or
    tornadoes. They form on top of the supercells, so tornadoes come just as often as before.
  - **Blizzards** form where it snows. Heavy, wind-driven snow closes the view in to a few blocks,
    and drifts pile up several layers deep. Under a roof the view clears.
  - **Sand storms** form over deserts and badlands: a wall of dust 500 to 700 blocks long and 55
    to 80 high, moving fast. It brings no rain, but a gale hits as the wall arrives, and inside it
    the air turns brown and you can see only about 16 blocks.
  - **Hurricanes** form only out over the open ocean and come ashore near players on coasts and
    islands, or anywhere with a large body of open sea within about 500 blocks. A hurricane is a
    spiral of cloud and rain 1400 to 1900 blocks across, rated from Category 1 to 5 by its wind.
    In the middle is the eye: calm, with clear sky above and a towering wall of cloud all round.
    Around it the eyewall has the heaviest rain and the strongest wind, and the fog closes in to a
    few dozen blocks. Bands of rain spiral in toward it, with breaks between them. Once ashore, cut
    off from the warm sea, a hurricane loses about half its strength every four minutes and breaks
    up. Its wind strips the leaves off trees, flattens tall grass and flowers and breaks glass, but
    leaves crops and buildings alone.
- **A prevailing wind.** Storms don't all come from the same way. Each Minecraft day the wind
  settles into a new direction, and supercells, rain storms and blizzards drift with it, wherever
  they come from: naturally, from a weather controller or by command. As in the mid-latitudes it
  most often blows from the south-west or the west, less often from the north-west or the south,
  and now and then from anywhere. Near the end of the day it swings round to the next day's
  direction over a couple of minutes. `/storms wind` tells you which way storms are moving.
  Sand storms blow in from any direction.
- **Earthquakes** on the moment magnitude scale (the modern Richter scale), from 1.0 to 10.0.
  - Small ones rattle the camera. Big ones shake the land for up to a minute.
  - Strong shaking brings down whatever has nothing underneath it: ceilings, roofs, bridges,
    overhangs and cave roofs. Wood gives way at intensity VIII and stone at IX. Glass breaks, and
    mobs and items are thrown about.
  - From magnitude 6.5 the fault breaks the surface and tears open across the land, faster than
    you can run, with the blocks along it dropping in. At 7 it is a crack, at 8 a chasm, at 9 a
    gorge 50 blocks deep, and at 10 an abyss a dozen blocks across and 2.5 kilometres long that
    goes right through the bottom of the world.
  - Aftershocks follow.
  - Every earthquake you feel settles some of the sand and red sand around you into **shaken
    sand**, in patches. Light shaking settles the top block here and there; the harder it shakes,
    the more of it settles and the deeper, down to three blocks, and from intensity VII or so all
    of it does.
  - Natural earthquakes are rare and mostly small, as in the real world.
- **Tsunamis.** An earthquake of 6.5 or more in or near the sea sends a tsunami ashore, with a
  warning of when it will arrive and how high it will be.
  - Its front races in across the sea as a straight line of white water, with a roar: a wall
    coming in square, as a tsunami from a far-off earthquake does, not a ring spreading round
    you.
  - Near the coast it's worked out as water really moves, with 2D shallow-water physics over the
    real sea bed and land. First the sea draws back off the shore, baring the sea bed (the water
    really goes). Then three waves come in, each smaller than the last. Each slows and grows as
    the sea shallows, breaks into a churning front of white water, and runs up the land as far as
    its momentum carries it: a couple of blocks for a 7 and twenty or more for a 9. It pours inland
    through doorways, between the trees (and knocks them down) and round houses, fills the hollows,
    and drains back out to sea; what's left on the land soaks away. It tears out grass, flowers,
    crops, saplings, sugar cane and the like as it goes, leaving nothing of them behind.
  - The waves come in only across open sea, from the side the tsunami comes from: they go round
    headlands, islands and hills, never through them, and a bay or lake behind the land isn't
    flooded from behind. A bay turned away from the wave still gets it, coming in round the land
    through its mouth. Fast water scours the land a little as it goes, stripping the odd block
    of sand, gravel or soil.
  - The water is worked out round each player, over the ground as the server sees it (sent to the
    client), so the water you see is the water that strikes, and it keeps in step with the server
    even when the server is busy. Flying off a long way moves the stretch worked out along with
    you, the water carrying on where the old and new stretches overlap.
  - It's drawn as real water: a rolling surface that reflects the sky, deep blue-green over the
    sea, greener in the shallows and a brown torrent of mud over the land (a wave coming in from
    the sea is clear and white; it browns only once it has churned over the ground, picking up
    the mud it carries along, and the backwash carries brown water back out), laced with foam that
    streams along with the current. Over the land and the shallows it's drawn only, not built of
    water blocks, so it never looks blocky and costs little: it still sweeps you along, knocks
    things down and breaks through floors, and you float up in it, run out of air if you're held
    under, and can hardly see under its muddy water. The sea's drawback is real, and water that
    pours through a broken floor into a cave is real water. Storm surge is drawn the same way.
  - It hits everything in its way with the weight of the water over it and the push of its
    current: the faster the water runs, the harder it strikes (its speed counts as so much more
    depth, as the pressure of water brought up short against a wall), so a fast, breaking rush
    hits far harder than still water as deep. Plants, leaves and glass go first, then fences,
    doors, planks and logs in a couple of blocks of fast water, brick, stone and iron only in deep,
    fast water, and a single wall of obsidian only under a wave of thirty blocks or so. How thick a
    wall is counts as much as what it's made of: each layer behind a block, the way the water
    runs, holds nearly as much again, so a wall three thick holds nearly three times the water,
    and obsidian three thick stands against any tsunami. Whatever stood on a block that gives way
    comes down with it, and what's knocked down no longer holds the water back.
  - A wall about to go cracks first: for a second or two the water forces its way through the
    gaps between its blocks, spraying out on the dry side in jets as fast as the depth of water
    behind drives them, then it gives way in a burst. A wall that holds, but only just, leaks too.
  - The water is heavy: a floor only a block or two thick over a cave or cellar gives way under
    it (a block of dirt or wood under a few blocks of water), and the flood pours in.
  - A tree hit hard enough snaps and goes over: its crown is stripped away and its trunk falls
    downstream, left lying on the ground as driftwood.
  - It stops at anything higher than itself: a hill, a cliff, or a wall too strong for it. A stone
    wall two blocks thick holds back water about twelve blocks deep, and stays dry behind.
  - People and animals caught in it are knocked off their feet by the front, carried inland while
    the water rises and swept back out to sea as it drains. Flying in creative is safe.
- **Storm surge.** A hurricane coming ashore piles the sea up over low-lying coasts: a couple of
  blocks for a Category 1, six or seven for a Category 5, highest on the storm's right-hand side
  where its wind blows onshore. Its water knocks things down the way a tsunami's does, a little
  less hard, and carries you along.
  - The surge runs on the same shallow-water simulation as a tsunami: the raised sea pours in
    over the low ground, round what stands in its way, into hollows and up valleys, and drains back
    out when the storm moves on. Like a tsunami's, its water is drawn, not built of water blocks, a
    muddy brown over the land: it never looks blocky, it floats you up and carries you along, you
    run out of air under it, and it cracks walls and breaks through thin floors, pouring real water
    into what lies below. Far from any player it floods with real water blocks, all remembered and
    drained away afterwards.
- **Firestorms.** Wildfires break out in hot, dry country (savanna, badlands and the like), now and
  then elsewhere that's warm, and where a storm's lightning strikes dry ground out of the rain.
  - A fire runs before the wind: fast downwind, slowly against it, and not at all across water,
    sand, rock, bare ground or land it has already burned. Grass flashes over; in a wood the
    crowns burn on long after the front has passed. In a strong wind, sparks carried ahead start
    spot fires beyond the front.
  - The flames are drawn by Storms' own shader, which needs no shader pack: glowing gas licking up
    in tongues that break away as they rise, bright yellow at their roots and red at their tips,
    many to every patch of fire, low in the grass and towering over the trees where the crowns
    burn, leaning before the wind. The burning ground beneath them is speckled with embers. A
    column of smoke boils up from each stretch of the front and bends over downwind.
  - The fire lights up the smoke over it. At night a big fire turns the whole sky around it
    orange-red, with the trees standing black against the glow, and the smoke above the flames
    glows far up.
  - Sparks stream up off the flames and drift away on the wind, cooling from white-hot to red. Ash
    drifts down in the smoke for a long way downwind, and under the plume a brown haze closes in.
    The flames crackle and roar.
  - It burns the land as it passes: grass to bare dirt, plants and leaves away, and tree trunks to
    smouldering charred logs. Anyone caught in the flames is set alight.
  - Rain puts it out: a storm's rain, a weather controller's, or the world's own. Where it was
    doused, huge plumes of white-grey steam and smoke rise straight up for a hundred blocks and
    more, spreading into a cloud of ash over the burn, and ash falls thick beneath.
- **Volcanoes.** `/storms volcano` wakes one.
  - Where there's no mountain to erupt from, it raises its own. The ground shakes as in a great
    earthquake, and over 45 seconds a mountain heaves up out of the land, some 60 blocks high and
    170 across, its middle first, carrying anyone on it up with it. Soil and grass ride up on its
    lower slopes; higher up it's bare gravel, tuff and andesite, and black basalt and blackstone
    near the top. At the end its summit caves in to a caldera, a lava lake in its floor. Where there
    is a mountain, it erupts from the top of it, blowing out a caldera there. It goes by the ground
    held up from below, so a floating island or an overhang overhead isn't taken for a mountain.
  - It wakes, venting steam and ash, then erupts for four minutes. The lava lake in the caldera is
    a skin of near-black crust broken into drifting plates, their seams glowing orange-red, with
    patches of churning melt where the crust has foundered and a bright, spattering band where it
    meets the shore. A lava fountain plays over it: hundreds of clots of incandescent lava flung up
    on their own arcs, densest and hottest at the root, cooling from yellow-orange to deep red as
    they rise and fall back, each blurred into a streak along its flight, lighting the air around
    it. Lava bombs fly out on their arcs, crusted dark over their glow and trailing smoke, and burst
    in sparks where they land. An ash column climbs nearly 300 blocks, lit by lightning inside it, spreading at
    its top into a cloud of ash that drifts downwind over the land for hundreds of blocks. Under
    it the day turns to a dim, dirty grey-brown gloom, you can see only a few dozen blocks, and
    ash falls thick, settling over the land in layers of volcanic ash like snow that never melts.
  - Lava flows break out on the flanks one after another and creep down the mountain, quickly on
    the steep slopes and slowly on the flat, and on across the land. They're drawn by Storms' own
    shader, not as Minecraft lava. A flow stands a block or two thick, lumpy with clinker and
    pressure ridges, its sides and front steep banks of rubble: a channel of orange melt down the middle, drawn out into streaks
    along the flow, dark skins streaming on it and torn rafts of crust riding down, with thin bright
    seams where it shears past its levees, and levees of near-black, rubbly crust glowing red
    through only some of their cracks, most of them near the channel. The cooler it gets, the narrower the channel, and
    banks of dark, cooled rock go down to the ground. It's one smooth surface that pours over the land, not blocks: over a
    stepped slope it runs as a sheet, not down the steps. The front bulges forward, its skin
    cracking open. Lava ponds up behind a low rise and spills over it, and a flow that stops cools
    to dark rock veined with red. The ground under a flow turns to blackstone and basalt, the
    trees in its path burn away, and the woods beside it burst into a wildfire. Where a flow
    reaches the sea it's quenched to obsidian and basalt in billows of steam.
  - Now and then a pyroclastic flow, a boiling avalanche of searing ash and gas, pours down one
    side of the mountain faster than anyone can run, setting alight everything it passes over,
    and leaves ash behind it as its cloud lifts off the land.
  - The eruption wanes, the flows stop and cool, and the ash cloud thins away. The mountain, its
    caldera and the rock the lava laid stay.
- **Meteors.** `/storms meteor [diameter]` sends one down, from half a block across to sixteen, and
  small ones fall naturally now and then, a safe way off.
  - It lights up high in the sky and streaks in over eight seconds: a blinding fireball shedding
    sparks, a glowing train of plasma behind it and a long smoke trail that lingers and spreads.
    It's seen from the moment it lights up, a thousand blocks off and more, far beyond your render
    distance and through the haze, by day as well as by night.
    A big one breaks up as it comes in, and the fragments strike around it on their own trails.
  - It strikes in a flash that whites out the view, a fireball that rises into a column of dust
    and smoke with a billowing head, and a ring of dust racing out over the ground. Glowing debris
    and rock fly out. The boom arrives as long after the flash as sound takes to travel, louder,
    deeper and heard further the bigger it was: from a sharp crack for a pebble to a rolling
    thunder heard two thousand blocks away.
  - It blasts out a crater nine to fifteen times its size: a bowl with a raised rim, its floor
    scorched to basalt and blackstone, ejecta thrown out over the land around, and the meteorite
    at the bottom, still glowing hot. The blast knocks down and burns whatever's near, the land
    around it goes up in a wildfire, and it sets off an earthquake: magnitude 3 for a meteor a
    block across, 6.2 for one ten across, and enough to split the ground for the biggest. Its
    shock can bring down slopes and snow nearby.
  - Into the sea, it throws up a great plume of steam and spray instead, and a big one sends a
    tsunami ashore.
- **Landslides.** A steep slope gives way: a slab of soil and rock breaks off and races down it
  under a rolling cloud of brown dust, tumbling rocks, snapping trees, sweeping along anything
  caught in it, and piles up in a heap at the bottom. Slopes come down in strong earthquakes,
  near big meteor strikes and now and then in heavy rain. `/storms landslide` brings down the
  steepest slope near you.
- **Avalanches.** On a snowy mountain, a slab of snow breaks away and races down far faster than a
  landslide, under a towering white powder cloud, snapping the trees in its path, and ends in a
  deep pile of snow far out across the flat. They come in blizzards, in earthquakes and near big
  meteor strikes. `/storms avalanche` sets one off on the nearest snowy slope steep enough.
- **Sinkholes.** The ground cracks and rumbles over a hollow for a few seconds, then gives way all
  at once into a deep, sheer shaft, trees and ground tumbling in and dust boiling up, its ragged
  edges crumbling away for a while after. Where it goes below the water table it floods. They
  open now and then away from mountains and the sea. `/storms sinkhole [radius]` opens one.
- **Effects.**
  - A tornado's funnel and debris cloud are 3D shapes drawn with Storms' own shaders, which need
    no shader pack. The funnel's cloud turns with the vortex and creeps up it in billows, bands
    and fine striations, thinning to a ragged edge. Its top is lost up inside the wall cloud, a
    broad, lowered collar of cloud turning slowly under the storm's base, so there's no line where
    the funnel ends and the cloud begins. Its foot is stained by the dust it raises, and the debris
    cloud churns around it in the colour of the ground it's tearing up. Both stay visible on the
    horizon past your render distance.
  - Lightning is a thin, jagged channel from the cloud base to the ground, with a blinding core,
    a soft glow and branches that die out in mid-air. It flickers through its return strokes,
    lights up the cloud above it, and can be seen from as far away as the bolt is sent to you,
    not only within 64 blocks. Between strokes a thunderstorm flickers with lightning inside the
    cloud, sometimes crawling along its underside, and each flash is followed by thunder as long
    after it as the sound takes to arrive.
  - In a storm's wind, the sea around you heaves in choppy waves running with the wind, dark under
    the storm and grey where it mirrors the sky, with whitecaps, foam streaking out along the wind
    and surf on the shore.
  - A tsunami comes in as a wave: its crest curls over and pitches forward, white water pours off
    the lip and boils at its foot, a sheet of foam races out ahead and spray is torn off the top.
    Where it slams into a cliff it throws a curtain of spray up the face, and the water it floods
    churns white.
  - Out in the rain, drops land on the screen as on a windshield, more when you face into the wind
    or look up. They gather and run together, and the heavy ones run down the glass, or sideways in
    a strong wind, leaving a trail of little drops. Under cover they dry off, and under water
    they're gone (`screenRaindrops` in the client settings turns them off).
  - A storm is a solid mass of cloud: a flat, dark base, a tower filled in from the inside, and a
    flat anvil spreading downwind from its top.
  - Inside the debris cloud the fog is thick and brown.
  - The camera shakes in violent wind.
  - A tornado's roar comes from its direction and is audible from far away.
- **Tornado watches and warnings.** A supercell decides as it forms whether it will make
  tornadoes. If it will, everyone within 1200 blocks gets a tornado watch in chat, with where the
  storm is and where it's heading. When a tornado touches down, everyone within 900 blocks gets a
  tornado warning. You hear when each one ends, too.
- **Sleeping through storms.** You can sleep while a storm thunders overhead, by day as well as by
  night, as in a vanilla thunderstorm. You can't sleep during a tornado watch or warning, and one
  wakes you if it goes out while you sleep. If there's no watch or warning, you can sleep. The
  storms have blown over by morning.
- **A weather radar.** A block that shows the storms around it the way a weather service does,
  with rain and hail, snow, dust, hurricanes, Doppler winds, hook echoes and tornado markers. It sounds an
  alert and gives off a redstone signal when a tornado comes near.
- **A tornado siren.** A block that wails across the land whenever a tornado is near.
- **Storm remnants and a weather controller.** Storms leave things behind that you can't get any
  other way. Collect them to build a weather controller, a block that sets the weather in its chunk
  and calls up any storm, earthquake or tsunami that could happen there.
- **Charged Endermen.** Lightning turns an enderman into a tougher, crackling charged enderman,
  and they roam during thunderstorms. They drop charged ender pearls.

## Storm remnants

| Item | How to get it |
|---|---|
| **Twisted Logs and Twisted Timber** | Blocks left standing where a tornado tore through wood (see below). Look through what's left of a house or a wood after a tornado. |
| **Hailstone** | Falls around you while you stand in a supercell's hail core, the band of big hail just ahead of the updraft. Hailstones melt after three minutes on the ground, so pick them up before then (and wear a helmet: big hail hurts). Hail that falls into water sinks. |
| **Bottled Rain** | Stand out in a storm's rain and use an empty glass bottle on the rain, the way you'd collect dragon's breath. Ordinary rain doesn't count: it has to be a supercell's rain core, a thunderstorm, or a chunk whose weather controller is set to thunderstorm. Using the bottle on water still fills it with water. |
| **Lightning in a Bottle** | Use an empty glass bottle on a charged creeper (one that's been struck by lightning). The bottle takes its charge, and the creeper, now an ordinary creeper, comes after you. Get away before it blows up! |
| **Charged Ender Pearl** | Dropped by a charged enderman when a player kills it (see below). |
| **Shaken Sand and Shaken Red Sand** | Sand and red sand an earthquake has shaken and packed down. Every earthquake you feel settles some of the sand within about 48 blocks of you, the top block here and there in light shaking and more of it, deeper, in strong shaking. Be in a desert or on a beach when one comes, or lay sand out around you and wait. Dig it with a shovel. It falls like sand, cactus and sugar cane grow on it, and it smelts into glass. |

## Twisted wood

A tornado peels wooden things apart from the outside in. Whenever it tears a wooden block away, the
logs and planks that block was attached to can be wrenched and **twisted where they stand**: logs
become **twisted logs**, lying the same way, and planks become **twisted timber**. So after a
tornado has gone through a wooden house, the roof and outer boards are gone, and what's left of
the walls is twisted timber. Trees are left as twisted, half-debarked trunks. This is a real
damage pattern: strong tornadoes strip the bark off trees.

Twisted wood is anchored better than fresh wood, which is why it was still standing. Only the core
of an EF3 or stronger tornado can carry it off, so a strong, direct hit can still sweep a house
clean. Because it's left as blocks, not items, it waits for you as long as you need, so there's no
rush.

| Block | Mine it with an axe and you get |
|---|---|
| **Twisted Log** | the twisted log. Craft it into 4 twisted planks. |
| **Twisted Timber** | twisted planks. With Silk Touch, the twisted timber block itself. |
| **Twisted Planks** | the twisted planks. |

Twisted planks are ordinary planks with the storm's swirl in their grain. Build with them, or use
them in any recipe that takes planks (sticks, crafting tables, chests and so on). They also burn as
fuel. Twisted logs can be burned into charcoal. All three blocks burn like wood. A weather
controller set to clear skies protects the wood in its chunk from being twisted.

## Charred logs and volcanic ash

A firestorm leaves the trunks of the trees it burned standing as **charred logs**: blackened wood
cracked into blocks like charcoal. Fresh from the fire they smoulder, the cracks glowing red,
orange and yellow and pulsing with the heat, giving off smoke, sparks and ash, and they're too hot
to stand on: like magma, they burn whatever walks on them unless it sneaks. They cool in a few
minutes, at once beside water and sooner in the rain, and are then safe. Charred logs drop
themselves when broken with an axe, and craft into two charcoal. They don't burn again.

A **meteorite** lies at the bottom of every meteor's crater: iron and nickel from space, dark and
pitted, flecked with bright metal. Fresh from its fall it glows hot in its cracks and burns
whatever stands on it, cooling in a few minutes (at once with water against it). Mine it with a
stone pickaxe or better and smelt it into two iron ingots.

**Volcanic ash** settles out of an eruption's cloud in layers, deepest near the volcano, like snow
that never melts. Dig it with a shovel; each layer drops one ash, and ash places in layers as snow
does.

## The Charged Enderman

When lightning strikes an enderman, it becomes a **charged enderman**: violet and blue sparks
crackle over its body, and it is much tougher than an ordinary enderman.
- It has 60 health, against an ordinary enderman's 40. It hits for 10 instead of 7 and moves a
  little faster.
- Rain and water don't hurt it, so it doesn't teleport away from a storm.
- Lightning heals it.
- Each hit throws off sparks.

Charged endermen also spawn on their own, but only out under the open sky during a thunderstorm.
That can be a world-wide thunderstorm, a supercell's rain core, or a chunk whose weather
controller is set to thunderstorm. A weather controller lights up the area around it, and
monsters don't spawn in light, so build a farm toward the edges of a thunderstorm chunk, away
from the controller.

When a player kills a charged enderman, it always drops one **charged ender pearl**, plus
sometimes an ordinary ender pearl (Looting helps with that one). Use a charged enderman spawn egg
in creative mode to make one directly.

## The weather controller

Crafting it takes two steps.

**Storm Core**

| | | |
|---|---|---|
| Hailstone | Bottled Rain | Hailstone |
| Twisted Planks | Nether Star | Twisted Planks |
| Shaken Sand | Lightning in a Bottle | Shaken Sand |

Shaken red sand works as well as shaken sand.

**Weather Controller**

| | | |
|---|---|---|
| Netherite Ingot | End Crystal | Netherite Ingot |
| Charged Ender Pearl | Storm Core | Charged Ender Pearl |
| Netherite Ingot | Heart of the Sea | Netherite Ingot |

Place it anywhere in a chunk and use it to open its controls. Click one of the five weather cards
to choose the chunk's weather. The setting in use has a gold outline, and pointing at a card
explains what it does.
- **Natural:** the controller is off and the chunk has the world's weather.
- **Clear skies:** no rain falls in the chunk, even in a world-wide storm. From inside it you can
  watch the rain come down just past the chunk's edge. It also shields the chunk: tornadoes can't
  damage its blocks or push anything inside it, and hail and storm lightning stay out.
- **Rain:** it rains in the chunk even when the rest of the world is dry. Crops get watered,
  cauldrons fill and fires go out.
- **Thunderstorm:** rain plus a lightning strike somewhere in the chunk every 12 seconds or so.
  Lightning starts fires, so put up a lightning rod to catch it. Rods in or near the chunk attract
  the strikes. A thunderstorm chunk also counts as storm rain for bottling.
- **Snowstorm:** heavy snow in the chunk, even in a warm biome. It drifts deep, still water
  freezes, and you can barely see a few blocks.

**Calling up a storm.** The bottom half of the controls calls up a storm to watch. A row of
tiles picks what: a tornado, a supercell, a rain storm, a blizzard, a sand storm, a hurricane, an
earthquake or a tsunami. Only what could really happen where the controller stands can be
picked. The rest are greyed out, and pointing at one tells you why:

| Tile | Needs |
|---|---|
| Tornado, supercell | A biome where it rains and is neither too cold nor too hot (not a desert, savanna or snowy biome) |
| Rain storm | A biome where it rains |
| Blizzard | A biome where it snows |
| Sand storm | A desert or badlands |
| Hurricane | Warm ocean within about 500 blocks |
| Earthquake | Nothing: earthquakes can strike anywhere |
| Tsunami | Ocean within about 500 blocks |

Under the tiles, a row of coloured chips picks the strength, where there is one to pick: a
tornado's rating, EF0 (blue, the weakest) to EF5 (purple); a hurricane's category, 1 to 5; an
earthquake's magnitude, 5 to 10; a tsunami's height, 3 to 30 blocks. Pointing at a chip tells you
what it means: wind speeds and damage, how hard the ground shakes and how long the fault is, or
how far inland the water runs. A tornado comes out at exactly the rating you picked. The screen
remembers your choices until you quit the game.

Then click the button under the chips. It takes two clicks: the first turns the button red and
asks you to click again, and if you don't, it resets after five seconds. What you called comes the
way it would on its own, close enough to watch:
- A **tornado** touches down 180 blocks away, or farther for the very widest (about 260 blocks for
  an EF5), and travels across, not toward the controller, so it passes by. Tornadoes do wander,
  though, and anything in their path is fair game, so don't call one next to something you want
  to keep.
- A **supercell**, **rain storm**, **blizzard** or **sand storm** builds up a few hundred blocks
  upwind (to the southwest or west) and heads over the controller.
- A **hurricane** forms 520 blocks out to sea, already at full strength, and heads straight in,
  its storm surge flooding the coast.
- An **earthquake** strikes just beyond the controller as you face it, its fault running across
  your view: about 50 blocks away for a magnitude 10, so you can watch the ground split open
  without falling in.
- A **tsunami** rises 400 blocks out in the ocean and heads for the shore. Get to high ground.

A server can turn each group off: `controllerTornadoes` for tornadoes, `controllerStorms` for the
other storms, and `controllerQuakes` for earthquakes and tsunamis. It can also cap the strongest
tornado players may call with `controllerMaxEF` and the strongest earthquake with
`controllerMaxMagnitude`: the chips above the cap are greyed out.

Only one controller can run a chunk: switching one on switches off any other in the same chunk.
The block needs a diamond pickaxe to mine, resists explosions and can't be pushed by pistons.

## The weather radar

| | | |
|---|---|---|
| | Lightning Rod | |
| Glass Pane | Compass | Glass Pane |
| Iron Ingot | Redstone Dust | Iron Ingot |

Use the radar to open its screen. The round scope on the left is a map with the radar at its
centre and north at the top. The beam sweeps round every four seconds and refreshes the map as it
passes, the way a real radar's display does. Point at the scope to read what's at that spot: how
far away it is, in which direction, and what the radar sees there.

The buttons on the right switch between two views and three ranges (256, 512 or 1024 blocks to
the edge):
- **Rain** shows how hard it rains, in the colours weather services use. Blue is drizzle, green is
  rain, yellow and orange are heavy rain, red is a downpour, and pink, purple and white are hail.
  Snow has a scale of its own in pale to deep blue, and blowing dust one in tan to brown: a sand
  storm shows as a long brown arc, sharpest along its leading edge. A hurricane shows as a ring of
  red round an empty eye, with bands of green and yellow spiralling in toward it; the panel gives
  its category and wind.
  A supercell's rain curls round its spinning updraft into a hook, the "hook echo", with a clear
  notch beside it where warm air flows in. A strong tornado lofts so much debris that it shows as a
  small, bright "debris ball" at the hook's tip. The colours are measured in dBZ: how strongly the
  rain and hail reflect the radar's pulses.
- **Wind** shows the wind blowing toward the radar (green) or away from it (red), as a Doppler
  radar measures it. A storm that spins blows toward the radar on one side and away on the other,
  so bright red right beside bright green means rotation, and that's where tornadoes come from.

Each storm is marked with a ring and its number, and a track showing where it will be every 15
seconds for the next minute. A storm under a tornado watch has a yellow ring, and while the radar
itself is in the watch, a yellow banner across the top says so. A green diamond marks a hail core. A tornado gets a red triangle with
its rating (in place of its storm's ring, when the two would overlap), inside a red box: the
tornado warning, covering the path it will take over the next minute and a half. The panel on the
right lists the storms, nearest first, with how far away they are, where they're heading, when and
how close they'll pass, and what danger they bring.

The radar also keeps watch on its own, whether anyone is looking or not. When a tornado comes
within 320 blocks, the radar sounds an alert, its screen turns red, and it gives off a redstone
signal. The signal starts at 1 at the edge of the warning range and rises to 15 as the tornado
closes in, so it can drive lamps, a note-block siren, or a door to the storm cellar. If its screen
is open, a warning flashes across the top and it beeps.

## The tornado siren

| | | |
|---|---|---|
| Iron Ingot | Note Block | Iron Ingot |
| Note Block | Weather Radar | Note Block |
| Iron Ingot | Redstone Dust | Iron Ingot |

A yellow siren on a pole. When a tornado comes within 320 blocks, it winds up and wails, over and
over until the tornado has gone, and its lamp turns. Each wail lasts sixteen seconds: it climbs to
its full blaring pitch, holds it, and slowly winds back down. Players within about 190
blocks hear it, and those nearby get a "Take shelter!" warning on screen. A redstone signal sets it
off too, so you can sound it by hand or test it. Use it to silence it, and again to arm it.

All textures, sounds and the logo are generated procedurally by `tools/generate_assets.py`.

## Installing

1. Install NeoForge for Minecraft 26.1.2.
2. Download the latest jar from the
   [`downloads` branch](https://github.com/jdelano/storms/tree/downloads), or build the mod
   yourself (see below).
3. Drop `storms-<version>.jar` into your `mods` folder.

The mod has to be installed on both the client and the server.

**Shader packs.** Storm clouds, rain curtains and dust are particles, which Iris draws with the
shader pack's program for translucent particles. A shader pack makes each of those sprites far
costlier to draw, so while one is on, storms are drawn with half as many sprites, each more
opaque so they look about as dense (`shaderPackDetail` in the client settings). Funnels, tsunami
waves, the stormy sea, lightning, fire, lava, meteors, slides and sinkholes are drawn with Storms'
own shaders, which a shader pack knows nothing of: with one on they're drawn after the pack has
drawn the world, onto its finished picture, hidden behind what's in front of them by the depth it
leaves. The pack's own fog applies to the storm clouds too, so far-off storms fade at your render
distance instead of staying visible on the horizon. Storms also look right with **Video Settings → Improved Transparency**:
water is no longer drawn over a tornado out at sea.

## Commands

| Command | What it does |
|---|---|
| `/storms tornado [EF0..EF5\|random] [x y z]` | Touches down a tornado. By default it appears 140 blocks in front of you and heads your way. |
| `/storms supercell [x y z]` | Starts a developing supercell, which may later produce tornadoes on its own. |
| `/storms rainstorm [x y z]` | Starts an ordinary rain storm just upwind, heading your way. |
| `/storms blizzard [x y z]` | Starts a blizzard just upwind, heading your way. |
| `/storms sandstorm [x y z]` | Starts a sand storm whose wall rolls toward you from 400 blocks away. |
| `/storms hurricane [1..5\|random] [x y z]` | Starts a hurricane of that category, already at full strength, 520 blocks away out to sea (or to the south-east, if there's no sea nearby) and heading your way. Over land it weakens. |
| `/storms supercell <x y z> pinned <radius> [EF0..EF5\|random]` | Starts a supercell that stays within `radius` blocks (0 to 1000) of where it was placed until it's unpinned. Given a lowest rating, it makes tornadoes of at least that rating one after another. |
| `/storms hurricane <1..5\|random> <x y z> pinned <radius>` | A pinned hurricane. It keeps its strength over land. |
| `/storms rainstorm\|blizzard\|sandstorm <x y z> pinned <radius>` | A pinned rain storm, blizzard or sand storm. |
| `/storms unpin <id>` | Releases a pinned storm, which carries on from where it is in its life. |
| `/storms earthquake <magnitude> [x y z]` | An earthquake of magnitude 1.0 to 10.0. By default its epicentre is just in front of you, with the fault running across your view, so you can watch the ground split open without falling in. |
| `/storms tsunami [height] [x y z]` | Sends a tsunami ashore from 400 blocks out to sea: 8 blocks high by default, up to 30. |
| `/storms firestorm [x y z]` | Sets the land alight, 40 blocks in front of you by default. It fails where there's nothing to burn. |
| `/storms meteor [diameter] [x y z]` | Sends a meteor down, 0.5 to 16 blocks across (3 by default), in front of you: far enough to watch from outside its blast, up to 150 blocks. |
| `/storms landslide [x y z]` | Brings down the steepest slope near you, or near a spot. It fails where there's none steep enough. |
| `/storms avalanche [x y z]` | Sets off an avalanche on the nearest snowy slope steep enough. |
| `/storms sinkhole [radius] [x y z]` | Opens a sinkhole, 2 to 20 blocks in radius (6 by default), in front of you. |
| `/storms volcano [x y z]` | Wakes a volcano, 180 blocks in front of you by default. With no mountain near, it raises its own first. |
| `/storms list` | Lists the storms, earthquakes, tsunamis, fires, volcanoes, meteors, landslides, avalanches and sinkholes in this dimension, and any flood water still to drain. |
| `/storms info` | Reports the nearest tornado's rating, peak wind, width, distance, motion, life stage, central pressure drop and number of suction vortices. |
| `/storms wind` | Reports the wind speed where you stand, and which way storms are moving today. |
| `/storms dissipate` | Makes every tornado rope out. |
| `/storms clear` | Removes all storms, earthquakes, tsunamis, fires, volcanoes, meteors, slides and sinkholes immediately. Flood water drains away; what was burned, built or laid stays. |

The spawning, `unpin`, `dissipate` and `clear` subcommands need operator permission. Every command
that starts a storm returns the new storm's ID, so `execute store result` can keep it for a later
`/storms unpin`.

**Pinned storms** stay where they were put. Once one strays past its radius it turns smoothly back
toward the spot where it was placed, overshooting by no more than about 30 blocks; with a radius
of 0 it stands still. It never dies away, and it stays when a night is slept through or when no
one is near. A pinned supercell given a lowest rating makes tornadoes of at least that rating
(but never above `maxEF`) one after another, each as soon as the last has had its usual rest, and
none at all if `tornadoChance` is 0. Without a lowest rating it makes tornadoes as any supercell
does. Pinned storms put out no tornado watch, though their tornadoes still bring warnings. Natural
storms form, and weather controllers call storms, as if the pinned ones weren't there. `/storms
list` shows where each pinned storm is held and how far it may wander, `/storms unpin` lets it go,
and `/storms clear` removes pinned storms with the rest. `/storms dissipate` only makes their
tornadoes rope out.

## Configuration

Server settings live in `serverconfig/storms-server.toml` (per world). Client settings are in
`config/storms-client.toml`. Both can also be edited in game, under **Mods → Storms → Config**.

**Dimensions**
- `dimensions` lists the dimensions with storms, earthquakes, tsunamis and floods, by their IDs:
  only `minecraft:overworld` by default. `somemod:*` takes in every dimension a mod adds and `*`
  every dimension, but only those with an open sky, so not the Nether or the End. A dimension
  named in full always counts. With an empty list there's no weather from this mod anywhere.
  A weather controller in a dimension left out can't call up storms or earthquakes.
- `dimensionFrequencies` says how often natural weather comes to particular dimensions, as
  `"pattern multiplier"` entries such as `["somemod:skylands 0", "othermod:* 3"]`. The patterns take
  the same forms as in `dimensions`, wildcards again only taking in dimensions with an open sky.
  The first entry that matches a dimension decides, and a dimension that matches none gets 1. The
  multiplier, from 0 to 100, scales the chances of natural supercells, blizzards, sand storms,
  rain storms, hurricanes and earthquakes there. 0 means no natural weather at all, though
  commands and weather controllers still work. Empty by default. A dimension must also be on
  `dimensions` to have any weather.

**Storms**
- `naturalStorms` turns natural storm formation on or off.
- `maxStormsPerDimension` caps how many storms can exist at once. Pinned storms don't count.
- `spawnChanceThunder`, `spawnChanceRain` and `spawnChanceClear` set how often storms form in each
  kind of weather.
- `tornadoChance` controls how likely a supercell is to produce a tornado. It's settled as the
  storm forms, and those that will produce one bring a tornado watch.
- `speedMultiplier`, `lifetimeMultiplier` and `sizeMultiplier` scale how fast storms move, how long
  they last and how big they are.
- `efWeights` and `maxEF` control how strong natural tornadoes are. The defaults favour exciting
  tornadoes. Set `efWeights` to `[55, 30, 10, 3.5, 1, 0.1]` for real-world odds.
- `tornadoWarnings` turns the tornado watches and warnings in chat on or off.
- `alertsPreventSleep` stops players sleeping during a tornado watch or warning. Turn it off to let
  them sleep through anything.
- `naturalRainstorms` and `rainstormFrequency` control ordinary rain storms. They form at
  `rainstormFrequency` (3 by default) times the supercells' chances, and don't count toward
  `maxStormsPerDimension`'s cap on the others.
- `naturalBlizzards` and `naturalSandstorms` let blizzards form in snowy places and sand storms in
  deserts and badlands, in place of supercells.
- `blizzardSnowDepth` is how many layers of snow a blizzard piles up (8 make a full block).
- `naturalHurricanes` and `hurricaneFrequency` control hurricanes. They form at
  `hurricaneFrequency` (0.25 by default) times the supercells' chances, only near the open sea,
  one at a time, and don't count toward `maxStormsPerDimension`.

**Damage**
- `blockDamage` turns block damage on or off.
- `blockSamplesPerTick` trades performance against thoroughness.
- `damageBlockEntities` is off by default, so chests, furnaces, beds and signs are safe.
- `maxDebrisEntities` caps the number of flying debris blocks.
- `debrisPlaceChance` and `debrisDropChance` control what happens to debris when it lands.
- `maxTornadoDrops` caps the dropped items tornadoes may leave lying around (50 by default).
- `hurricaneDamage` lets a hurricane's wind strip trees, flatten tall grass and flowers and break
  glass around players. It never touches crops, saplings, leaves placed by players or anything
  sturdier than glass.
- `twistChance` is the chance that each log or planks block attached to a wooden block a tornado
  tears away is twisted where it stands.

**Entities**
- `affectEntities` and `affectPlayers` control who the wind can push.
- `affectCreativePlayers` is off by default.
- `affectFlyingPlayers` (on by default) lets the wind push, and floods sweep along, players in
  survival or adventure mode who fly the way creative players do, with an item or power from
  another mod. Off, they're safe while they fly.
- `debrisHurts` and `impactDamage` control injuries from debris and from being slammed into walls.

**Weather**
- `lightning`, `lightningFire` and `hailDamage`.
- `hailstones` turns falling hailstones on or off.

**Weather controller**
- `controllerShield` lets a controller set to clear skies shield its chunk from storms.
- `controllerLightning` lets a controller set to thunderstorm call down lightning.
- `controllerTornadoes` lets players call a tornado from a controller's controls.
- `controllerMaxEF` is the strongest tornado a controller can call, from 0 (EF0) to 5 (EF5,
  the default).
- `controllerStorms` lets players call supercells, rain storms, blizzards, sand storms and
  hurricanes, each only where the climate suits it.
- `controllerQuakes` lets players set off earthquakes, and send tsunamis near the ocean.
- `controllerMaxMagnitude` is the strongest earthquake a controller can set off, from 5 to 10
  (the default).

**Weather radars and tornado sirens**
- `radarWarningRange` is how close, in blocks, a tornado must come for a radar to warn of it.
- `sirenRange` is how close a tornado must come for a siren to wail.

**Earthquakes**
- `naturalEarthquakes` turns natural earthquakes on or off.
- `earthquakeFrequency` is how many earthquakes of magnitude 3 or more strike near each player in
  an average Minecraft day (1 by default). Bigger ones are rarer: each step up in magnitude is about
  eight times rarer.
- `maxNaturalMagnitude` is the biggest earthquake that strikes naturally (7.0 by default).
- `faultRupture` lets earthquakes of 6.5 and up tear the ground open.
- `earthquakeDamage` lets strong shaking bring down unsupported blocks and break glass. Blocks
  with block entities, such as chests, are never shaken down. Sand settles into shaken sand
  either way, so the weather controller can always be made.
- `aftershocks` turns aftershocks on or off.
- `quakeBlocksPerTick` caps how many blocks an opening chasm removes each tick.

**Firestorms**
- `naturalFirestorms` turns natural wildfires on or off.
- `firestormFrequency` is how often they break out (1 by default: about once in an hour or so of
  play in a savanna).
- `firestormSpread` is how fast fire spreads: 1 normally, up to 3 to race through the grass.
- `firestormDamage` lets a fire burn the land. Off, its flames and smoke are only for show, though
  they still set people alight.
- `lightningFires` lets a storm's lightning start a wildfire on dry ground.

**Volcanoes**
- `volcanoDamage` lets a volcano reshape the land: raise its mountain, blow out its caldera, lay
  lava rock, drop lava bombs and cover the land in ash. Off, its eruption is only for show, though
  the lava still burns and still sets the woods alight.

**Meteors**
- `naturalMeteors` turns natural meteors on or off.
- `meteorFrequency` is how many fall near each player in an average Minecraft day (0.3 by
  default). Small ones are common and big ones rare.
- `maxNaturalMeteorSize` is the biggest that falls naturally, as its diameter (3 blocks by
  default).
- `meteorDamage` lets a meteor blast out its crater and leave its meteorite. Its blast, fire and
  earthquake come either way.

**Landslides, avalanches and sinkholes**
- `naturalLandslides` and `naturalAvalanches` let slopes and snow come down on their own.
- `slideDamage` lets landslides and avalanches move the ground.
- `naturalSinkholes` lets sinkholes open on their own, and `sinkholeDamage` lets them swallow the
  ground (off, they only crack and rumble).

**Tsunamis and storm surge**
- `tsunamis` and `tsunamiMinMagnitude` (6.5 by default) control which earthquakes make tsunamis.
- `tsunamiDamage` lets a tsunami knock down what it floods.
- `surgeDamage` lets hurricane storm surge knock down what it floods.
- `stormSurge` lets hurricanes flood the coast.
- `floodRadius` is how far around each player the land floods (80 blocks by default).
- `floodBlocksPerTick` caps how many water blocks flooding places or drains each tick.

**Client**
- `funnelDetail` sets how finely tornado funnels and debris clouds are drawn, and `cloudDetail` how
  many sprites storm clouds are made of. Lower them on slower computers.
- `shaderPackDetail` is the share of storm particles drawn while a shader pack is on (half by
  default). Each is drawn more opaque to make up for it.
- `debrisParticles` shows or hides small debris chunks.
- `screenRaindrops` shows or hides raindrops on the screen.
- `localWeather` controls the rain, snow, dust and darkening near storms.
- `cameraShake` turns camera shake on or off, for storms and earthquakes alike.
- `renderDistance` sets how far away tornado effects are drawn.

Blocks in the `storms:tornado_proof` block tag are never damaged by storms, and blocks in
`storms:quake_proof` (portals, command blocks and the like) are never shaken down, cut through or
washed away. Tearing away a block in
`storms:wood_frame` can twist its neighbours: those in `storms:twists_into_log` become twisted
logs, and those in `storms:twists_into_timber` become twisted timber. Entities in
`storms:wind_immune` are never moved by the wind; this covers bosses, ghasts and armor stands by
default.

## For other mods

Other mods, datapacks and commands can work with Storms without depending on it.

**Attributes.** Every living entity has three, from 0 (the default) to 1. They can be set with
`/attribute`, or changed by equipment, effects or another mod's attribute modifiers. Players' values
reach their game, so they work on servers as well as in single player.

| Attribute | Effect |
|---|---|
| `storms:wind_resistance` | How much of the wind's push the entity shrugs off. At 0.5 the wind pushes it about half as hard; at 1 the wind never moves it (or lifts it into a tornado). |
| `storms:quake_resistance` | How much less earthquakes jostle the entity. For a player it also steadies the camera shake: at 1 the view doesn't shake. |
| `storms:storm_sight` | How well a player sees through storms. The fog of rain, snow and dust closes in that much less (at 1 it's as it would be without the storm), and they see that much less blowing sand and snow around them. |

**Storm lightning.** Every lightning bolt a storm sends down has the entity tag
`storms.storm_lightning` from the moment it's added to the world, so
`@e[type=minecraft:lightning_bolt,tag=storms.storm_lightning]` finds them. A weather controller's
own strikes, and lightning from anything else, don't have it.

**Damage types.**
- `storms:tornado`: slammed into a wall by the wind.
- `storms:flying_debris`: hit by a block a tornado has thrown.
- `storms:hail`: hailstones.
- `storms:tsunami`: struck by a tsunami's wave.

**Tags.** `storms:wind_immune` (entity types the wind never moves), `storms:tornado_proof` (blocks
storms never damage) and `storms:quake_proof` (blocks earthquakes and floods never touch), as
described above.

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
- **Lift.** Drag alone can't carry a person up a tornado: the spin far outstrips the updraft, so it
  would only whirl them round and fling them out sideways. What lifts things in a real tornado is
  the inflow converging into the core and turning upward. A body in a strong tornado's core is
  steered up a slow helix round the axis, at about a third of the core's updraft, and the outflow
  near the top of the funnel throws it clear.
- **Hurricanes.** The wind rises from calm in the eye to its peak at the eyewall, then falls off
  as r<sup>−0.6</sup> outward, a modified Rankine vortex. It circles counter-clockwise, as in the
  northern hemisphere, and spirals in at about 20° near the surface; the storm's motion adds to it
  on the right of the track. The category comes from the peak sustained wind on the Saffir–Simpson
  scale (Category 1 from 33 m/s, 5 from 70 m/s). The rain bands are logarithmic spirals that turn
  slowly with the storm, and the clouds turn faster the nearer they are to the eye.
- **Earthquakes.** The magnitude sets everything else, as it does in the real world:
  - The fault that slips is 10<sup>0.5M − 1.6</sup> blocks long: 80 at magnitude 7, 2.5 km at 10.
  - The shaking lasts 4·1.6<sup>M − 4</sup> seconds.
  - Its intensity, on the Modified Mercalli scale, is 1.5M − 1 beside the fault and falls off as
    2.8·log<sub>10</sub>(1 + R/25) with distance R from the fault, not from the epicentre.
  - The P wave arrives first at 210 blocks a second, as a light jolt. The S wave follows at 120, with
    the strong shaking.
  - The chasm widens 1.85 times and deepens 3 times with each step in magnitude, and from 9 it
    deepens 9 times a step, so a 10 has no bottom. It pinches out toward the ends of the fault and
    its walls slope in with depth.
  - Natural earthquakes follow the Gutenberg–Richter law, and the largest aftershock is about 1.2
    below the main shock (Båth's law).
- **Tsunamis** travel at 12 blocks a second and spread in a ring, losing height as 1/√distance.
  Their height is 2·10<sup>0.5(M − 7)</sup> blocks. On land the water loses a block of height
  every 20 blocks it runs inland.
- **Storm surge** is 0.0012·v² blocks for an onshore wind of v m/s, falling to a third of that when
  the wind blows along the coast or out to sea.
- **Flood water** pushes on a block with a force of 30 + 6.5·d for water d blocks deep over it
  (three quarters of that for storm surge), on the same scale as the failure speeds below. Stone,
  brick and concrete hold a quarter more against water than against wind: water only pushes, and
  a heavy block sits tight. A block
  the water only runs past takes half of it, one sheltered behind others none, and one backed by a
  solid block on its landward side holds half as much again. Whether a block gives way is decided
  once for each depth the water reaches, so a wall that holds keeps holding. The current runs
  inland at up to 0.16·√d blocks a tick while the water rises and back out as it drains.
- **Wildfires** spread on a grid of 4-block cells. Each second a burning cell sets each neighbour
  alight with a chance of 0.22 × its heat × the dryness × e<sup>k(cos θ − 0.6)</sup>, where θ is
  the angle between the way to the neighbour and the wind, and k = 0.3 + v/5 for a wind of v m/s
  (at most 3.2). A cell burns for 9 to 50 seconds, longer the more of it is tree crowns.
- **Volcanoes.** The mountain's flanks fall away as (1 − t)<sup>1.9</sup> from the rim to the
  foot. Lava finds its way downhill by the slope around it, holding its course on the flat, and
  creeps at 0.7 to 3 blocks a second by the steepness, slowing as it cools. Lava bombs leave the
  vent at 26 to 54 m/s, 58 to 85° up, and fly on true ballistic arcs.
- **Damage.** Each block's failure speed comes from:
  - indicators like those used in Enhanced Fujita surveys, for common materials;
  - its hardness and blast resistance, for everything else;
  - its exposure, as a multiplier.

## Building and testing

You need a JDK 25.

```bash
./gradlew build
```

The jar ends up in `build/libs/`. Unit tests for the vortex, drag, storm life-cycle, earthquake,
tsunami and storm surge physics run as part of the build.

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
   `run-autotest/screenshots/`. It photographs the tornado once drawn as with a shader pack on
   (fewer, more opaque sprites) and once as usual, to compare the two.
3. It builds a wooden barn in the tornado's path, then counts the twisted wood left of it and
   photographs the ruins. It lets the tornado catch the player, and a player in survival flying
   beside it, once with `affectFlyingPlayers` on and once off. It digs a sealed tunnel 15 blocks
   down beside the tornado and checks that the wind moves neither the cow nor the player in it,
   but does move a cow on the surface.
4. It places a weather controller and tries each setting. It checks where it rains, bottles some
   storm rain, and confirms the recipes are loaded.
5. It checks that tearing wood away twists the logs and planks around it (but not stone, and not
   in a clear-skies chunk), what the twisted blocks drop, and photographs them.
6. It opens the controller's screen and clicks it the way a player would. It points at a storm
   that can't come there, picks an earthquake, then a weather setting and an EF5 tornado, and
   checks that one click on the call button does nothing and the second calls a tornado. It logs
   the called tornado's rating and how far away it touched down. It calls each other kind of
   storm from the controller and logs which came and which were refused, there, in a patch turned
   to desert and on the coast, with the way each storm is moving against the prevailing wind. It
   also checks which dimensions have storms with a few `dimensions` settings.
7. It places a weather radar with a redstone lamp beside it, and a tornado siren, and checks that
   the called tornado sets off the radar's warning, lights the lamp and sounds the siren. Then it
   photographs the radar's screen in both views.
8. It grows a blizzard, a rain storm and a sand storm over the controller, and photographs each
   from inside, from outside and on the radar. It lets storms form naturally, over its own land and
   over a patch turned to desert, and logs which kinds formed. It also drops hail into a pool to
   check it sinks.
9. It brings a Category 4 hurricane in from the west and photographs its deck coming in, its
   eyewall, its eye and the radar, logging the rain, fog and wind in each and the plants its wind
   flattened. Then it finds the nearest coast, lets storms form there, and logs whether a
   hurricane formed out at sea and is heading for the shore. It holds an EF4 tornado out at sea
   and photographs it with Fancy graphics and with Improved Transparency.
10. At the coast it holds a Category 5 hurricane offshore and sends a 10-block tsunami in. Before
    the tsunami it builds a wooden house, a yard walled with stone brick taller than the wave, two
    oak trees and some cows and sheep. It photographs the storm surge, the tsunami's front and the
    flood, and checks that all the water drains away afterwards, that the house and the trees are
    gone, that the yard is dry inside, and how far the animals were carried. Inland it builds a
    wooden house and a stone footbridge and sets off earthquakes of magnitude 5, 8 and 10, after
    a light one like most natural earthquakes. It photographs the ground splitting open and the
    abyss, and logs what was shaken down, how much of a patch of sand turned to shaken sand in
    the light earthquake and in the magnitude 8, how deep the chasm goes, the server's tick times,
    and whether the chasm carries on into chunks loaded later. It also lets an earthquake strike
    naturally.
11. It bottles a charged creeper's lightning, strikes an enderman with lightning, and kills the
    charged enderman to check its drops. It also checks that charged endermen can spawn in a
    thunderstorm chunk at night, but not in clear weather.
12. It puts a bed under a thunderstorm that won't make a tornado, by day, and checks that the
    player can sleep, the night is skipped and the storm is gone by morning. At night it lets the
    player fall asleep, then forms a storm that will make a tornado. It checks that the watch wakes
    the player and stops them sleeping again, and that a tornado touching down brings a warning
    that ends when the tornado is gone.
13. It checks the storm shelter attributes: on a bare floor in a pinned hurricane's eyewall, a
    player and zombies with a wind resistance of 1, 0.5 and 0, and in an EF3's core at 1; the
    view's shake and a zombie's jostle in an earthquake with a quake resistance of 0 and 1; and how
    far off the fog closes in inside a sand storm with a storm sight of 0 and 1. It checks that a
    storm's lightning carries the `storms.storm_lightning` tag, and a weather controller's or a
    summoned bolt doesn't. It pins a hurricane, a supercell with a lowest rating of EF4 and a rain
    storm, runs `/tick sprint 2d`, restarts the world, and checks that they're still there and
    where they should be, and which tornadoes formed. Then it unpins the hurricane and watches it
    weaken, checks `/storms clear`, sleeping and natural spawning around pinned storms, and that
    `dimensionFrequencies` set to 0 keeps natural weather away through three days of thunder.
14. It photographs the storms' look at the coast: the sea in a hurricane's wind, lightning the
    moment it strikes, lightning inside the cloud and crawling along its base, and raindrops on the
    screen after a while out in the rain, logging how much of each it drew.
15. It sets a forest alight and photographs the fire running through it by day and by night, and
    from down in its smoke, logging how far it spread, the haze and the ash falling. It counts the
    charred logs it left, photographs a pile of smouldering ones, and checks that a cow penned on
    one is hurt. Then it rains on the fire and photographs the plumes as it goes out.
16. On flat land it wakes a volcano and photographs the mountain rising, the eruption, the lava
    lake and fountain from the caldera's rim, a lava flow close up by day and by night, a
    pyroclastic flow and the gloom under the ash cloud, logging how far the mountain has risen, the
    lava flows, the fires they set and what was left behind. It builds a floating island over the
    plains and checks that a volcano woken under it takes the ground beneath for its base.
17. It watches a meteor come in across the sky from the ground, then sends down meteors on open
    land, a small one and an 8-block one with a cow 60 blocks off,
    photographing the big one coming in, its impact and fragments, and the dust column after, then
    one at night and the crater, logging how deep the crater is, the meteorite in it and what
    became of the cow. It sends a 6-block meteor into the sea and checks a tsunami follows. It
    brings down a hillside in a landslide and the snow on a mountainside in an avalanche, and opens
    a sinkhole on the plains, photographing each as it goes and logging how far they ran and how
    deep the hole went.
18. It logs the simulation state and the frame rate, then quits.

Set `STORMS_AUTOTEST_QUICK=1` to skip the tornado photo shoot and test only the controller and the
creatures. Set `STORMS_AUTOTEST_ONLY` to a comma-separated list of step name prefixes (such as
`storms_19p,storms_19w`) to run just those steps and the ones that set them up.

To check the player's side on a dedicated server, start `./gradlew runServer` (with
`online-mode=false` and the player `Dev` an operator), then run `./gradlew runAutotestRemote`. The
client joins the server and checks wind resistance, quake resistance and storm sight through
commands, as a player would, and logs its findings with `[remote]`.

The harness lives in `src/devtest` and is never packaged into the mod jar.

## Releasing

Compiled jars are kept on the `downloads` branch, which holds nothing but the jars and a short
README. To publish a new version:
1. Bump `mod_version` in `gradle.properties` and commit.
2. Run `tools/publish_downloads.sh "what's new in this version"`.

The script builds the jar, adds it to the `downloads` branch with a row in that branch's README,
and pushes it. It never overwrites a version that's already there. Your working tree isn't
touched: it uses a temporary git worktree. Then it uploads the same jar to the mod's CurseForge
project, with the notes as its changelog. [`curseforge/README.md`](curseforge/README.md) explains
that, and holds the CurseForge page's description, avatar and gallery.

## License

MIT: see [LICENSE](LICENSE).
