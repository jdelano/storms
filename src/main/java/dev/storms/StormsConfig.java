package dev.storms;

import dev.storms.sim.StormLifecycle;
import java.util.List;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.apache.commons.lang3.tuple.Pair;

/** Server (per-world) gameplay settings and client visual settings. */
public final class StormsConfig {
    public static final Server SERVER;
    public static final ModConfigSpec SERVER_SPEC;
    public static final Client CLIENT;
    public static final ModConfigSpec CLIENT_SPEC;

    static {
        Pair<Server, ModConfigSpec> server = new ModConfigSpec.Builder().configure(Server::new);
        SERVER = server.getLeft();
        SERVER_SPEC = server.getRight();
        Pair<Client, ModConfigSpec> client = new ModConfigSpec.Builder().configure(Client::new);
        CLIENT = client.getLeft();
        CLIENT_SPEC = client.getRight();
    }

    private StormsConfig() {
    }

    public static final class Server {
        public final ModConfigSpec.ConfigValue<List<? extends String>> dimensions;
        public final ModConfigSpec.ConfigValue<List<? extends String>> dimensionFrequencies;
        public final ModConfigSpec.BooleanValue naturalStorms;
        public final ModConfigSpec.IntValue maxStormsPerDimension;
        public final ModConfigSpec.DoubleValue spawnChanceThunder;
        public final ModConfigSpec.DoubleValue spawnChanceRain;
        public final ModConfigSpec.DoubleValue spawnChanceClear;
        public final ModConfigSpec.DoubleValue tornadoChance;
        public final ModConfigSpec.DoubleValue speedMultiplier;
        public final ModConfigSpec.DoubleValue lifetimeMultiplier;
        public final ModConfigSpec.DoubleValue sizeMultiplier;
        public final ModConfigSpec.ConfigValue<List<? extends Double>> efWeights;
        public final ModConfigSpec.IntValue maxEF;
        public final ModConfigSpec.BooleanValue tornadoWarnings;
        public final ModConfigSpec.BooleanValue alertsPreventSleep;
        public final ModConfigSpec.BooleanValue naturalBlizzards;
        public final ModConfigSpec.BooleanValue naturalRainstorms;
        public final ModConfigSpec.BooleanValue naturalSandstorms;
        public final ModConfigSpec.DoubleValue rainstormFrequency;
        public final ModConfigSpec.BooleanValue naturalHurricanes;
        public final ModConfigSpec.DoubleValue hurricaneFrequency;
        public final ModConfigSpec.IntValue blizzardSnowDepth;

        public final ModConfigSpec.BooleanValue blockDamage;
        public final ModConfigSpec.IntValue blockSamplesPerTick;
        public final ModConfigSpec.BooleanValue damageBlockEntities;
        public final ModConfigSpec.IntValue maxDebrisEntities;
        public final ModConfigSpec.DoubleValue debrisPlaceChance;
        public final ModConfigSpec.DoubleValue debrisDropChance;
        public final ModConfigSpec.IntValue maxTornadoDrops;
        public final ModConfigSpec.DoubleValue twistChance;
        public final ModConfigSpec.BooleanValue hurricaneDamage;

        public final ModConfigSpec.BooleanValue affectEntities;
        public final ModConfigSpec.BooleanValue affectPlayers;
        public final ModConfigSpec.BooleanValue affectCreativePlayers;
        public final ModConfigSpec.BooleanValue affectFlyingPlayers;
        public final ModConfigSpec.BooleanValue debrisHurts;
        public final ModConfigSpec.BooleanValue impactDamage;

        public final ModConfigSpec.BooleanValue lightning;
        public final ModConfigSpec.BooleanValue lightningFire;
        public final ModConfigSpec.BooleanValue hailDamage;
        public final ModConfigSpec.BooleanValue hailstones;

        public final ModConfigSpec.BooleanValue controllerShield;
        public final ModConfigSpec.BooleanValue controllerLightning;
        public final ModConfigSpec.BooleanValue controllerTornadoes;
        public final ModConfigSpec.IntValue controllerMaxEF;
        public final ModConfigSpec.BooleanValue controllerStorms;
        public final ModConfigSpec.BooleanValue controllerQuakes;
        public final ModConfigSpec.DoubleValue controllerMaxMagnitude;
        public final ModConfigSpec.IntValue radarWarningRange;
        public final ModConfigSpec.IntValue sirenRange;

        public final ModConfigSpec.BooleanValue naturalFirestorms;
        public final ModConfigSpec.DoubleValue firestormFrequency;
        public final ModConfigSpec.DoubleValue firestormSpread;
        public final ModConfigSpec.BooleanValue firestormDamage;
        public final ModConfigSpec.BooleanValue lightningFires;
        public final ModConfigSpec.BooleanValue volcanoDamage;
        public final ModConfigSpec.BooleanValue naturalMeteors;
        public final ModConfigSpec.DoubleValue meteorFrequency;
        public final ModConfigSpec.DoubleValue maxNaturalMeteorSize;
        public final ModConfigSpec.BooleanValue meteorDamage;
        public final ModConfigSpec.BooleanValue naturalLandslides;
        public final ModConfigSpec.BooleanValue naturalAvalanches;
        public final ModConfigSpec.BooleanValue slideDamage;
        public final ModConfigSpec.BooleanValue naturalSinkholes;
        public final ModConfigSpec.BooleanValue sinkholeDamage;
        public final ModConfigSpec.BooleanValue naturalEarthquakes;
        public final ModConfigSpec.DoubleValue earthquakeFrequency;
        public final ModConfigSpec.DoubleValue maxNaturalMagnitude;
        public final ModConfigSpec.BooleanValue faultRupture;
        public final ModConfigSpec.BooleanValue earthquakeDamage;
        public final ModConfigSpec.BooleanValue aftershocks;
        public final ModConfigSpec.IntValue quakeBlocksPerTick;

        public final ModConfigSpec.BooleanValue tsunamis;
        public final ModConfigSpec.DoubleValue tsunamiMinMagnitude;
        public final ModConfigSpec.BooleanValue tsunamiDamage;
        public final ModConfigSpec.BooleanValue stormSurge;
        public final ModConfigSpec.BooleanValue surgeDamage;
        public final ModConfigSpec.IntValue floodRadius;
        public final ModConfigSpec.IntValue floodBlocksPerTick;

        Server(ModConfigSpec.Builder b) {
            dimensions = b.comment(
                    "The dimensions with storms, earthquakes, tsunamis and floods, by their IDs, like \"minecraft:overworld\".",
                    "\"somemod:*\" takes in every dimension a mod adds, and \"*\" every dimension, but these two only take in",
                    "dimensions with an open sky: not the Nether or the End. A dimension named in full always counts.")
                .defineListAllowEmpty("dimensions", List.of("minecraft:overworld"), () -> "minecraft:overworld",
                    dev.storms.server.StormDimensions::valid);
            dimensionFrequencies = b.comment(
                    "How often natural weather comes to particular dimensions, as \"pattern multiplier\" entries, like",
                    "[\"somemod:skylands 0\", \"othermod:* 3\"]. The patterns take the same forms as in dimensions (and the",
                    "wildcards again only take in dimensions with an open sky); the first entry that matches a dimension decides,",
                    "and a dimension that matches none gets 1. The multiplier, from 0 to 100, scales the chances of natural",
                    "supercells, blizzards, sand storms, rain storms, hurricanes and earthquakes there. 0 means no natural weather",
                    "at all, though commands and weather controllers still work. A dimension must also be on the dimensions list",
                    "above to have any weather.")
                .defineListAllowEmpty("dimensionFrequencies", List.of(), () -> "minecraft:overworld 1",
                    dev.storms.server.StormDimensions::validFrequency);

            b.comment("Storm spawning and behaviour").push("storms");
            naturalStorms = b.comment("Whether supercell thunderstorms form naturally near players.")
                .define("naturalStorms", true);
            maxStormsPerDimension = b.comment("Maximum simultaneous storms per dimension. Pinned storms don't count.")
                .defineInRange("maxStormsPerDimension", 2, 0, 16);
            spawnChanceThunder = b.comment("Chance, checked every 30 seconds, that a supercell forms while it is thundering.")
                .defineInRange("spawnChanceThunder", 0.35, 0.0, 1.0);
            spawnChanceRain = b.comment("Same, while it is raining.")
                .defineInRange("spawnChanceRain", 0.06, 0.0, 1.0);
            spawnChanceClear = b.comment("Same, in clear weather (supercells can erupt out of a clear sky).")
                .defineInRange("spawnChanceClear", 0.008, 0.0, 1.0);
            tornadoChance = b.comment("Likelihood that a supercell produces a tornado (0 = never, 1 = almost always). It is settled as the",
                    "storm forms, and puts the country around it under a tornado watch.")
                .defineInRange("tornadoChance", 0.75, 0.0, 1.0);
            speedMultiplier = b.comment("Multiplier on storm forward speed (real storms move 5-15 m/s).")
                .defineInRange("speedMultiplier", 1.0, 0.0, 4.0);
            lifetimeMultiplier = b.comment("Multiplier on how long storms and tornadoes last.")
                .defineInRange("lifetimeMultiplier", 1.0, 0.1, 10.0);
            sizeMultiplier = b.comment("Multiplier on tornado width.")
                .defineInRange("sizeMultiplier", 1.0, 0.3, 3.0);
            efWeights = b.comment("Relative likelihood of each peak rating EF0..EF5. Real-world climatology is roughly [55, 30, 10, 3.5, 1, 0.1];",
                    "the default leans toward bigger tornadoes because they are more fun.")
                .defineList("efWeights", List.of(20.0, 26.0, 24.0, 16.0, 10.0, 4.0), () -> 10.0, o -> o instanceof Number n && n.doubleValue() >= 0);
            maxEF = b.comment("Strongest rating natural tornadoes may reach.")
                .defineInRange("maxEF", 5, 0, 5);
            tornadoWarnings = b.comment("Tell players in chat when a tornado watch (a supercell that will produce a tornado is within",
                    "1200 blocks) or a tornado warning (a tornado is on the ground within 900 blocks) starts and ends where they are.")
                .define("tornadoWarnings", true);
            alertsPreventSleep = b.comment("Players can't sleep during a tornado watch or warning, and one wakes them. Players can always sleep",
                    "through a storm's thunder when no watch or warning is in effect, day or night.")
                .define("alertsPreventSleep", true);
            naturalBlizzards = b.comment("Whether blizzards form naturally near players in snowy places. They use the same spawn chances",
                    "as supercells, which form in warmer places instead.")
                .define("naturalBlizzards", true);
            naturalSandstorms = b.comment("Whether sand storms form naturally near players in deserts and badlands. They use the same spawn",
                    "chances as supercells, which form in greener places instead.")
                .define("naturalSandstorms", true);
            naturalRainstorms = b.comment("Whether ordinary rain storms form naturally near players: rain, some thunder and lightning, gusty",
                    "wind, but no hail or tornadoes. They form on top of the supercells and don't count toward their maximum, so",
                    "tornadoes come just as often either way.")
                .define("naturalRainstorms", true);
            rainstormFrequency = b.comment("How often rain storms form, relative to supercells: the supercell spawn chances above times this.",
                    "Up to maxStormsPerDimension rain storms can be about at once.")
                .defineInRange("rainstormFrequency", 3.0, 0.0, 50.0);
            naturalHurricanes = b.comment("Whether hurricanes form naturally out at sea and come ashore near players on coasts and islands, or",
                    "anywhere else with a large body of open ocean within about 500 blocks. One at a time; they don't count toward",
                    "maxStormsPerDimension.")
                .define("naturalHurricanes", true);
            hurricaneFrequency = b.comment("How often hurricanes form near the sea, relative to supercells: the supercell spawn chances above",
                    "times this.")
                .defineInRange("hurricaneFrequency", 0.25, 0.0, 10.0);
            blizzardSnowDepth = b.comment("How deep snow drifts pile up under a blizzard, in snow layers (8 layers make a full block; 0 = no",
                    "more than ordinary snowfall leaves). The gamerule maxSnowAccumulationHeight still applies to ordinary snow.")
                .defineInRange("blizzardSnowDepth", 3, 0, 8);
            b.pop();

            b.comment("Damage to the world").push("damage");
            blockDamage = b.comment("Tornadoes damage blocks according to wind speed versus block strength and exposure.")
                .define("blockDamage", true);
            blockSamplesPerTick = b.comment("Block positions examined per tornado per tick (performance vs. thoroughness).")
                .defineInRange("blockSamplesPerTick", 260, 0, 4000);
            damageBlockEntities = b.comment("Allow blocks with block entities (chests, furnaces, beds, signs...) to be destroyed.")
                .define("damageBlockEntities", false);
            maxDebrisEntities = b.comment("Maximum flying block debris entities per dimension. Excess damaged blocks break apart instead.")
                .defineInRange("maxDebrisEntities", 180, 0, 2000);
            debrisPlaceChance = b.comment("Chance that a landing debris block is deposited as a block (creating debris fields).")
                .defineInRange("debrisPlaceChance", 0.35, 0.0, 1.0);
            debrisDropChance = b.comment("Chance that debris that does not land as a block drops as an item.")
                .defineInRange("debrisDropChance", 0.12, 0.0, 1.0);
            maxTornadoDrops = b.comment("The most dropped items tornadoes may leave lying around a dimension at once. Blocks they",
                    "break beyond that, and the torches, flowers and crops on them, leave nothing behind, so tornadoes can't",
                    "flood the world with items and make it lag. The items they do drop despawn after two minutes instead of five.",
                    "What spills out of a chest or other container a tornado destroys is never thrown away. 0 = no drops at all.")
                .defineInRange("maxTornadoDrops", 50, 0, 2000);
            twistChance = b.comment("When a tornado tears away a wooden block, the chance that each log or planks block it was",
                    "attached to is twisted where it stands, into a twisted log or twisted timber.")
                .defineInRange("twistChance", 0.3, 0.0, 1.0);
            hurricaneDamage = b.comment("A hurricane's wind strips the leaves off trees, flattens tall grass and flowers and breaks glass",
                    "around players in it, most of all in its eyewall. It never touches crops, saplings, leaves placed by players or",
                    "anything sturdier than glass.")
                .define("hurricaneDamage", true);
            b.pop();

            b.comment("Effects on entities").push("entities");
            affectEntities = b.comment("Mobs, items and other entities are pushed, lifted and thrown by the wind.")
                .define("affectEntities", true);
            affectPlayers = b.comment("Players are pushed, lifted and thrown by the wind.")
                .define("affectPlayers", true);
            affectCreativePlayers = b.comment("Also affect players in creative mode (never while flying).")
                .define("affectCreativePlayers", false);
            affectFlyingPlayers = b.comment(
                    "Players in survival or adventure mode who fly the way creative players do, with an item or power from",
                    "another mod, are pushed by the wind and swept along by floods while they fly.")
                .define("affectFlyingPlayers", true);
            debrisHurts = b.comment("Flying debris injures entities it hits, based on its kinetic energy.")
                .define("debrisHurts", true);
            impactDamage = b.comment("Mobs slammed into walls by the wind take impact damage.")
                .define("impactDamage", true);
            b.pop();

            b.comment("Lightning and hail").push("weather");
            lightning = b.comment("Storms produce lightning strikes.")
                .define("lightning", true);
            lightningFire = b.comment("Lightning strikes can start fires (follows vanilla fire rules).")
                .define("lightningFire", true);
            hailDamage = b.comment("Large hail in the storm's hail core occasionally hurts exposed mobs and players.")
                .define("hailDamage", true);
            hailstones = b.comment("Hailstones fall around players in a storm's hail core and can be picked up before they melt.")
                .define("hailstones", true);
            b.pop();

            b.comment("Weather controllers").push("controller");
            controllerShield = b.comment("A weather controller set to clear skies shields its chunk from tornado damage, hail and storm lightning.")
                .define("controllerShield", true);
            controllerLightning = b.comment("A weather controller set to thunderstorm calls down lightning in its chunk (lightning rods attract it).")
                .define("controllerLightning", true);
            controllerTornadoes = b.comment("A weather controller can call a tornado. It touches down well away from the controller and passes by.")
                .define("controllerTornadoes", true);
            controllerMaxEF = b.comment("Strongest tornado a weather controller can call: 0 to 5, for EF0 to EF5.")
                .defineInRange("controllerMaxEF", 5, 0, 5);
            controllerStorms = b.comment("A weather controller can call supercells, rain storms, blizzards, sand storms and hurricanes,",
                    "each only where the climate suits it: blizzards where it snows, hurricanes near warm sea.")
                .define("controllerStorms", true);
            controllerQuakes = b.comment("A weather controller can set off earthquakes, and send tsunamis near the ocean.")
                .define("controllerQuakes", true);
            controllerMaxMagnitude = b.comment("Strongest earthquake a weather controller can set off, from 5 to 10.")
                .defineInRange("controllerMaxMagnitude", 10.0, 5.0, 10.0);
            b.pop();

            b.comment("Weather radars and tornado sirens").push("radar");
            radarWarningRange = b.comment("A weather radar warns of tornadoes within this many blocks: its front turns red and it gives off a",
                    "redstone signal, from 1 at this distance up to 15 when the tornado is on top of it.")
                .defineInRange("radarWarningRange", 320, 16, 2048);
            sirenRange = b.comment("A tornado siren wails while a tornado is within this many blocks. It is heard about 190 blocks away.")
                .defineInRange("sirenRange", 320, 16, 2048);
            b.pop();

            b.comment("Firestorms").push("firestorms");
            naturalFirestorms = b.comment("Whether wildfires break out naturally near players: mostly in hot, rainless country such as",
                    "savanna, now and then elsewhere that's warm, never in the rain.")
                .define("naturalFirestorms", true);
            firestormFrequency = b.comment("How often wildfires break out naturally: 1 is about once every hour or so of play in a savanna, 0 never.")
                .defineInRange("firestormFrequency", 1.0, 0.0, 10.0);
            firestormSpread = b.comment("How fast fire spreads: 1 normally, more to race through the grass, less to creep.")
                .defineInRange("firestormSpread", 1.0, 0.1, 3.0);
            firestormDamage = b.comment("Whether a firestorm burns the land: grass to bare dirt, plants and leaves away, trunks to smouldering",
                    "charred logs. Off, its flames and smoke are only for show (they still set people alight).")
                .define("firestormDamage", true);
            lightningFires = b.comment("Whether a storm's lightning striking dry ground, out of the rain, can start a wildfire.")
                .define("lightningFires", true);
            b.pop();

            b.comment("Volcanoes").push("volcanoes");
            volcanoDamage = b.comment("Whether a volcano reshapes the land: raises its mountain where there's none, blows out a caldera, lays",
                    "lava rock down its flanks, drops lava bombs and covers the land in ash. Off, its eruption is only for show (the lava",
                    "still burns, and the flows and bombs still set the woods alight).")
                .define("volcanoDamage", true);
            b.pop();

            b.comment("Meteors").push("meteors");
            naturalMeteors = b.comment("Whether meteors fall naturally, landing a safe way off from players. Most are small.")
                .define("naturalMeteors", true);
            meteorFrequency = b.comment("How many meteors fall near each player in an average Minecraft day (0.3 by default).")
                .defineInRange("meteorFrequency", 0.3, 0.0, 20.0);
            maxNaturalMeteorSize = b.comment("The biggest meteor that falls naturally, as its diameter in blocks. /storms meteor can send",
                    "one up to 16 across.")
                .defineInRange("maxNaturalMeteorSize", 3.0, 0.5, 16.0);
            meteorDamage = b.comment("Whether a meteor blasts out a crater and leaves its meteorite. Its blast, fire and earthquake come either way.")
                .define("meteorDamage", true);
            b.pop();

            b.comment("Landslides, avalanches and sinkholes").push("ground");
            naturalLandslides = b.comment("Whether steep slopes come down in landslides: in heavy rain, in strong earthquakes and near big",
                    "meteor strikes.")
                .define("naturalLandslides", true);
            naturalAvalanches = b.comment("Whether snow comes down snowy slopes in avalanches: in blizzards, in earthquakes and near big",
                    "meteor strikes.")
                .define("naturalAvalanches", true);
            slideDamage = b.comment("Whether landslides and avalanches move the ground: tear it from the slope and pile it at the bottom.")
                .define("slideDamage", true);
            naturalSinkholes = b.comment("Whether sinkholes open now and then away from mountains and the sea.")
                .define("naturalSinkholes", true);
            sinkholeDamage = b.comment("Whether a sinkhole swallows the ground. Off, it only cracks and rumbles.")
                .define("sinkholeDamage", true);
            b.pop();

            b.comment("Earthquakes").push("earthquakes");
            naturalEarthquakes = b.comment("Whether earthquakes strike naturally near players. Most are small enough only to rattle things.")
                .define("naturalEarthquakes", true);
            earthquakeFrequency = b.comment("How many earthquakes of magnitude 3 or more strike near each player in an average Minecraft day.",
                    "Bigger ones are rarer, as in the real world: each step up in magnitude is about eight times rarer.")
                .defineInRange("earthquakeFrequency", 1.0, 0.0, 100.0);
            maxNaturalMagnitude = b.comment("The biggest earthquake that strikes naturally. From 6.5 the ground splits open along the fault, and",
                    "a quake near the sea sends a tsunami ashore. /storms earthquake can make any magnitude up to 10.")
                .defineInRange("maxNaturalMagnitude", 7.0, 1.0, 10.0);
            faultRupture = b.comment("Earthquakes of magnitude 6.5 and up tear the ground open along their fault: a crack at 7, a chasm at 8,",
                    "a gorge at 9 and a bottomless abyss at 10. The blocks along it fall in.")
                .define("faultRupture", true);
            earthquakeDamage = b.comment("Strong shaking near players brings down blocks with nothing under them (ceilings, roofs, bridges,",
                    "overhangs and cave roofs) and breaks glass. Wood gives way from about intensity VIII, stone from IX. Blocks",
                    "with block entities (chests, furnaces, signs...) are never shaken down.")
                .define("earthquakeDamage", true);
            aftershocks = b.comment("Earthquakes of magnitude 5 and up are followed by a few smaller aftershocks along the same fault.")
                .define("aftershocks", true);
            quakeBlocksPerTick = b.comment("The most blocks an opening chasm removes per tick (performance vs. how fast it deepens).")
                .defineInRange("quakeBlocksPerTick", 6000, 100, 100000);
            b.pop();

            b.comment("Tsunamis and storm surge").push("flooding");
            tsunamis = b.comment("Earthquakes in or near the sea send a tsunami ashore: the sea rises over the land, pours inland, holds,",
                    "and drains back out, twice.")
                .define("tsunamis", true);
            tsunamiMinMagnitude = b.comment("The smallest earthquake that makes a tsunami.")
                .defineInRange("tsunamiMinMagnitude", 6.5, 5.0, 10.0);
            tsunamiDamage = b.comment("A tsunami's water pushes on what it floods, harder the deeper the water over a block: plants, leaves",
                    "and glass go in a block or two of water, wooden walls in two or three, tree trunks in four, a lone stone",
                    "wall in five or six. What stood on a block that gave way comes down with it. A wall or hill higher",
                    "than the water stops it.")
                .define("tsunamiDamage", true);
            stormSurge = b.comment("A hurricane coming ashore piles the sea up over low-lying coasts: a couple of blocks for a category 1,",
                    "six or seven for a category 5, highest on its right-hand side.")
                .define("stormSurge", true);
            surgeDamage = b.comment("Storm surge water pushes on what it floods as a tsunami's does, but less hard for its depth.")
                .define("surgeDamage", true);
            floodRadius = b.comment("Tsunamis and storm surge flood the land this many blocks around each player. The water drains away",
                    "again afterwards, or when players leave.")
                .defineInRange("floodRadius", 80, 16, 256);
            floodBlocksPerTick = b.comment("The most water blocks flooding places or drains per tick (performance vs. how fast the water moves).")
                .defineInRange("floodBlocksPerTick", 2500, 50, 50000);
            b.pop();
        }

        public StormLifecycle.Settings lifecycleSettings() {
            List<? extends Double> list = efWeights.get();
            double[] w = new double[6];
            for (int i = 0; i < 6; i++) {
                w[i] = i < list.size() ? list.get(i) : 0.0;
            }
            return new StormLifecycle.Settings(speedMultiplier.get(), lifetimeMultiplier.get(), sizeMultiplier.get(),
                tornadoChance.get(), w, maxEF.get());
        }
    }

    public static final class Client {
        public final ModConfigSpec.DoubleValue funnelDetail;
        public final ModConfigSpec.DoubleValue cloudDetail;
        public final ModConfigSpec.DoubleValue shaderPackDetail;
        public final ModConfigSpec.BooleanValue debrisParticles;
        public final ModConfigSpec.BooleanValue screenRaindrops;
        public final ModConfigSpec.BooleanValue localWeather;
        public final ModConfigSpec.BooleanValue cameraShake;
        public final ModConfigSpec.IntValue renderDistance;

        Client(ModConfigSpec.Builder b) {
            b.comment("Visual quality").push("visuals");
            funnelDetail = b.comment("How finely tornado funnels and debris clouds are drawn (lower for weaker computers).")
                .defineInRange("funnelDetail", 1.0, 0.1, 3.0);
            cloudDetail = b.comment("Particle density of wall clouds, storm bases and rain shafts.")
                .defineInRange("cloudDetail", 1.0, 0.0, 3.0);
            shaderPackDetail = b.comment("With a shader pack on (through Iris), storms are drawn with this share of their particles, each",
                    "made more opaque so they look about as dense. Shader packs make every particle much costlier to draw.")
                .defineInRange("shaderPackDetail", 0.5, 0.1, 1.0);
            debrisParticles = b.comment("Show small debris chunks orbiting tornadoes.")
                .define("debrisParticles", true);
            screenRaindrops = b.comment("Out in the rain, drops land on the screen as on a windshield and run down it, or",
                    "sideways in the wind (first person only).")
                .define("screenRaindrops", true);
            localWeather = b.comment("Darken the sky and bring rain, thunder and hail only near storms (otherwise vanilla weather is untouched).")
                .define("localWeather", true);
            cameraShake = b.comment("Shake the camera when close to a tornado.")
                .define("cameraShake", true);
            renderDistance = b.comment("Maximum distance (blocks) at which tornado effects are drawn.")
                .defineInRange("renderDistance", 640, 128, 2048);
            b.pop();
        }
    }
}
