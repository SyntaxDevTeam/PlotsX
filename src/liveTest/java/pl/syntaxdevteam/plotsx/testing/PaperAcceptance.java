package pl.syntaxdevteam.plotsx.testing;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Enderman;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.entity.Skeleton;
import org.bukkit.entity.Snowman;
import org.bukkit.entity.Wither;
import org.bukkit.entity.Zombie;
import org.bukkit.event.Event;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityInteractEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;
import pl.syntaxdevteam.plotsx.PlotsX;
import pl.syntaxdevteam.plotsx.api.*;
import pl.syntaxdevteam.plotsx.databases.DatabaseHandler;
import kotlin.Unit;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.sql.*;
import java.util.*;

/** Run only on a disposable localhost server. Seeds its empty database and stops the server. */
public final class PaperAcceptance extends JavaPlugin {
    private final List<String> checks = new ArrayList<>();
    private void check(boolean result, String label) {
        if (!result) throw new AssertionError(label);
        checks.add("PASS " + label);
    }
    private final java.util.concurrent.atomic.AtomicBoolean finished = new java.util.concurrent.atomic.AtomicBoolean();
    @Override public void onEnable() {
        getDataFolder().mkdirs();
        getServer().getScheduler().runTaskLater(this, () -> {
            try { runChecks(); }
            catch (Throwable error) { finish(error); }
        }, 20L);
        getServer().getScheduler().runTaskLater(this, () -> finish(new AssertionError("acceptance timeout")), 1200L);
    }
    private void finish(Throwable error) {
        if (!finished.compareAndSet(false, true)) return;
        if (error == null) checks.add("RESULT PASS");
        else { checks.add("RESULT FAIL " + error); error.printStackTrace(); }
        try { Files.write(getDataFolder().toPath().resolve("result.txt"), checks); }
        catch (Exception failure) { failure.printStackTrace(); }
        getServer().shutdown();
    }
    private Player player(UUID uuid, World world) {
        PlayerInventory inventory = (PlayerInventory) Proxy.newProxyInstance(getClassLoader(),
            new Class<?>[]{PlayerInventory.class}, (proxy, method, args) -> switch (method.getName()) {
                case "getItemInMainHand", "getItemInOffHand" -> new ItemStack(Material.AIR);
                default -> throw new UnsupportedOperationException(method.getName());
            });
        return (Player) Proxy.newProxyInstance(getClassLoader(), new Class<?>[]{Player.class}, (proxy, method, args) -> {
            return switch (method.getName()) {
                case "getUniqueId" -> uuid;
                case "getName" -> "Acceptance";
                case "getWorld" -> world;
                case "getInventory" -> inventory;
                case "getLocation" -> new Location(world, 0, 64, 0);
                case "getEffectivePermissions" -> Set.of();
                case "getGameMode" -> GameMode.SURVIVAL;
                case "hashCode" -> uuid.hashCode();
                case "equals" -> proxy == args[0];
                case "toString" -> "AcceptancePlayer";
                default -> {
                    if (method.getReturnType() == boolean.class) yield false;
                    if (method.getReturnType() == int.class) yield 0;
                    if (method.getReturnType() == long.class) yield 0L;
                    if (method.getReturnType() == float.class) yield 0F;
                    if (method.getReturnType() == double.class) yield 0D;
                    yield null;
                }
            };
        });
    }
    @FunctionalInterface private interface SqlWork { void accept(Connection connection) throws Exception; }
    /** Test-only access, preserving SyntaxDB's scoped connection lifecycle. */
    private void withJdbc(DatabaseHandler handler, SqlWork work) throws Exception {
        var method = DatabaseHandler.class.getDeclaredMethod("database");
        method.setAccessible(true);
        var database = (pl.syntaxdevteam.syntaxdb.Database) method.invoke(handler);
        database.withConnection(connection -> {
            try { work.accept(connection); }
            catch (Exception failure) { throw new IllegalStateException("Acceptance fixture failed", failure); }
            return Unit.INSTANCE;
        });
    }
    private record FrameShot(ItemFrame frame, Arrow arrow) {
        void remove() {
            arrow.remove();
            frame.remove();
        }
    }

    private FrameShot shootAtFrame(World world, Skeleton shooter, int x, int z, EntityType frameType) {
        Block space = world.getBlockAt(x, 100, z);
        for (int column = x; column <= 46; column++) {
            world.getBlockAt(column, 100, z).setType(Material.AIR);
        }
        space.getRelative(BlockFace.WEST).setType(Material.STONE);
        ItemFrame frame = (ItemFrame) world.spawnEntity(space.getLocation(), frameType);
        frame.setFacingDirection(BlockFace.EAST, true);
        frame.setItem(new ItemStack(Material.DIAMOND), false);

        Vector target = frame.getBoundingBox().getCenter();
        Arrow arrow = world.spawn(new Location(world, 46.5, target.getY(), target.getZ()), Arrow.class);
        arrow.setShooter(shooter);
        arrow.setGravity(false);
        arrow.setVelocity(new Vector(-1.5, 0, 0));
        return new FrameShot(frame, arrow);
    }

    private void checkMobProjectiles(World world, PlotsXApi api) {
        world.addPluginChunkTicket(2, 2, this);
        Skeleton skeleton = world.spawn(new Location(world, 46.5, 100, 37.5), Skeleton.class);
        skeleton.setAI(false);
        skeleton.setGravity(false);
        check(api.getPlotAt(world.getName(), 46, 37) == null, "skeleton stands outside the plot");
        FrameShot regular = shootAtFrame(world, skeleton, 40, 39, EntityType.ITEM_FRAME);
        FrameShot glow = shootAtFrame(world, skeleton, 40, 40, EntityType.GLOW_ITEM_FRAME);
        FrameShot outside = shootAtFrame(world, skeleton, 44, 41, EntityType.ITEM_FRAME);

        getServer().getScheduler().runTaskLater(this, () -> {
            try {
                check(regular.frame().isValid() && regular.frame().getItem().getType() == Material.DIAMOND
                    && !regular.arrow().isValid(), "skeleton arrow stops and the item stays in the plot frame"
                    + " (frame valid=" + regular.frame().isValid() + ", item=" + regular.frame().getItem().getType()
                    + ", arrow x=" + regular.arrow().getX() + ")");
                check(glow.frame().isValid() && glow.frame().getItem().getType() == Material.DIAMOND
                    && !glow.arrow().isValid(), "skeleton arrow stops and the item stays in the plot glow frame");
                check(outside.frame().isValid() && outside.frame().getItem().getType().isAir(),
                    "skeleton arrow knocks the item out of the unclaimed frame");
                finish(null);
            } catch (Throwable error) {
                finish(error);
            } finally {
                outside.remove();
                glow.remove();
                regular.remove();
                skeleton.remove();
                world.removePluginChunkTicket(2, 2, this);
            }
        }, 60L);
    }

    private void checkBoneMeal(World world, Player owner, Player visitor) {
        Block inside = world.getBlockAt(-1, 64, -1);
        Block outside = inside.getRelative(BlockFace.EAST);
        for (EquipmentSlot hand : List.of(EquipmentSlot.HAND, EquipmentSlot.OFF_HAND)) {
            check(boneMealUse(visitor, inside, hand) == Event.Result.DENY, "visitor bone meal denied in " + hand);
            check(boneMealUse(owner, inside, hand) != Event.Result.DENY, "owner bone meal allowed in " + hand);
            check(boneMealUse(visitor, outside, hand) != Event.Result.DENY, "unclaimed bone meal allowed in " + hand);
        }

        BlockFertilizeEvent crossing = new BlockFertilizeEvent(outside, visitor, List.of(inside.getState()));
        getServer().getPluginManager().callEvent(crossing);
        check(crossing.isCancelled(), "visitor fertilizer crossing into plot is denied");

        BlockFertilizeEvent allowed = new BlockFertilizeEvent(outside, owner, List.of(inside.getState()));
        getServer().getPluginManager().callEvent(allowed);
        check(!allowed.isCancelled(), "owner fertilizer crossing into plot is allowed");
    }

    private Event.Result boneMealUse(Player player, Block block, EquipmentSlot hand) {
        PlayerInteractEvent event = new PlayerInteractEvent(
            player, Action.RIGHT_CLICK_BLOCK, new ItemStack(Material.BONE_MEAL), block, BlockFace.UP, hand);
        getServer().getPluginManager().callEvent(event);
        return event.useItemInHand();
    }

    private void checkWitherBlockBreak(World world, DatabaseHandler db) {
        Block inside = world.getBlockAt(-1, 64, -1);
        Block outside = inside.getRelative(BlockFace.EAST);
        Wither wither = world.spawn(outside.getLocation().add(0.5, 1, 0.5), Wither.class);
        try {
            check(db.updatePlotFlag(1, "block-transform", false), "allow block transformations for Wither test");
            check(db.updatePlotFlag(1, "explosions", true), "enable explosion protection for Wither test");
            check(entityBlockChangeDenied(wither, inside, Material.AIR), "explosion protection stops direct Wither breaking across plot edge");
            check(!entityBlockChangeDenied(wither, outside, Material.AIR), "Wither can break unclaimed blocks");

            check(db.updatePlotFlag(1, "explosions", false), "allow explosions for Wither test");
            check(!entityBlockChangeDenied(wither, inside, Material.AIR), "Wither can break plot blocks when both flags allow it");
            check(db.updatePlotFlag(1, "block-transform", true), "enable block transformation protection for Wither test");
            check(entityBlockChangeDenied(wither, inside, Material.AIR), "block transformation protection also stops direct Wither breaking");
        } finally {
            wither.remove();
            db.updatePlotFlag(1, "block-transform", true);
            db.updatePlotFlag(1, "explosions", true);
        }
    }

    private boolean entityBlockChangeDenied(Entity entity, Block target, Material replacement) {
        EntityChangeBlockEvent event = new EntityChangeBlockEvent(entity, target, replacement.createBlockData());
        getServer().getPluginManager().callEvent(event);
        return event.isCancelled();
    }

    private ItemFrame placeBlastFrame(World world, int x, EntityType type) {
        Block space = world.getBlockAt(x, 120, -5);
        space.setType(Material.AIR);
        space.getRelative(BlockFace.NORTH).setType(Material.OBSIDIAN);
        ItemFrame frame = (ItemFrame) world.spawnEntity(space.getLocation(), type);
        frame.setFacingDirection(BlockFace.SOUTH, true);
        frame.setItem(new ItemStack(Material.DIAMOND), false);
        return frame;
    }

    private void checkFrameExplosion(World world, EntityType source) {
        ItemFrame regular = placeBlastFrame(world, -1, EntityType.ITEM_FRAME);
        ItemFrame glow = placeBlastFrame(world, -2, EntityType.GLOW_ITEM_FRAME);
        ItemFrame outside = placeBlastFrame(world, 0, EntityType.ITEM_FRAME);
        Location origin = new Location(world, 0.1, 120.5, -3.5);
        Entity mob = world.spawnEntity(origin, source);
        try {
            if (mob instanceof Creeper creeper) {
                creeper.explode();
            } else {
                world.createExplosion(origin, 7F, false, true, mob);
            }
            check(!outside.isValid(), source + " destroys the unclaimed frame");
            for (ItemFrame frame : List.of(regular, glow)) {
                check(frame.isValid() && frame.getItem().getType() == Material.DIAMOND,
                    source + " leaves claimed " + frame.getType() + " and its item intact");
            }
        } finally {
            mob.remove();
            regular.remove();
            glow.remove();
            outside.remove();
        }
    }

    private void checkCreeperCropProtection(World world) {
        Block protectedSoil = world.getBlockAt(-1, 100, -1);
        Block unclaimedSoil = protectedSoil.getRelative(BlockFace.EAST);
        Block protectedCrop = protectedSoil.getRelative(BlockFace.UP);
        Block unclaimedCrop = unclaimedSoil.getRelative(BlockFace.UP);
        for (Block soil : List.of(protectedSoil, unclaimedSoil)) {
            soil.setType(Material.FARMLAND);
            soil.getRelative(BlockFace.UP).setType(Material.CARROTS);
        }

        Creeper creeper = world.spawn(unclaimedCrop.getLocation().add(0.25, 0, 0.5), Creeper.class);
        creeper.explode();

        check(protectedSoil.getType() == Material.FARMLAND, "creeper blast leaves plot farmland intact");
        check(protectedCrop.getType() == Material.CARROTS, "creeper blast leaves plot carrots intact");
        check(unclaimedSoil.getType().isAir() && unclaimedCrop.getType().isAir(),
            "same creeper blast destroys unclaimed farmland and carrots");
    }

    private void checkOtherMobBlockChanges(World world, DatabaseHandler db) {
        Block inside = world.getBlockAt(-1, 100, -1);
        Block outside = inside.getRelative(BlockFace.EAST);
        Location mobLocation = outside.getLocation().add(0.5, 1, 0.5);
        Enderman enderman = world.spawn(mobLocation, Enderman.class);
        Snowman snowman = world.spawn(mobLocation, Snowman.class);
        Zombie zombie = world.spawn(mobLocation, Zombie.class);
        try {
            inside.setType(Material.DIRT);
            check(entityBlockChangeDenied(enderman, inside, Material.AIR), "Enderman cannot pick up a plot block");
            inside.setType(Material.AIR);
            check(entityBlockChangeDenied(enderman, inside, Material.DIRT), "Enderman cannot place a block on a plot");
            check(!entityBlockChangeDenied(enderman, outside, Material.DIRT), "Enderman can place a block outside the plot");
            check(snowFormationDenied(snowman, inside), "Snow Golem cannot form snow on a plot by default");
            check(!snowFormationDenied(snowman, outside), "Snow Golem can form snow outside the plot");

            inside.setType(Material.TURTLE_EGG);
            outside.setType(Material.TURTLE_EGG);
            check(turtleEggTrampleDenied(zombie, inside), "a mob cannot trample turtle eggs inside the plot");
            check(!turtleEggTrampleDenied(zombie, outside), "a mob can trample turtle eggs outside the plot");
            check(db.updatePlotFlag(1, "block-transform", false), "allow block transformations for mob tests");
            check(!turtleEggTrampleDenied(zombie, inside), "turtle egg trampling follows block-transform");
            check(snowFormationDenied(snowman, inside.getRelative(BlockFace.UP)), "iceform-world still blocks Snow Golem snow");
        } finally {
            enderman.remove();
            snowman.remove();
            zombie.remove();
            inside.setType(Material.AIR);
            outside.setType(Material.AIR);
            db.updatePlotFlag(1, "block-transform", true);
        }
    }

    private boolean snowFormationDenied(Snowman snowman, Block target) {
        var newState = target.getState();
        newState.setType(Material.SNOW);
        EntityBlockFormEvent event = new EntityBlockFormEvent(snowman, target, newState);
        getServer().getPluginManager().callEvent(event);
        return event.isCancelled();
    }

    private boolean turtleEggTrampleDenied(Zombie zombie, Block egg) {
        EntityInteractEvent event = new EntityInteractEvent(zombie, egg);
        getServer().getPluginManager().callEvent(event);
        return event.isCancelled();
    }

    private void runChecks() throws Exception {
        PlotsX plugin = (PlotsX) getServer().getPluginManager().getPlugin("PlotsX");
        check(plugin != null && plugin.isEnabled(), "plugin startup and migration");
        PlotsXApi api = getServer().getServicesManager().load(PlotsXApi.class);
        check(api != null && api.getApiVersion() == 2, "PlotsX API service");
        var connect = pl.syntaxdevteam.syntaxdb.Database.Companion.getClass().getMethod("connect",
            pl.syntaxdevteam.syntaxdb.config.DatabaseType.class, kotlin.jvm.functions.Function1.class);
        check(connect.getParameterTypes()[1] == kotlin.jvm.functions.Function1.class,
            "SyntaxDB connect and PlotsX share the same Kotlin Function1 class");
        check(!kotlin.jvm.functions.Function1.class.getProtectionDomain().getCodeSource().getLocation().toString().contains("PlotsX-Paper"),
            "Kotlin runtime is supplied by the library classloader");
        boolean reuse = Boolean.getBoolean("plotsx.acceptance.reuse");
        check(reuse ? api.getPlots().size() == 2 : api.getPlots().isEmpty(), reuse ? "persisted mixed plots survive mode restart" : "disposable empty database");
        UUID owner = reuse ? api.getPlot(1).getOwner() : UUID.randomUUID();
        World world = getServer().getWorlds().getFirst();
        DatabaseHandler db = plugin.getDatabaseHandler();
        // Seed both geometries using the migrated schema, before any actor events.
        if (!reuse) withJdbc(db, c -> {
            c.setAutoCommit(false);
            try (PreparedStatement s = c.prepareStatement("INSERT INTO plots (plot_id,owner_uuid,x,z,y,radius,world,name,creation_time,geometry_type,geometry_revision) VALUES (?,?,?,?,?,?,?,?,?,?,0)")) {
                for (int id = 1; id <= 2; id++) {
                    s.setInt(1,id); s.setString(2,owner.toString()); s.setInt(3,id == 1 ? -1 : 40); s.setInt(4,id == 1 ? -1 : 40);
                    s.setInt(5,64); if(id == 1) s.setNull(6,Types.INTEGER); else s.setInt(6,2);
                    s.setString(7,world.getName()); s.setString(8,"seed"+id); s.setLong(9,0); s.setString(10,id == 1 ? "chunks" : "classic"); s.executeUpdate();
                }
            }
            try (PreparedStatement s = c.prepareStatement("INSERT INTO plot_chunks (plot_id,world_key,chunk_x,chunk_z) VALUES (1,?,?,?)")) {
                for (int[] chunk : new int[][]{{-1,-1},{-2,-1},{-1,-2}}) {
                    s.setString(1,world.getName().toLowerCase(Locale.ROOT));s.setInt(2,chunk[0]);s.setInt(3,chunk[1]);s.executeUpdate();
                }
            }
            c.commit();
        });
        plugin.getProtectionCoordinator().recover(() -> { plugin.getCacheManager().reloadAllCachesSync(); return Unit.INSTANCE; });
        check(api.getPlotAt(world.getName(),-16,-16).getRadius() == null, "chunk runtime has no artificial radius");
        check(api.getPlotAt(world.getName(),-32,-16).getArea() == 768, "negative boundary and exact area");
        check(api.getPlotAt(world.getName(),-32,-32) == null, "concave corner remains unclaimed");
        check(api.getPlotAt(world.getName(),40,40).getRadius() == 2, "classic coexists");
        Player visitor = player(UUID.randomUUID(),world), member = player(owner,world);
        for (int[] point : new int[][]{{-16,-16},{-1,-1},{40,40}}) {
            Block b = world.getBlockAt(point[0],64,point[1]); b.setType(Material.STONE);
            BlockBreakEvent denied = new BlockBreakEvent(b,visitor); getServer().getPluginManager().callEvent(denied);
            check(denied.isCancelled(), "visitor break denied " + Arrays.toString(point));
            BlockBreakEvent allowed = new BlockBreakEvent(b,member); getServer().getPluginManager().callEvent(allowed);
            check(!allowed.isCancelled(), "owner break allowed " + Arrays.toString(point));
            check(api.evaluateFlag(world.getName(),point[0],point[1],"build",visitor.getUniqueId()) == FlagDecision.DENY, "API agrees with event");
        }
        Block outside = world.getBlockAt(-32,64,-32);
        BlockBreakEvent free = new BlockBreakEvent(outside,visitor); getServer().getPluginManager().callEvent(free);
        check(!free.isCancelled(), "unclaimed hole permits breaking");
        checkBoneMeal(world, member, visitor);
        checkWitherBlockBreak(world, db);
        checkOtherMobBlockChanges(world, db);
        checkCreeperCropProtection(world);
        checkFrameExplosion(world, EntityType.CREEPER);
        check(db.updatePlotFlag(1, "decorations", true), "allow decoration changes during Wither blast");
        try {
            checkFrameExplosion(world, EntityType.WITHER);
        } finally {
            db.updatePlotFlag(1, "decorations", false);
        }
        Block source = world.getBlockAt(0,64,-1);
        BlockPistonExtendEvent piston = new BlockPistonExtendEvent(source.getRelative(BlockFace.EAST),List.of(source),BlockFace.WEST);
        getServer().getPluginManager().callEvent(piston);
        check(piston.isCancelled(), "piston crossing exact chunk edge denied");
        boolean denyFlow = !api.getFlags().stream().filter(f -> f.getKey().equals("flow")).findFirst().orElseThrow().getEnabledMeansAllowed();
        check(db.updatePlotFlag(1, "flow", denyFlow), "flow flag stored");
        BlockFromToEvent flow = new BlockFromToEvent(source, BlockFace.WEST);
        getServer().getPluginManager().callEvent(flow);
        check(flow.isCancelled(), "fluid entering chunk denied");
        java.util.concurrent.CountDownLatch publishing = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            var job = executor.submit(() -> plugin.getProtectionCoordinator().mutate(() -> {
                publishing.countDown();
                try { if (!release.await(5, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("timeout"); }
                catch (InterruptedException e) { throw new RuntimeException(e); }
                return Unit.INSTANCE;
            }, () -> Unit.INSTANCE));
            check(publishing.await(5, java.util.concurrent.TimeUnit.SECONDS), "mutation enters publication barrier");
            BlockBreakEvent reserved = new BlockBreakEvent(source, visitor);
            getServer().getPluginManager().callEvent(reserved);
            check(!reserved.isCancelled(), "unclaimed event stays allowed during healthy publication");
            check(api.evaluateFlag(world.getName(),0,-1,"build",owner) == FlagDecision.ALLOW, "API serves previous snapshot during healthy publication");
            release.countDown(); job.get(5, java.util.concurrent.TimeUnit.SECONDS);
        } finally { release.countDown(); executor.shutdownNow(); }
        try {
            plugin.getProtectionCoordinator().mutate(() -> { throw new IllegalStateException("injected publication failure"); }, () -> Unit.INSTANCE);
            throw new AssertionError("publication fault was not propagated");
        } catch (IllegalStateException expected) {
            check(api.evaluateFlag(world.getName(),0,-1,"build",owner) == FlagDecision.DENY, "failed publication closes API protection");
        }
        plugin.getProtectionCoordinator().recover(() -> { plugin.getCacheManager().reloadAllCachesSync(); return Unit.INSTANCE; });
        check(api.evaluateFlag(world.getName(),0,-1,"build",owner) == FlagDecision.ALLOW, "recovery restores protection snapshot");
        DatabaseHandler.ClaimResult result = db.claimPlotAtomically(owner,owner,world.getName(),128,128,64,2,10,10000,"new",32,64);
        check(result instanceof DatabaseHandler.ClaimResult.Success, "configured claim transaction succeeds");
        PlotSnapshot created = api.getPlotAt(world.getName(),128,128);
        check(created != null && created.getGeometryType().equals(plugin.getClaimMode().name().toLowerCase(Locale.ROOT)), "configured strategy and immediate cache publication");
        check(db.deletePlot(created.getId()), "delete configured plot");
        check(api.getPlotAt(world.getName(),128,128) == null, "delete publishes before returning");
        var configFile = plugin.getDataFolder().toPath().resolve("config.yml");
        String originalConfig = Files.readString(configFile);
        try {
            String mode = plugin.getClaimMode().name().toLowerCase(Locale.ROOT);
            Files.writeString(configFile, originalConfig.replace("mode: " + mode, "mode: " + (mode.equals("chunks") ? "classic" : "chunks")));
            boolean rejected = false;
            try { plugin.onReload(); } catch (IllegalArgumentException expected) { rejected = true; }
            check(rejected, "mode change rejected during reload");
        } finally { Files.writeString(configFile, originalConfig); }
        plugin.onReload(failure -> {
            try {
                check(failure == null, "asynchronous reload completes successfully");
                check(api.getPlotAt(world.getName(),-1,-1).getGeometryType().equals("chunks"), "reload preserves chunk protection");
                check(api.getPlotAt(world.getName(),40,40).getGeometryType().equals("classic"), "reload preserves classic protection");
                checks.add("SERVER " + getServer().getVersion());
                checks.add("MODE " + plugin.getClaimMode());
                checkMobProjectiles(world, api);
            } catch (Throwable error) { finish(error); }
            return Unit.INSTANCE;
        });
    }
}
