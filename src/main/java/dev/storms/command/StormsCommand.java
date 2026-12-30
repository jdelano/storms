package dev.storms.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.storms.physics.EnhancedFujita;
import dev.storms.server.FloodManager;
import dev.storms.server.QuakeManager;
import dev.storms.server.StormManager;
import dev.storms.sim.Earthquake;
import dev.storms.sim.StormLifecycle;
import dev.storms.sim.StormState;
import dev.storms.sim.TornadoState;
import dev.storms.sim.Tsunami;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/**
 * {@code /storms} — spawn and inspect storms.
 * <pre>
 * /storms tornado [EF0..EF5|random] [location]   touch down a tornado (default: 140 blocks ahead, heading your way)
 * /storms supercell [location]                    start a developing supercell that may produce tornadoes
 * /storms blizzard [location]                     start a blizzard (default: just upwind, heading your way)
 * /storms rainstorm [location]                    start an ordinary rain storm (default: just upwind, heading your way)
 * /storms sandstorm [location]                    start a sand storm (default: a few hundred blocks off, heading your way)
 * /storms hurricane [1..5|random] [location]      start a hurricane (default: out to sea, or south-east, heading your way)
 * /storms supercell &lt;location&gt; pinned &lt;radius&gt; [lowestRating]
 * /storms hurricane &lt;category&gt; &lt;location&gt; pinned &lt;radius&gt;
 * /storms blizzard|rainstorm|sandstorm &lt;location&gt; pinned &lt;radius&gt;
 *                                                 a storm that stays within radius blocks of location until unpinned
 * /storms unpin &lt;id&gt;                              release a pinned storm
 * /storms firestorm [location]                  sets the land alight (default: 40 blocks in front of you)
 * /storms meteor [diameter] [location]          a meteor 0.5 to 16 blocks across (default 3), in front of you
 * /storms landslide|avalanche [location]        brings down the steepest slope near you (under snow, for an avalanche)
 * /storms sinkhole [radius] [location]          opens a sinkhole 2 to 20 blocks in radius (default 6) in front of you
 * /storms volcano [location]                    wakes a volcano (default: 180 blocks in front of you), raising a mountain if there's none
 * /storms earthquake &lt;magnitude&gt; [location]      an earthquake, 1.0 to 10.0 (default: just in front of you, its fault across your view)
 * /storms tsunami [height] [location]             send a tsunami ashore (default: 8 blocks high, from out to sea)
 * /storms wind                                    the wind where you stand, and which way storms are moving today
 * /storms list                                    list storms in this dimension
 * /storms info                                    details of the nearest tornado
 * /storms dissipate                               make every tornado rope out
 * /storms clear                                   remove all storms immediately
 * </pre>
 * The commands that start a storm return its ID.
 */
public final class StormsCommand {
    private static final SimpleCommandExceptionType NO_STORMS = new SimpleCommandExceptionType(Component.translatable("storms.command.no_storms"));
    private static final SimpleCommandExceptionType NOT_HERE = new SimpleCommandExceptionType(Component.translatable("storms.command.not_here"));
    private static final SimpleCommandExceptionType BAD_RATING = new SimpleCommandExceptionType(Component.translatable("storms.command.bad_rating"));
    private static final SimpleCommandExceptionType BAD_CATEGORY = new SimpleCommandExceptionType(Component.translatable("storms.command.bad_category"));
    private static final SimpleCommandExceptionType NO_SEA = new SimpleCommandExceptionType(Component.translatable("storms.command.no_sea"));
    private static final SimpleCommandExceptionType NO_SLOPE = new SimpleCommandExceptionType(
        Component.translatable("storms.command.no_slope"));
    private static final SimpleCommandExceptionType NO_SNOW_SLOPE = new SimpleCommandExceptionType(
        Component.translatable("storms.command.no_snow_slope"));
    private static final SimpleCommandExceptionType NO_SINKHOLE = new SimpleCommandExceptionType(
        Component.translatable("storms.command.no_sinkhole"));
    private static final SimpleCommandExceptionType NO_VOLCANO = new SimpleCommandExceptionType(
        Component.translatable("storms.command.no_volcano"));
    private static final SimpleCommandExceptionType NOTHING_TO_BURN = new SimpleCommandExceptionType(
        Component.translatable("storms.command.nothing_to_burn"));
    private static final DynamicCommandExceptionType NO_SUCH_STORM = new DynamicCommandExceptionType(
        id -> Component.translatable("storms.command.no_such_storm", id));
    private static final DynamicCommandExceptionType NOT_PINNED = new DynamicCommandExceptionType(
        id -> Component.translatable("storms.command.not_pinned", id));
    /** The furthest a pinned storm may be allowed to wander from where it was placed, in blocks. */
    private static final int MAX_PIN_RADIUS = 1000;
    /** Not pinned. */
    private static final int UNPINNED = -1;
    private static final SuggestionProvider<CommandSourceStack> RATINGS =
        (c, b) -> SharedSuggestionProvider.suggest(new String[]{"EF0", "EF1", "EF2", "EF3", "EF4", "EF5", "random"}, b);

    private StormsCommand() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("storms")
            .then(Commands.literal("list").executes(StormsCommand::list))
            .then(Commands.literal("info").executes(StormsCommand::info))
            .then(Commands.literal("wind").executes(StormsCommand::wind))
            .then(Commands.literal("tornado")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> tornado(c, null, null))
                .then(Commands.argument("rating", StringArgumentType.word())
                    .suggests(RATINGS)
                    .executes(c -> tornado(c, StringArgumentType.getString(c, "rating"), null))
                    .then(Commands.argument("location", Vec3Argument.vec3())
                        .executes(c -> tornado(c, StringArgumentType.getString(c, "rating"), Vec3Argument.getVec3(c, "location"))))))
            .then(Commands.literal("supercell")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> supercell(c, null, UNPINNED, null))
                .then(Commands.argument("location", Vec3Argument.vec3())
                    .executes(c -> supercell(c, Vec3Argument.getVec3(c, "location"), UNPINNED, null))
                    .then(Commands.literal("pinned")
                        .then(Commands.argument("radius", IntegerArgumentType.integer(0, MAX_PIN_RADIUS))
                            .executes(c -> supercell(c, Vec3Argument.getVec3(c, "location"), IntegerArgumentType.getInteger(c, "radius"), null))
                            .then(Commands.argument("lowestRating", StringArgumentType.word())
                                .suggests(RATINGS)
                                .executes(c -> supercell(c, Vec3Argument.getVec3(c, "location"), IntegerArgumentType.getInteger(c, "radius"),
                                    StringArgumentType.getString(c, "lowestRating"))))))))
            .then(Commands.literal("blizzard")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> blizzard(c, null, UNPINNED))
                .then(Commands.argument("location", Vec3Argument.vec3())
                    .executes(c -> blizzard(c, Vec3Argument.getVec3(c, "location"), UNPINNED))
                    .then(pinned((c, radius) -> blizzard(c, Vec3Argument.getVec3(c, "location"), radius)))))
            .then(Commands.literal("rainstorm")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> rainstorm(c, null, UNPINNED))
                .then(Commands.argument("location", Vec3Argument.vec3())
                    .executes(c -> rainstorm(c, Vec3Argument.getVec3(c, "location"), UNPINNED))
                    .then(pinned((c, radius) -> rainstorm(c, Vec3Argument.getVec3(c, "location"), radius)))))
            .then(Commands.literal("sandstorm")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> sandstorm(c, null, UNPINNED))
                .then(Commands.argument("location", Vec3Argument.vec3())
                    .executes(c -> sandstorm(c, Vec3Argument.getVec3(c, "location"), UNPINNED))
                    .then(pinned((c, radius) -> sandstorm(c, Vec3Argument.getVec3(c, "location"), radius)))))
            .then(Commands.literal("hurricane")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> hurricane(c, null, null, UNPINNED))
                .then(Commands.argument("category", StringArgumentType.word())
                    .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[]{"1", "2", "3", "4", "5", "random"}, b))
                    .executes(c -> hurricane(c, StringArgumentType.getString(c, "category"), null, UNPINNED))
                    .then(Commands.argument("location", Vec3Argument.vec3())
                        .executes(c -> hurricane(c, StringArgumentType.getString(c, "category"), Vec3Argument.getVec3(c, "location"), UNPINNED))
                        .then(pinned((c, radius) -> hurricane(c, StringArgumentType.getString(c, "category"),
                            Vec3Argument.getVec3(c, "location"), radius))))))
            .then(Commands.literal("unpin")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.argument("id", IntegerArgumentType.integer(0))
                    .suggests(StormsCommand::suggestPinned)
                    .executes(c -> unpin(c, IntegerArgumentType.getInteger(c, "id")))))
            .then(Commands.literal("earthquake")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.argument("magnitude", DoubleArgumentType.doubleArg(Earthquake.MIN_MAGNITUDE, Earthquake.MAX_MAGNITUDE))
                    .executes(c -> earthquake(c, DoubleArgumentType.getDouble(c, "magnitude"), null))
                    .then(Commands.argument("location", Vec3Argument.vec3())
                        .executes(c -> earthquake(c, DoubleArgumentType.getDouble(c, "magnitude"), Vec3Argument.getVec3(c, "location"))))))
            .then(Commands.literal("tsunami")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> tsunami(c, 8.0, null))
                .then(Commands.argument("height", DoubleArgumentType.doubleArg(0.5, Tsunami.MAX_HEIGHT))
                    .executes(c -> tsunami(c, DoubleArgumentType.getDouble(c, "height"), null))
                    .then(Commands.argument("location", Vec3Argument.vec3())
                        .executes(c -> tsunami(c, DoubleArgumentType.getDouble(c, "height"), Vec3Argument.getVec3(c, "location"))))))
            .then(Commands.literal("firestorm")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> firestorm(c, null))
                .then(Commands.argument("location", Vec3Argument.vec3())
                    .executes(c -> firestorm(c, Vec3Argument.getVec3(c, "location")))))
            .then(Commands.literal("volcano")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> volcano(c, null))
                .then(Commands.argument("location", Vec3Argument.vec3())
                    .executes(c -> volcano(c, Vec3Argument.getVec3(c, "location")))))
            .then(Commands.literal("meteor")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> meteor(c, 3.0, null))
                .then(Commands.argument("diameter", DoubleArgumentType.doubleArg(dev.storms.sim.Meteor.MIN_SIZE, dev.storms.sim.Meteor.MAX_SIZE))
                    .executes(c -> meteor(c, DoubleArgumentType.getDouble(c, "diameter"), null))
                    .then(Commands.argument("location", Vec3Argument.vec3())
                        .executes(c -> meteor(c, DoubleArgumentType.getDouble(c, "diameter"), Vec3Argument.getVec3(c, "location"))))))
            .then(Commands.literal("landslide")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> slide(c, dev.storms.sim.Slide.Kind.LANDSLIDE, null))
                .then(Commands.argument("location", Vec3Argument.vec3())
                    .executes(c -> slide(c, dev.storms.sim.Slide.Kind.LANDSLIDE, Vec3Argument.getVec3(c, "location")))))
            .then(Commands.literal("avalanche")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> slide(c, dev.storms.sim.Slide.Kind.AVALANCHE, null))
                .then(Commands.argument("location", Vec3Argument.vec3())
                    .executes(c -> slide(c, dev.storms.sim.Slide.Kind.AVALANCHE, Vec3Argument.getVec3(c, "location")))))
            .then(Commands.literal("sinkhole")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> sinkhole(c, 6.0, null))
                .then(Commands.argument("radius", DoubleArgumentType.doubleArg(dev.storms.sim.Sinkhole.MIN_RADIUS, dev.storms.sim.Sinkhole.MAX_RADIUS))
                    .executes(c -> sinkhole(c, DoubleArgumentType.getDouble(c, "radius"), null))
                    .then(Commands.argument("location", Vec3Argument.vec3())
                        .executes(c -> sinkhole(c, DoubleArgumentType.getDouble(c, "radius"), Vec3Argument.getVec3(c, "location"))))))
            .then(Commands.literal("dissipate")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(StormsCommand::dissipate))
            .then(Commands.literal("clear")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(StormsCommand::clear)));
    }

    @FunctionalInterface
    private interface PinnedCommand {
        int run(CommandContext<CommandSourceStack> c, int radius) throws CommandSyntaxException;
    }

    /** {@code pinned <radius>}, after a storm command's location. */
    private static LiteralArgumentBuilder<CommandSourceStack> pinned(PinnedCommand command) {
        return Commands.literal("pinned")
            .then(Commands.argument("radius", IntegerArgumentType.integer(0, MAX_PIN_RADIUS))
                .executes(c -> command.run(c, IntegerArgumentType.getInteger(c, "radius"))));
    }

    /** Pins a storm just made at {@code where}, if asked to, and says so. */
    private static void pinIfAsked(CommandSourceStack source, StormManager manager, StormState s, Vec3 where, int radius,
                                   EnhancedFujita lowestRating) {
        if (radius == UNPINNED) {
            return;
        }
        manager.pin(s, where.x, where.z, radius, lowestRating);
        source.sendSuccess(() -> Component.translatable("storms.command.pinned", s.id, radius, (int) where.x, (int) where.z), true);
    }

    /** Suggests the IDs of the pinned storms in the dimension. */
    private static CompletableFuture<Suggestions> suggestPinned(CommandContext<CommandSourceStack> c, SuggestionsBuilder b) {
        ServerLevel level = c.getSource().getLevel();
        if (!StormManager.supportsStorms(level)) {
            return b.buildFuture();
        }
        return SharedSuggestionProvider.suggest(StormManager.get(level).storms().stream().filter(s -> s.pinned).map(s -> Integer.toString(s.id)), b);
    }

    private static int unpin(CommandContext<CommandSourceStack> c, int id) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        StormManager manager = manager(source);
        StormState s = manager.byId(id);
        if (s == null) {
            throw NO_SUCH_STORM.create(id);
        }
        if (!s.pinned) {
            throw NOT_PINNED.create(id);
        }
        manager.unpin(s);
        source.sendSuccess(() -> Component.translatable("storms.command.unpinned", id), true);
        return id;
    }

    private static StormManager manager(CommandSourceStack source) throws CommandSyntaxException {
        ServerLevel level = source.getLevel();
        if (!StormManager.supportsStorms(level)) {
            throw NOT_HERE.create();
        }
        return StormManager.get(level);
    }

    private static EnhancedFujita parseRating(String text, StormManager manager) throws CommandSyntaxException {
        if (text == null || text.equalsIgnoreCase("random")) {
            return StormLifecycle.rollRating(manager.environment());
        }
        String t = text.toUpperCase(Locale.ROOT).replace("EF", "").replace("F", "");
        try {
            int level = Integer.parseInt(t);
            if (level < 0 || level > 5) {
                throw BAD_RATING.create();
            }
            return EnhancedFujita.byLevel(level);
        } catch (NumberFormatException e) {
            throw BAD_RATING.create();
        }
    }

    private static int tornado(CommandContext<CommandSourceStack> c, String ratingText, Vec3 location) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        StormManager manager = manager(source);
        EnhancedFujita rating = parseRating(ratingText, manager);
        Vec3 origin = source.getPosition();
        Vec3 at = location;
        if (at == null) {
            // 140 blocks in front of whoever ran the command.
            Vec3 look = Vec3.directionFromRotation(0, source.getRotation().y);
            at = origin.add(look.x * 140.0, 0, look.z * 140.0);
        }
        // Head toward the command's source so the tornado comes into view.
        double heading = Math.atan2(origin.z - at.z, origin.x - at.x);
        if (location != null && origin.distanceToSqr(at) < 16.0) {
            heading = manager.prevailingHeading();
        }
        heading += (source.getLevel().getRandom().nextDouble() - 0.5) * 0.3;
        StormState storm = manager.createTornado(at.x, at.z, heading, rating);
        TornadoState t = storm.tornado;
        final Vec3 where = at;
        source.sendSuccess(() -> Component.translatable("storms.command.tornado", rating.name(),
            (int) where.x, (int) where.z, (int) Math.round(t.peakVMax + storm.speed())), true);
        return storm.id;
    }

    private static int supercell(CommandContext<CommandSourceStack> c, Vec3 location, int pinRadius, String lowestRatingText)
        throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        StormManager manager = manager(source);
        EnhancedFujita lowestRating = lowestRatingText == null ? null : parseRating(lowestRatingText, manager);
        Vec3 origin = source.getPosition();
        // On the prevailing wind, from upwind of you.
        double heading = manager.prevailingHeading();
        Vec3 at = location;
        if (at == null) {
            at = origin.add(-Math.cos(heading) * 320.0, 0, -Math.sin(heading) * 320.0);
        }
        StormState s = manager.createStorm(at.x, at.z, heading);
        final Vec3 where = at;
        source.sendSuccess(() -> Component.translatable("storms.command.supercell", s.id, (int) where.x, (int) where.z), true);
        pinIfAsked(source, manager, s, where, pinRadius, lowestRating);
        return s.id;
    }

    private static int blizzard(CommandContext<CommandSourceStack> c, Vec3 location, int pinRadius) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        StormManager manager = manager(source);
        Vec3 origin = source.getPosition();
        // On the prevailing wind, close enough upwind that its snow reaches you while it builds up.
        double heading = manager.prevailingHeading();
        Vec3 at = location;
        if (at == null) {
            at = origin.add(-Math.cos(heading) * 220.0, 0, -Math.sin(heading) * 220.0);
        }
        StormState s = manager.createBlizzard(at.x, at.z, heading);
        final Vec3 where = at;
        source.sendSuccess(() -> Component.translatable("storms.command.blizzard", s.id, (int) where.x, (int) where.z), true);
        pinIfAsked(source, manager, s, where, pinRadius, null);
        return s.id;
    }

    private static int rainstorm(CommandContext<CommandSourceStack> c, Vec3 location, int pinRadius) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        StormManager manager = manager(source);
        Vec3 origin = source.getPosition();
        // On the prevailing wind, close enough upwind that its rain reaches you while it builds up.
        double heading = manager.prevailingHeading();
        Vec3 at = location;
        if (at == null) {
            at = origin.add(-Math.cos(heading) * 180.0, 0, -Math.sin(heading) * 180.0);
        }
        StormState s = manager.createRainstorm(at.x, at.z, heading);
        final Vec3 where = at;
        source.sendSuccess(() -> Component.translatable("storms.command.rainstorm", s.id, (int) where.x, (int) where.z), true);
        pinIfAsked(source, manager, s, where, pinRadius, null);
        return s.id;
    }

    private static int sandstorm(CommandContext<CommandSourceStack> c, Vec3 location, int pinRadius) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        StormManager manager = manager(source);
        Vec3 origin = source.getPosition();
        // From any side, as sand storms come, far enough off to watch its wall come in.
        double heading = source.getLevel().getRandom().nextDouble() * Math.PI * 2.0;
        Vec3 at = location;
        if (at == null) {
            at = origin.add(-Math.cos(heading) * 420.0, 0, -Math.sin(heading) * 420.0);
        }
        StormState s = manager.createSandstorm(at.x, at.z, heading);
        final Vec3 where = at;
        source.sendSuccess(() -> Component.translatable("storms.command.sandstorm", s.id, (int) where.x, (int) where.z), true);
        pinIfAsked(source, manager, s, where, pinRadius, null);
        return s.id;
    }

    private static int hurricane(CommandContext<CommandSourceStack> c, String categoryText, Vec3 location, int pinRadius)
        throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        StormManager manager = manager(source);
        int category;
        if (categoryText == null || categoryText.equalsIgnoreCase("random")) {
            category = StormLifecycle.rollCategory(source.getLevel().getRandom().nextDouble());
        } else {
            try {
                category = Integer.parseInt(categoryText.replaceAll("(?i)^cat(egory)?", ""));
            } catch (NumberFormatException e) {
                throw BAD_CATEGORY.create();
            }
            if (category < 1 || category > 5) {
                throw BAD_CATEGORY.create();
            }
        }
        Vec3 origin = source.getPosition();
        Vec3 at = location;
        double heading;
        if (at == null) {
            // Out to sea if there is sea nearby, else from the south-east; close enough that its
            // outer bands are already overhead, and heading straight in.
            double bearing = manager.seawardBearing(origin.x, origin.z);
            if (Double.isNaN(bearing)) {
                bearing = Math.PI / 4.0;
            }
            at = origin.add(Math.cos(bearing) * 520.0, 0, Math.sin(bearing) * 520.0);
            heading = bearing + Math.PI;
        } else {
            heading = Math.atan2(origin.z - at.z, origin.x - at.x);
            if (at.distanceToSqr(origin.x, at.y, origin.z) < 1.0) {
                heading = -3.0 * Math.PI / 4.0;
            }
        }
        StormState s = manager.createHurricane(at.x, at.z, heading, category);
        // Skip the slow build-up out at sea: it is at full strength from the next tick.
        s.phaseTicks = s.phaseDuration;
        s.intensity = 1.0;
        final Vec3 where = at;
        final int cat = category;
        source.sendSuccess(() -> Component.translatable("storms.command.hurricane", cat, s.id, (int) where.x, (int) where.z), true);
        pinIfAsked(source, manager, s, where, pinRadius, null);
        return s.id;
    }

    private static int earthquake(CommandContext<CommandSourceStack> c, double magnitude, Vec3 location) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        manager(source);
        QuakeManager quakes = QuakeManager.get(source.getLevel());
        Vec3 origin = source.getPosition();
        Vec3 at = location;
        double strike;
        if (at == null) {
            // In front of whoever ran it, with the fault running across their view: close enough
            // to watch the ground split open, far enough not to fall in.
            Vec3 look = Vec3.directionFromRotation(0, source.getRotation().y);
            double away = 30.0 + 3.0 * new Earthquake(0, 0, 0, 0, magnitude, 0).maxHalfWidth();
            at = origin.add(look.x * away, 0, look.z * away);
            strike = Math.atan2(look.z, look.x) + Math.PI / 2.0;
        } else {
            strike = source.getLevel().getRandom().nextDouble() * Math.PI;
        }
        Earthquake q = quakes.startEarthquake(at.x, at.z, magnitude, strike, false);
        final Vec3 where = at;
        source.sendSuccess(() -> Component.translatable("storms.command.earthquake",
            String.format(Locale.ROOT, "%.1f", q.magnitude), (int) where.x, (int) where.z,
            (int) Math.round(q.faultLength()),
            Component.translatable("storms.quake.mmi." + Earthquake.roman(Earthquake.faultIntensity(q.magnitude)))), true);
        return 1;
    }

    /**
     * Sets the land alight: by default a little way off in front, so the fire can be watched as
     * it takes hold and runs before the wind. Returns the fire's ID.
     */
    private static int firestorm(CommandContext<CommandSourceStack> c, Vec3 location) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        manager(source);
        Vec3 at = location;
        if (at == null) {
            Vec3 look = Vec3.directionFromRotation(0, source.getRotation().y);
            at = source.getPosition().add(look.x * 40.0, 0, look.z * 40.0);
        }
        dev.storms.sim.Wildfire fire = dev.storms.server.FireManager.get(source.getLevel()).ignite(at.x, at.z);
        if (fire == null) {
            throw NOTHING_TO_BURN.create();
        }
        final Vec3 where = at;
        source.sendSuccess(() -> Component.translatable("storms.command.firestorm", fire.id, (int) where.x, (int) where.z), true);
        return fire.id;
    }

    /**
     * Wakes a volcano: by default 180 blocks in front, far enough to watch it rise and erupt.
     * Returns its ID.
     */
    private static int volcano(CommandContext<CommandSourceStack> c, Vec3 location) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        manager(source);
        Vec3 at = location;
        if (at == null) {
            Vec3 look = Vec3.directionFromRotation(0, source.getRotation().y);
            at = source.getPosition().add(look.x * 180.0, 0, look.z * 180.0);
        }
        dev.storms.sim.Volcano v = dev.storms.server.VolcanoManager.get(source.getLevel()).start(at.x, at.z);
        if (v == null) {
            throw NO_VOLCANO.create();
        }
        source.sendSuccess(() -> Component.translatable(v.builds ? "storms.command.volcano.rising" : "storms.command.volcano.mountain",
            v.id, (int) v.x, (int) v.z, v.summitY), true);
        return v.id;
    }

    /**
     * Sends a meteor down: by default in front, far enough to watch it come in and strike from
     * outside its blast (or as far as can be seen, for the biggest). Returns its ID.
     */
    private static int meteor(CommandContext<CommandSourceStack> c, double diameter, Vec3 location) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        manager(source);
        Vec3 at = location;
        if (at == null) {
            double blast = new dev.storms.sim.Meteor(0, 0, diameter, 0, 0, 0, 0, 0.5).blastRadius();
            Vec3 look = Vec3.directionFromRotation(0, source.getRotation().y);
            double away = Math.min(150.0, Math.max(70.0, blast * 1.2));
            at = source.getPosition().add(look.x * away, 0, look.z * away);
        }
        dev.storms.sim.Meteor m = dev.storms.server.HazardManager.get(source.getLevel()).meteor(at.x, at.z, diameter);
        final Vec3 where = at;
        source.sendSuccess(() -> Component.translatable("storms.command.meteor", m.id, String.format(Locale.ROOT, "%.1f", m.size),
            (int) where.x, (int) where.z, (int) Math.round(m.craterRadius() * 2.0), String.format(Locale.ROOT, "%.1f", m.magnitude())), true);
        return m.id;
    }

    /** Brings down the steepest slope near a spot (under snow, for an avalanche). Returns its ID. */
    private static int slide(CommandContext<CommandSourceStack> c, dev.storms.sim.Slide.Kind kind, Vec3 location) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        manager(source);
        Vec3 at = location != null ? location : source.getPosition();
        dev.storms.sim.Slide s = dev.storms.server.HazardManager.get(source.getLevel()).slide(kind, at.x, at.z);
        boolean snow = kind == dev.storms.sim.Slide.Kind.AVALANCHE;
        if (s == null) {
            throw (snow ? NO_SNOW_SLOPE : NO_SLOPE).create();
        }
        source.sendSuccess(() -> Component.translatable(snow ? "storms.command.avalanche" : "storms.command.landslide", s.id, (int) s.xs[0],
            (int) s.zs[0], s.count), true);
        return s.id;
    }

    /** Opens a sinkhole: by default 30 blocks in front. Returns its ID. */
    private static int sinkhole(CommandContext<CommandSourceStack> c, double radius, Vec3 location) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        manager(source);
        Vec3 at = location;
        if (at == null) {
            Vec3 look = Vec3.directionFromRotation(0, source.getRotation().y);
            double away = 12.0 + radius * 2.0;
            at = source.getPosition().add(look.x * away, 0, look.z * away);
        }
        dev.storms.sim.Sinkhole h = dev.storms.server.HazardManager.get(source.getLevel()).sinkhole(at.x, at.z, radius);
        if (h == null) {
            throw NO_SINKHOLE.create();
        }
        source.sendSuccess(() -> Component.translatable("storms.command.sinkhole", h.id, (int) h.x, (int) h.z,
            (int) Math.round(h.radius * 2.0), (int) Math.round(h.depth)), true);
        return h.id;
    }

    private static int tsunami(CommandContext<CommandSourceStack> c, double height, Vec3 location) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        StormManager manager = manager(source);
        Vec3 origin = source.getPosition();
        Vec3 at = location;
        if (at == null) {
            double bearing = manager.openSeaBearing(origin.x, origin.z);
            if (Double.isNaN(bearing)) {
                throw NO_SEA.create();
            }
            at = origin.add(Math.cos(bearing) * Tsunami.REFERENCE_DISTANCE, 0, Math.sin(bearing) * Tsunami.REFERENCE_DISTANCE);
        }
        Tsunami t = QuakeManager.get(source.getLevel()).startTsunami(at.x, at.z, height);
        final Vec3 where = at;
        int seconds = (int) Math.round(Math.hypot(origin.x - where.x, origin.z - where.z) / Tsunami.SPEED / 20.0);
        source.sendSuccess(() -> Component.translatable("storms.command.tsunami",
            String.format(Locale.ROOT, "%.0f", t.height), (int) where.x, (int) where.z, seconds), true);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        StormManager manager = manager(source);
        QuakeManager quakes = QuakeManager.get(source.getLevel());
        int flooded = FloodManager.get(source.getLevel()).floodedBlocks();
        java.util.List<dev.storms.sim.Wildfire> fires = dev.storms.server.FireManager.get(source.getLevel()).fires();
        java.util.List<dev.storms.sim.Volcano> volcanoes = dev.storms.server.VolcanoManager.get(source.getLevel()).volcanoes();
        dev.storms.server.HazardManager hazards = dev.storms.server.HazardManager.get(source.getLevel());
        if (manager.storms().isEmpty() && quakes.quakes().isEmpty() && quakes.tsunamis().isEmpty() && flooded == 0 && fires.isEmpty()
            && volcanoes.isEmpty() && hazards.count() == 0) {
            throw NO_STORMS.create();
        }
        Vec3 p = source.getPosition();
        for (dev.storms.sim.Meteor m : hazards.meteors()) {
            if (m.fragment) {
                continue;
            }
            int dist = (int) Math.hypot(m.x - p.x, m.z - p.z);
            String dir = StormManager.compass(m.x - p.x, m.z - p.z);
            source.sendSuccess(() -> Component.translatable(m.impacted() ? "storms.command.list.meteor_struck" : "storms.command.list.meteor",
                m.id, String.format(Locale.ROOT, "%.1f", m.size), dist, Component.translatable("storms.compass." + dir)), false);
        }
        for (dev.storms.sim.Slide s : hazards.slides()) {
            int dist = (int) Math.hypot(s.xs[0] - p.x, s.zs[0] - p.z);
            String dir = StormManager.compass(s.xs[0] - p.x, s.zs[0] - p.z);
            source.sendSuccess(() -> Component.translatable("storms.command.list." + s.kind.name().toLowerCase(Locale.ROOT), s.id, dist,
                Component.translatable("storms.compass." + dir)), false);
        }
        for (dev.storms.sim.Sinkhole h : hazards.sinkholes()) {
            int dist = (int) Math.hypot(h.x - p.x, h.z - p.z);
            String dir = StormManager.compass(h.x - p.x, h.z - p.z);
            source.sendSuccess(() -> Component.translatable("storms.command.list.sinkhole", h.id, dist,
                Component.translatable("storms.compass." + dir), (int) Math.round(h.radius * 2.0)), false);
        }
        for (dev.storms.sim.Volcano v : volcanoes) {
            int dist = (int) Math.hypot(v.x - p.x, v.z - p.z);
            String dir = StormManager.compass(v.x - p.x, v.z - p.z);
            source.sendSuccess(() -> Component.translatable("storms.command.list.volcano", v.id, dist, Component.translatable("storms.compass." + dir),
                Component.translatable("storms.volcano.phase." + v.phase.name().toLowerCase(Locale.ROOT)), v.flows.size()), false);
        }
        for (dev.storms.sim.Wildfire f : fires) {
            int dist = (int) Math.hypot(f.originX - p.x, f.originZ - p.z);
            String dir = StormManager.compass(f.originX - p.x, f.originZ - p.z);
            source.sendSuccess(() -> Component.translatable("storms.command.list.firestorm", f.id, dist, Component.translatable("storms.compass." + dir),
                f.burning().size() * dev.storms.sim.Wildfire.CELL * dev.storms.sim.Wildfire.CELL,
                f.burnedCount() * dev.storms.sim.Wildfire.CELL * dev.storms.sim.Wildfire.CELL), false);
        }
        for (Earthquake q : quakes.quakes()) {
            int dist = (int) Math.hypot(q.x - p.x, q.z - p.z);
            String dir = StormManager.compass(q.x - p.x, q.z - p.z);
            source.sendSuccess(() -> Component.translatable("storms.command.list.earthquake", q.id,
                String.format(Locale.ROOT, "%.1f", q.magnitude), dist, Component.translatable("storms.compass." + dir),
                Component.translatable("storms.quake.mmi." + Earthquake.roman(q.intensityAt(p.x, p.z)))), false);
        }
        for (Tsunami t : quakes.tsunamis()) {
            int dist = (int) Math.hypot(t.x - p.x, t.z - p.z);
            String dir = StormManager.compass(t.x - p.x, t.z - p.z);
            source.sendSuccess(() -> Component.translatable("storms.command.list.tsunami", t.id,
                String.format(Locale.ROOT, "%.0f", t.height), dist, Component.translatable("storms.compass." + dir),
                (int) Math.round(t.frontDistance())), false);
        }
        if (flooded > 0) {
            source.sendSuccess(() -> Component.translatable("storms.command.list.flood", flooded), false);
        }
        for (StormState s : manager.storms()) {
            int dist = (int) Math.hypot(s.x - p.x, s.z - p.z);
            String dir = StormManager.compass(s.x - p.x, s.z - p.z);
            // A pinned storm says where it is held, and how far it may wander.
            Component pin = !s.pinned ? Component.empty()
                : Component.translatable("storms.command.list.pinned", s.pinRadius, (int) Math.floor(s.anchorX), (int) Math.floor(s.anchorZ))
                    .withStyle(ChatFormatting.AQUA);
            if (s.isHurricane()) {
                Component strength = s.category() > 0 ? Component.translatable("storms.command.list.category", s.category())
                    : Component.translatable("storms.command.list.tropical_storm");
                source.sendSuccess(() -> Component.translatable("storms.command.list.hurricane", s.id,
                    s.phase.name().toLowerCase(Locale.ROOT), dist, Component.translatable("storms.compass." + dir), strength,
                    (int) Math.round(s.eyeRadius()), (int) Math.round(s.eyewallRadius())).append(pin), false);
                continue;
            }
            if (!s.kind.rotates()) {
                source.sendSuccess(() -> Component.translatable("storms.command.list." + s.kind.id(), s.id,
                    s.phase.name().toLowerCase(Locale.ROOT), dist, Component.translatable("storms.compass." + dir), Component.empty())
                    .append(pin), false);
                continue;
            }
            Component tornado = s.tornado == null
                ? Component.translatable("storms.command.list.no_tornado").withStyle(ChatFormatting.GRAY)
                : Component.translatable("storms.command.list.tornado", ratingName(s.tornado), s.tornado.stage.name().toLowerCase(Locale.ROOT))
                    .withStyle(ChatFormatting.RED);
            source.sendSuccess(() -> Component.translatable("storms.command.list.entry", s.id,
                s.phase.name().toLowerCase(Locale.ROOT), dist, Component.translatable("storms.compass." + dir), tornado).append(pin), false);
        }
        return manager.storms().size() + quakes.quakes().size() + quakes.tsunamis().size();
    }

    private static String ratingName(TornadoState t) {
        EnhancedFujita ef = t.rating();
        return ef == null ? "EF0-" : ef.name();
    }

    private static int info(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        StormManager manager = manager(source);
        Vec3 p = source.getPosition();
        TornadoState best = null;
        double bestDist = Double.MAX_VALUE;
        for (StormState s : manager.storms()) {
            if (s.tornado != null) {
                double d = Math.hypot(s.tornado.x - p.x, s.tornado.z - p.z);
                if (d < bestDist) {
                    bestDist = d;
                    best = s.tornado;
                }
            }
        }
        if (best == null) {
            throw NO_STORMS.create();
        }
        TornadoState t = best;
        int dist = (int) bestDist;
        String dir = StormManager.compass(t.x - p.x, t.z - p.z);
        String heading = StormManager.compass(t.vx, t.vz);
        double peak = t.peakGroundWind();
        source.sendSuccess(() -> Component.translatable("storms.command.info",
            ratingName(t), (int) Math.round(peak), (int) Math.round(EnhancedFujita.msToMph(peak)),
            (int) Math.round(t.coreRadius * 2), dist, Component.translatable("storms.compass." + dir),
            Component.translatable("storms.compass." + heading), (int) Math.round(t.translationSpeed() * 3.6),
            t.stage.name().toLowerCase(Locale.ROOT), (int) Math.round(t.vortex.pressureDeficit(0) / 100.0),
            t.subVortices), false);
        return 1;
    }

    private static int wind(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        StormManager manager = manager(source);
        Vec3 p = source.getPosition();
        double speed = manager.windSpeedAt(p.x, p.y + 1.0, p.z);
        EnhancedFujita ef = EnhancedFujita.fromWindSpeed(speed);
        source.sendSuccess(() -> Component.translatable("storms.command.wind", (int) Math.round(speed),
            (int) Math.round(EnhancedFujita.msToMph(speed)), ef == null ? "-" : ef.name()), false);
        double heading = manager.prevailingHeading();
        source.sendSuccess(() -> Component.translatable("storms.command.wind.prevailing",
            Component.translatable("storms.compass." + StormManager.compass(Math.cos(heading), Math.sin(heading))),
            Component.translatable("storms.compass." + StormManager.compass(-Math.cos(heading), -Math.sin(heading)))), false);
        return (int) speed;
    }

    private static int dissipate(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        StormManager manager = manager(c.getSource());
        int n = 0;
        for (StormState s : manager.storms()) {
            if (s.tornado != null) {
                StormLifecycle.beginRopeOut(s.tornado, manager.environment().random(), manager.environment().settings());
                n++;
            }
        }
        if (n == 0) {
            throw NO_STORMS.create();
        }
        int count = n;
        c.getSource().sendSuccess(() -> Component.translatable("storms.command.dissipate", count), true);
        return n;
    }

    private static int clear(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        StormManager manager = manager(c.getSource());
        QuakeManager quakes = QuakeManager.get(c.getSource().getLevel());
        dev.storms.server.FireManager fires = dev.storms.server.FireManager.get(c.getSource().getLevel());
        dev.storms.server.VolcanoManager volcanoes = dev.storms.server.VolcanoManager.get(c.getSource().getLevel());
        dev.storms.server.HazardManager hazards = dev.storms.server.HazardManager.get(c.getSource().getLevel());
        int n = manager.storms().size() + quakes.quakes().size() + quakes.tsunamis().size() + fires.fires().size() + volcanoes.volcanoes().size()
            + hazards.count();
        hazards.clear();
        manager.clear();
        quakes.clear();
        fires.clear();
        volcanoes.clear();
        c.getSource().sendSuccess(() -> Component.translatable("storms.command.clear", n), true);
        return n;
    }
}
