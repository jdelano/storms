package dev.storms.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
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
 * /storms earthquake &lt;magnitude&gt; [location]      an earthquake, 1.0 to 10.0 (default: just in front of you, its fault across your view)
 * /storms tsunami [height] [location]             send a tsunami ashore (default: 8 blocks high, from out to sea)
 * /storms wind                                    the wind where you stand, and which way storms are moving today
 * /storms list                                    list storms in this dimension
 * /storms info                                    details of the nearest tornado
 * /storms dissipate                               make every tornado rope out
 * /storms clear                                   remove all storms immediately
 * </pre>
 */
public final class StormsCommand {
    private static final SimpleCommandExceptionType NO_STORMS = new SimpleCommandExceptionType(Component.translatable("storms.command.no_storms"));
    private static final SimpleCommandExceptionType NOT_HERE = new SimpleCommandExceptionType(Component.translatable("storms.command.not_here"));
    private static final SimpleCommandExceptionType BAD_RATING = new SimpleCommandExceptionType(Component.translatable("storms.command.bad_rating"));
    private static final SimpleCommandExceptionType BAD_CATEGORY = new SimpleCommandExceptionType(Component.translatable("storms.command.bad_category"));
    private static final SimpleCommandExceptionType NO_SEA = new SimpleCommandExceptionType(Component.translatable("storms.command.no_sea"));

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
                    .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[]{"EF0", "EF1", "EF2", "EF3", "EF4", "EF5", "random"}, b))
                    .executes(c -> tornado(c, StringArgumentType.getString(c, "rating"), null))
                    .then(Commands.argument("location", Vec3Argument.vec3())
                        .executes(c -> tornado(c, StringArgumentType.getString(c, "rating"), Vec3Argument.getVec3(c, "location"))))))
            .then(Commands.literal("supercell")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> supercell(c, null))
                .then(Commands.argument("location", Vec3Argument.vec3())
                    .executes(c -> supercell(c, Vec3Argument.getVec3(c, "location")))))
            .then(Commands.literal("blizzard")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> blizzard(c, null))
                .then(Commands.argument("location", Vec3Argument.vec3())
                    .executes(c -> blizzard(c, Vec3Argument.getVec3(c, "location")))))
            .then(Commands.literal("rainstorm")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> rainstorm(c, null))
                .then(Commands.argument("location", Vec3Argument.vec3())
                    .executes(c -> rainstorm(c, Vec3Argument.getVec3(c, "location")))))
            .then(Commands.literal("sandstorm")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> sandstorm(c, null))
                .then(Commands.argument("location", Vec3Argument.vec3())
                    .executes(c -> sandstorm(c, Vec3Argument.getVec3(c, "location")))))
            .then(Commands.literal("hurricane")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(c -> hurricane(c, null, null))
                .then(Commands.argument("category", StringArgumentType.word())
                    .suggests((c, b) -> SharedSuggestionProvider.suggest(new String[]{"1", "2", "3", "4", "5", "random"}, b))
                    .executes(c -> hurricane(c, StringArgumentType.getString(c, "category"), null))
                    .then(Commands.argument("location", Vec3Argument.vec3())
                        .executes(c -> hurricane(c, StringArgumentType.getString(c, "category"), Vec3Argument.getVec3(c, "location"))))))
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
            .then(Commands.literal("dissipate")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(StormsCommand::dissipate))
            .then(Commands.literal("clear")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(StormsCommand::clear)));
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
        return 1;
    }

    private static int supercell(CommandContext<CommandSourceStack> c, Vec3 location) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        StormManager manager = manager(source);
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
        return 1;
    }

    private static int blizzard(CommandContext<CommandSourceStack> c, Vec3 location) throws CommandSyntaxException {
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
        return 1;
    }

    private static int rainstorm(CommandContext<CommandSourceStack> c, Vec3 location) throws CommandSyntaxException {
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
        return 1;
    }

    private static int sandstorm(CommandContext<CommandSourceStack> c, Vec3 location) throws CommandSyntaxException {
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
        return 1;
    }

    private static int hurricane(CommandContext<CommandSourceStack> c, String categoryText, Vec3 location) throws CommandSyntaxException {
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
        return 1;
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
        if (manager.storms().isEmpty() && quakes.quakes().isEmpty() && quakes.tsunamis().isEmpty() && flooded == 0) {
            throw NO_STORMS.create();
        }
        Vec3 p = source.getPosition();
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
            if (!s.kind.rotates()) {
                Component strength = !s.isHurricane() ? Component.empty()
                    : s.category() > 0 ? Component.translatable("storms.command.list.category", s.category())
                    : Component.translatable("storms.command.list.tropical_storm");
                source.sendSuccess(() -> Component.translatable("storms.command.list." + s.kind.id(), s.id,
                    s.phase.name().toLowerCase(Locale.ROOT), dist, Component.translatable("storms.compass." + dir), strength), false);
                continue;
            }
            Component tornado = s.tornado == null
                ? Component.translatable("storms.command.list.no_tornado").withStyle(ChatFormatting.GRAY)
                : Component.translatable("storms.command.list.tornado", ratingName(s.tornado), s.tornado.stage.name().toLowerCase(Locale.ROOT))
                    .withStyle(ChatFormatting.RED);
            source.sendSuccess(() -> Component.translatable("storms.command.list.entry", s.id,
                s.phase.name().toLowerCase(Locale.ROOT), dist, Component.translatable("storms.compass." + dir), tornado), false);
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
        int n = manager.storms().size() + quakes.quakes().size() + quakes.tsunamis().size();
        manager.clear();
        quakes.clear();
        c.getSource().sendSuccess(() -> Component.translatable("storms.command.clear", n), true);
        return n;
    }
}
