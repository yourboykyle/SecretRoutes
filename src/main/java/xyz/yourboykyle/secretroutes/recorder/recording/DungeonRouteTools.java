package xyz.yourboykyle.secretroutes.recorder.recording;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import xyz.yourboykyle.secretroutes.recorder.data.RecordingUtil;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.SecretType;
import xyz.yourboykyle.secretroutes.recorder.relpay.ReplayController;
import xyz.yourboykyle.secretroutes.recorder.relpay.ReplayManager;
import xyz.yourboykyle.secretroutes.recorder.ui.RecordingScreen;
import xyz.yourboykyle.secretroutes.recorder.world.EtherwarpCalc;
import xyz.yourboykyle.secretroutes.recorder.world.RecorderSecrets;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class DungeonRouteTools {
    private static final double ETHERWARP_RANGE = 61.0, AOTV_RANGE = 12.0;

    private static final double BONZO_SPEED = 0.75, BONZO_H = 1.425, BONZO_V = 0.725, BONZO_AFFECT = 5.5;

    private static final int BONZO_MAX_TICKS = 40;

    private static final long BONZO_COOLDOWN_MS = 200L;

    private static final int SUPERBOOM_MAX_BLOCKS = 64, SUPERBOOM_MAX_RADIUS = 8;

    private static final Map<BlockPos, Map<BlockPos, BlockState>> SUPERBOOM_MEMORY = new HashMap<>();

    private static final Map<BlockPos, Display.BlockDisplay> TNT_DISPLAYS = new HashMap<>();

    private static final Map<UUID, Long> BONZO_COOLDOWNS = new HashMap<>();

    private static final List<BonzoBalloon> ACTIVE_BALLOONS = new ArrayList<>();

    private DungeonRouteTools() {
    }

    public static void init() {
        ServerTickEvents.END_SERVER_TICK.register(_ -> tickBalloons());

        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (hand != InteractionHand.MAIN_HAND || !(player instanceof ServerPlayer sp))
                return InteractionResult.PASS;

            Optional<Tool> held = Tool.fromStack(sp.getItemInHand(hand));

            if (held.isEmpty() || held.get() == Tool.STONK) {
                if (tryRevertSuperboom(sp, sp.level())) return InteractionResult.FAIL;
                if (RecorderSecrets.tryInteract(sp)) return InteractionResult.FAIL;
            }
            if (held.isPresent()) return onItemUse(sp, hand, held.get());
            return InteractionResult.PASS;
        });

        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (hand != InteractionHand.MAIN_HAND || !(player instanceof ServerPlayer sp))
                return InteractionResult.PASS;

            Optional<Tool> held = Tool.fromStack(sp.getItemInHand(hand));

            boolean isPlacementTool = held.filter(t ->
                    t == Tool.SUPERBOOM || t == Tool.PLANK || t == Tool.AOTV).isPresent();

            if (!isPlacementTool) {
                if (tryRevertSuperboom(sp, sp.level())) return InteractionResult.FAIL;
                if (RecorderSecrets.tryInteract(sp)) return InteractionResult.FAIL;

                BlockState clicked = level.getBlockState(hit.getBlockPos());

                if (clicked.is(Blocks.CHEST) || clicked.is(Blocks.TRAPPED_CHEST) || clicked.is(Blocks.LEVER)) {
                    if (RouteRecorder.active()) {
                        RouteRecorder.recordSecret(sp, SecretType.INTERACT, hit.getBlockPos());
                    }
                    return InteractionResult.PASS;
                }
            }

            if (held.isPresent()) return onBlockUse(sp, hand, hit, held.get());

            return InteractionResult.PASS;
        });

        AttackBlockCallback.EVENT.register((player, _, _, pos, _) -> {
            if (!(player instanceof ServerPlayer sp)) return InteractionResult.PASS;

            Optional<Tool> held = heldTool(sp);
            boolean isStonk = held.filter(t -> t == Tool.STONK).isPresent();

            if (!isStonk && !sp.isCreative()) return InteractionResult.PASS;
            if (isStonk) refillTool(sp, InteractionHand.MAIN_HAND, Tool.STONK);

            ServerLevel sl = sp.level();
            BlockPos imm = pos.immutable();
            BlockState st = sl.getBlockState(imm);

            if (st.isAir() || st.is(Blocks.BEDROCK)) return InteractionResult.SUCCESS;
            if (st.is(Blocks.TNT)) restoreSuperboom(sl, imm);

            RouteRecorder.trackBlockChange(sl, imm, Blocks.AIR.defaultBlockState());
            if (isStonk) RouteRecorder.recordMine(imm);
            return InteractionResult.SUCCESS;
        });

        PlayerBlockBreakEvents.AFTER.register((world, _, pos, state, _) -> {
            if (world instanceof ServerLevel sl && (state.is(Blocks.TNT) || SUPERBOOM_MEMORY.containsKey(pos.immutable()))) {
                restoreSuperboom(sl, pos.immutable());
            }
        });
    }

    public static Optional<Tool> heldTool(ServerPlayer p) {
        return p == null
                ? Optional.empty()
                : Tool.fromStack(p.getMainHandItem());
    }

    public static void clearMemory() {
        SUPERBOOM_MEMORY.clear();
        for (Display.BlockDisplay d : TNT_DISPLAYS.values()) {
            if (!d.isRemoved()) d.remove(Entity.RemovalReason.DISCARDED);
        }
        TNT_DISPLAYS.clear();
        for (BonzoBalloon b : ACTIVE_BALLOONS) {
            if (!b.entity.isRemoved()) b.entity.remove(Entity.RemovalReason.DISCARDED);
        }
        ACTIVE_BALLOONS.clear();
    }

    private static boolean tryRevertSuperboom(ServerPlayer player, ServerLevel level) {
        if (TNT_DISPLAYS.isEmpty()) return false;
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();

        BlockPos best = null;
        double bestDist = 5.0;
        for (BlockPos pos : TNT_DISPLAYS.keySet()) {
            Vec3 center = Vec3.atCenterOf(pos);
            double dist = eye.distanceTo(center);
            if (dist > 5.0) continue;
            if (look.dot(center.subtract(eye).normalize()) < 0.85) continue;
            if (dist < bestDist) {
                bestDist = dist;
                best = pos;
            }
        }
        if (best == null) return false;

        Display.BlockDisplay display = TNT_DISPLAYS.remove(best);
        if (display != null && !display.isRemoved()) {
            display.remove(Entity.RemovalReason.DISCARDED);
        }
        restoreSuperboom(level, best);
        RecordingUtil.warn(player, "superboom reverted");
        return true;
    }

    public static void giveRecordingInventory(ServerPlayer p) {
        giveHotbar(p, Arrays.stream(Tool.values()).filter(t -> t.recordingBar).toList());
        p.getAbilities().mayfly = true;
        p.onUpdateAbilities();
        p.inventoryMenu.sendAllDataToRemote();
    }

    public static void giveReplayInventory(ServerPlayer p) {
        giveHotbar(p, Arrays.stream(Tool.values()).filter(t -> t.replayBar).toList());
        p.inventoryMenu.sendAllDataToRemote();
    }

    private static void giveHotbar(ServerPlayer p, List<Tool> tools) {
        for (int i = 0; i < 9; i++) {
            p.getInventory().setItem(i, i < tools.size() ? tools.get(i).createStack() : ItemStack.EMPTY);
        }
    }

    private static void refillTool(ServerPlayer sp, InteractionHand hand, Tool tool) {
        ItemStack fresh = tool.createStack();
        sp.setItemInHand(hand, fresh);
        sp.getCooldowns().removeCooldown(sp.getCooldowns().getCooldownGroup(fresh));
        sp.inventoryMenu.sendAllDataToRemote();

        MinecraftServer server = sp.level().getServer();
        server.execute(() -> {
            if (!sp.isRemoved()) {
                ItemStack deferred = tool.createStack();
                sp.setItemInHand(hand, deferred);
                sp.getCooldowns().removeCooldown(sp.getCooldowns().getCooldownGroup(deferred));
                sp.inventoryMenu.sendAllDataToRemote();
            }
        });
    }

    private static InteractionResult onItemUse(ServerPlayer sp, InteractionHand hand, Tool tool) {
        return switch (tool) {
            case PEARL -> {
                throwPearl(sp.level(), sp, Tool.PEARL.createStack());
                RouteRecorder.recordPearl(sp, sp.getEyePosition(), sp.getXRot(), sp.getYRot());
                refillTool(sp, hand, Tool.PEARL);
                yield InteractionResult.FAIL;
            }
            case AOTV -> {
                useAotv(sp, hand);
                yield InteractionResult.FAIL;
            }
            case BONZO -> {
                bonzo(sp);
                refillTool(sp, hand, Tool.BONZO);
                yield InteractionResult.FAIL;
            }
            case STEP_BACK -> {
                RouteRecorder.prevStep(sp);
                refillTool(sp, hand, Tool.STEP_BACK);
                yield InteractionResult.FAIL;
            }
            case STEP_FWD -> {
                RouteRecorder.nextStep(sp);
                refillTool(sp, hand, Tool.STEP_FWD);
                yield InteractionResult.FAIL;
            }
            case STOP_REC -> {
                RouteRecorder.stop(sp);
                yield InteractionResult.FAIL;
            }
            case PAUSE_REC -> {
                RouteRecorder.togglePause(sp);
                refillTool(sp, hand, Tool.PAUSE_REC);
                yield InteractionResult.FAIL;
            }
            case RP_SLOWER -> {
                adjustSpeed(sp, -0.25f, ChatFormatting.RED);
                yield InteractionResult.FAIL;
            }
            case RP_FASTER -> {
                adjustSpeed(sp, 0.25f, ChatFormatting.GREEN);
                yield InteractionResult.FAIL;
            }
            case RP_PAUSE -> {
                toggleReplayPause(sp);
                yield InteractionResult.FAIL;
            }
            case RP_TELEPORT -> {
                teleportToReplay(sp);
                yield InteractionResult.FAIL;
            }
            case RP_STOP -> {
                ReplayManager.stopAll();
                giveRecordingInventory(sp);
                RecordingUtil.info(sp, "replay stopped");
                yield InteractionResult.FAIL;
            }
            case RP_GUI -> {
                Minecraft mc = Minecraft.getInstance();
                mc.execute(() -> mc.gui.setScreen(new RecordingScreen(mc.gui.screen())));
                yield InteractionResult.FAIL;
            }
            case RP_REC_ITEMS -> {
                giveRecordingInventory(sp);
                RecordingUtil.ok(sp, "recording items");
                yield InteractionResult.FAIL;
            }
            case STONK, SUPERBOOM, PLANK -> InteractionResult.PASS;
        };
    }

    private static InteractionResult onBlockUse(ServerPlayer sp, InteractionHand hand, BlockHitResult hit, Tool tool) {
        return switch (tool) {
            case AOTV -> {
                useAotv(sp, hand);
                yield InteractionResult.FAIL;
            }
            case SUPERBOOM -> {
                superboom(sp.level(), hit);
                refillTool(sp, hand, Tool.SUPERBOOM);
                yield InteractionResult.FAIL;
            }
            case PLANK -> {
                BlockPos pos = hit.getBlockPos().relative(hit.getDirection()).immutable();
                ServerLevel sl = sp.level();
                if (sl.isEmptyBlock(pos)) {
                    RouteRecorder.trackBlockChange(sl, pos, Blocks.OAK_PLANKS.defaultBlockState());
                    RouteRecorder.recordPlace(pos);
                }
                refillTool(sp, hand, Tool.PLANK);
                yield InteractionResult.FAIL;
            }
            default -> InteractionResult.PASS;
        };
    }

    private static void useAotv(ServerPlayer sp, InteractionHand hand) {
        ServerLevel sl = sp.level();
        if (sp.isShiftKeyDown()) etherwarp(sp, sl);
        else teleportForward(sp, sl, AOTV_RANGE);
        refillTool(sp, hand, Tool.AOTV);
    }

    private static void adjustSpeed(ServerPlayer sp, float delta, ChatFormatting color) {
        var active = ReplayManager.active();
        active.forEach(r -> r.setSpeed(r.speed() + delta));
        float cur = active.isEmpty() ? 1.0f : active.getFirst().speed();
        RecordingUtil.send(sp, "speed x" + cur, color);
    }

    private static void toggleReplayPause(ServerPlayer sp) {
        var active = ReplayManager.active();
        if (active.isEmpty()) return;
        if (active.stream().anyMatch(ReplayController::paused)) {
            active.forEach(ReplayController::resume);
            RecordingUtil.ok(sp, "resumed");
        } else {
            active.forEach(ReplayController::pause);
            RecordingUtil.warn(sp, "paused");
        }
    }

    private static void teleportToReplay(ServerPlayer sp) {
        var active = ReplayManager.active();
        if (active.isEmpty()) return;
        var e = active.getFirst().player();
        sp.teleportTo(sp.level(),
                e.getX(), e.getY(), e.getZ(),
                Set.of(), sp.getYRot(), sp.getXRot(),
                false);
        RecordingUtil.accent(sp, "teleported");
    }

    public static void applySuperboomClear(ServerLevel level, BlockPos placed, Consumer<BlockPos> onClearBlock) {
        applySuperboomClear(level, placed, null, onClearBlock);
    }

    public static void applySuperboomClear(
            ServerLevel level, BlockPos placed, Direction clickedFace, Consumer<BlockPos> onClearBlock
    ) {
        if (!level.isEmptyBlock(placed) && !level.getBlockState(placed).is(Blocks.TNT)) return;
        if (tryClearWeakWall(level, placed, clickedFace, onClearBlock)) return;
        tryClearCrypt(level, placed, clickedFace, onClearBlock);
    }

    private static boolean tryClearWeakWall(
            ServerLevel level, BlockPos placed, Direction clickedFace, Consumer<BlockPos> onClearBlock
    ) {
        BlockPos seed = null;
        Direction.Axis normalAxis = null;

        if (clickedFace != null) {
            BlockPos clicked = placed.relative(clickedFace.getOpposite());
            if (isWeakWallBlock(level, clicked)) {
                seed = clicked.immutable();
                normalAxis = clickedFace.getAxis();
            }
        }
        if (seed == null) {
            for (Direction dir : Direction.values()) {
                BlockPos adj = placed.relative(dir);
                if (isWeakWallBlock(level, adj)) {
                    seed = adj.immutable();
                    normalAxis = dir.getAxis();
                    break;
                }
            }
        }
        if (seed == null) return false;

        int[][] planeOffsets = planeOffsetsFor(normalAxis);
        int[] normalStep = switch (normalAxis) {
            case X -> new int[]{1, 0, 0};
            case Y -> new int[]{0, 1, 0};
            case Z -> new int[]{0, 0, 1};
        };
        int seedNormal = axisCoord(seed, normalAxis);
        Set<BlockPos> visited = new HashSet<>();
        Deque<BlockPos> queue = new ArrayDeque<>();
        queue.add(seed);

        int remaining = SUPERBOOM_MAX_BLOCKS;
        while (!queue.isEmpty() && remaining > 0) {
            BlockPos cur = queue.poll();
            if (!visited.add(cur)) continue;
            if (cur.distManhattan(seed) > SUPERBOOM_MAX_RADIUS * 2) continue;
            if (Math.abs(axisCoord(cur, normalAxis) - seedNormal) > 1) continue;
            if (!isWeakWallBlock(level, cur)) continue;

            onClearBlock.accept(cur);
            remaining--;

            for (int[] o : planeOffsets) {
                BlockPos next = cur.offset(o[0], o[1], o[2]).immutable();
                if (!visited.contains(next) && isWeakWallBlock(level, next)) queue.add(next);
            }
            for (int sign : new int[]{-1, 1}) {
                BlockPos next = cur.offset(
                        normalStep[0] * sign,
                        normalStep[1] * sign,
                        normalStep[2] * sign)
                        .immutable();
                if (!visited.contains(next) && Math.abs(axisCoord(next, normalAxis) - seedNormal) <= 1
                        && isWeakWallBlock(level, next)) {
                    queue.add(next);
                }
            }
        }
        return true;
    }

    private static int axisCoord(BlockPos pos, Direction.Axis axis) {
        return switch (axis) {
            case X -> pos.getX();
            case Y -> pos.getY();
            case Z -> pos.getZ();
        };
    }

    private static boolean tryClearCrypt(
            ServerLevel level, BlockPos placed, Direction clickedFace, Consumer<BlockPos> onClearBlock
    ) {
        BlockPos seed = null;
        if (clickedFace != null) {
            BlockPos clicked = placed.relative(clickedFace.getOpposite());
            if (isCryptShell(level.getBlockState(clicked))) seed = clicked.immutable();
        }
        if (seed == null) {
            for (Direction dir : Direction.values()) {
                BlockPos adj = placed.relative(dir);
                if (isCryptShell(level.getBlockState(adj))) {
                    seed = adj.immutable();
                    break;
                }
            }
        }
        if (seed == null) return false;

        Set<BlockPos> shell = new LinkedHashSet<>();
        Deque<BlockPos> queue = new ArrayDeque<>();
        queue.add(seed);

        int minX = seed.getX(), maxX = seed.getX();
        int minY = seed.getY(), maxY = seed.getY();
        int minZ = seed.getZ(), maxZ = seed.getZ();

        while (!queue.isEmpty() && shell.size() < 45) {
            BlockPos cur = queue.poll();
            if (shell.contains(cur) || !isCryptShell(level.getBlockState(cur))) continue;

            int nMinX = Math.min(minX, cur.getX()), nMaxX = Math.max(maxX, cur.getX());
            int nMinY = Math.min(minY, cur.getY()), nMaxY = Math.max(maxY, cur.getY());
            int nMinZ = Math.min(minZ, cur.getZ()), nMaxZ = Math.max(maxZ, cur.getZ());
            if (nMaxX - nMinX >= 5 || nMaxZ - nMinZ >= 5 || nMaxY - nMinY >= 3) continue;

            shell.add(cur);
            minX = nMinX;
            maxX = nMaxX;
            minY = nMinY;
            maxY = nMaxY;
            minZ = nMinZ;
            maxZ = nMaxZ;

            for (Direction dir : Direction.values()) {
                BlockPos next = cur.relative(dir).immutable();
                if (!shell.contains(next) && isCryptShell(level.getBlockState(next))) queue.add(next);
            }
        }

        if (shell.isEmpty()) return false;

        Set<BlockPos> toClear = new LinkedHashSet<>(shell);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int y = minY; y <= maxY; y++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int x = minX; x <= maxX; x++) {
                    cursor.set(x, y, z);
                    if (!toClear.contains(cursor) && isCryptCore(level.getBlockState(cursor))) {
                        toClear.add(cursor.immutable());
                    }
                }
            }
        }

        toClear.forEach(onClearBlock);
        return true;
    }

    private static boolean isCryptShell(BlockState state) {
        return state.is(Blocks.SMOOTH_STONE_SLAB) || state.is(Blocks.STONE_BRICK_STAIRS);
    }

    private static boolean isCryptCore(BlockState state) {
        return state.is(Blocks.STONE_BRICKS)
                || state.is(Blocks.MOSSY_STONE_BRICKS)
                || state.is(Blocks.CRACKED_STONE_BRICKS)
                || state.is(Blocks.STONE)
                || state.is(Blocks.POLISHED_ANDESITE)
                || state.is(Blocks.IRON_BLOCK);
    }

    private static int[][] planeOffsetsFor(Direction.Axis normalAxis) {
        return switch (normalAxis) {
            case Y -> new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}};
            case Z -> new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}};
            case X -> new int[][]{{0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}};
        };
    }

    private static boolean isWeakWallBlock(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).is(Blocks.CRACKED_STONE_BRICKS);
    }

    private static boolean isSolid(ServerLevel l, BlockPos p) {
        return !l.getBlockState(p).getCollisionShape(l, p).isEmpty();
    }

    private static void teleportForward(ServerPlayer p, ServerLevel level, double maxDist) {
        Vec3 eye = p.getEyePosition(), dir = p.getLookAngle().normalize();
        Vec3 safe = null;
        for (double d = 0.5; d <= maxDist; d += 0.25) {
            Vec3 cand = eye.add(dir.scale(d));
            BlockPos feet = BlockPos.containing(cand.x, cand.y - 1.0, cand.z);
            if (isSolid(level, feet) || isSolid(level, feet.above())) break;
            safe = new Vec3(cand.x, feet.getY(), cand.z);
        }
        if (safe != null) {
            p.teleportTo(level,
                    safe.x, safe.y, safe.z,
                    Set.of(), p.getYRot(), p.getXRot(),
                    false);
            RouteRecorder.recordEtherwarp(BlockPos.containing(safe).below());
        }
    }

    public static void throwPearl(ServerLevel level, ServerPlayer thrower, ItemStack stack) {
        ItemStack copy = stack.copy();
        copy.setCount(1);
        ThrownEnderpearl pearl = new ThrownEnderpearl(level, thrower, copy);
        pearl.setPos(thrower.getX(), thrower.getEyeY() - 0.1, thrower.getZ());
        Projectile.spawnProjectileFromRotation(
                (_, _, _)
                        -> pearl, level, copy, thrower,
                0.0f, 1.5f, 1.0f
        );
    }

    public static void spawnPearlAt(ServerLevel level, ServerPlayer owner, Vec3 pos, float yaw, float pitch) {
        ThrownEnderpearl pearl = new ThrownEnderpearl(level, owner, new ItemStack(Items.ENDER_PEARL));
        pearl.setPos(pos.x, pos.y, pos.z);
        pearl.shootFromRotation(
                owner,
                pitch, yaw,
                0.0f, 1.5f, 1.0f
        );
        level.addFreshEntity(pearl);
    }

    private static void restoreSuperboom(ServerLevel level, BlockPos tntPos) {
        Map<BlockPos, BlockState> restored = SUPERBOOM_MEMORY.remove(tntPos);
        if (restored != null) restored
                .forEach((p, s)
                        -> RouteRecorder.trackBlockChange(level, p, s)
                );
    }

    private static void etherwarp(ServerPlayer p, ServerLevel level) {
        EtherwarpCalc.EtherPos hit = EtherwarpCalc.getEtherPos(level, p, ETHERWARP_RANGE);
        if (!hit.succeeded()) return;
        BlockPos target = hit.pos(), feet = target.above(), head = target.above(2);
        if (isSolid(level, feet) || isSolid(level, head)) return;
        p.teleportTo(level,
                feet.getX() + 0.5, feet.getY(),
                feet.getZ() + 0.5, Set.of(),
                p.getYRot(), p.getXRot(),
                false);
        RouteRecorder.recordEtherwarp(target);
    }

    private static void superboom(ServerLevel level, BlockHitResult hit) {
        BlockPos placed = hit.getBlockPos()
                .relative(hit.getDirection())
                .immutable();

        if (!level.isEmptyBlock(placed)) return;

        Map<BlockPos, BlockState> broken = new HashMap<>();

        applySuperboomClear(level, placed, hit.getDirection(), cur -> {
            broken.put(cur, level.getBlockState(cur));
            RouteRecorder.trackBlockChange(level, cur, Blocks.AIR.defaultBlockState());
        });

        if (broken.isEmpty()) return;

        spawnTntDisplay(level, placed);
        SUPERBOOM_MEMORY.put(placed, broken);
        RouteRecorder.recordTnt(placed);
    }

    public static void spawnTntDisplay(ServerLevel level, BlockPos pos) {
        Display.BlockDisplay display = new Display.BlockDisplay(EntityTypes.BLOCK_DISPLAY, level);
        display.setBlockState(Blocks.TNT.defaultBlockState());
        display.setPos(pos.getX(), pos.getY(), pos.getZ());
        level.addFreshEntity(display);
        TNT_DISPLAYS.put(pos.immutable(), display);
    }

    private static void bonzo(ServerPlayer p) {
        long now = System.currentTimeMillis();
        if (now - BONZO_COOLDOWNS.getOrDefault(p.getUUID(), 0L) < BONZO_COOLDOWN_MS) return;
        BONZO_COOLDOWNS.put(p.getUUID(), now);

        ServerLevel level = p.level();
        Vec3 start = p.getEyePosition();
        Vec3 dir = p.getLookAngle().normalize();

        ItemEntity balloon = new ItemEntity(level,
                start.x, start.y, start.z,
                new ItemStack(Items.DYE.red())
        );
        balloon.setNoGravity(true);
        balloon.setNeverPickUp();
        balloon.setDeltaMovement(Vec3.ZERO);
        level.addFreshEntity(balloon);

        ACTIVE_BALLOONS.add(new BonzoBalloon(p, level, balloon, start, dir));
    }

    private static void tickBalloons() {
        if (ACTIVE_BALLOONS.isEmpty()) return;
        for (int i = ACTIVE_BALLOONS.size() - 1; i >= 0; i--) {
            BonzoBalloon b = ACTIVE_BALLOONS.get(i);
            if (b.entity.isRemoved() || b.player.isRemoved()) {
                ACTIVE_BALLOONS.remove(i);
                continue;
            }
            b.ticksAlive++;
            Vec3 nextPos = b.pos.add(b.direction.scale(BONZO_SPEED));
            BlockHitResult hit = b.level.clip(new ClipContext(
                    b.pos, nextPos,
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, b.player)
            );

            if (hit.getType() != HitResult.Type.MISS || b.ticksAlive > BONZO_MAX_TICKS) {
                b.entity.remove(Entity.RemovalReason.DISCARDED);
                ACTIVE_BALLOONS.remove(i);

                Vec3 hitPoint;
                if (hit.getType() != HitResult.Type.MISS) {
                    RouteRecorder.recordBonzo(Vec3.atLowerCornerOf(hit.getBlockPos()));
                    var face = hit.getDirection();
                    hitPoint = Vec3.atCenterOf(hit.getBlockPos()).add(
                            face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
                } else {
                    hitPoint = nextPos;
                }

                Vec3 playerPos = b.player.position();
                if (playerPos.distanceTo(hitPoint) <= BONZO_AFFECT) {
                    Vec3 pushDir = new Vec3(playerPos.x - hitPoint.x, 0, playerPos.z - hitPoint.z);
                    if (pushDir.lengthSqr() < 0.01) pushDir = new Vec3(-b.direction.x, 0, -b.direction.z);
                    if (pushDir.lengthSqr() < 0.01) pushDir = new Vec3(0, 0, 1);
                    b.player.setDeltaMovement(pushDir
                            .normalize()
                            .scale(BONZO_H)
                            .add(0, BONZO_V, 0));
                    b.player.connection.send(new ClientboundSetEntityMotionPacket(b.player));
                }
            } else {
                b.pos = nextPos;
                b.entity.setPos(nextPos.x, nextPos.y, nextPos.z);
            }
        }
    }

    public enum Tool {
        AOTV("aotv", Items.DIAMOND_SHOVEL, "Aspect of the Void", ChatFormatting.LIGHT_PURPLE, true, false),
        STONK("stonk", Items.DIAMOND_PICKAXE, "Dungeonbreaker", ChatFormatting.GOLD, true, false),
        SUPERBOOM("superboom", Items.TNT, "Superboom TNT", ChatFormatting.RED, true, false),
        PEARL("pearl", Items.ENDER_PEARL, "Ender Pearl", ChatFormatting.GREEN, true, false),
        BONZO("bonzo", Items.BLAZE_ROD, "Bonzo's Staff", ChatFormatting.RED, true, false),
        PLANK("plank", Items.OAK_PLANKS, "Plank", ChatFormatting.GOLD, true, false),
        STEP_BACK("step_back", Items.DYE.red(), "Prev Step", ChatFormatting.RED, true, false),
        STEP_FWD("step_fwd", Items.DYE.lime(), "Next Step", ChatFormatting.GREEN, true, false),
        PAUSE_REC("pause_rec", Items.DYE.yellow(), "Pause / Resume", ChatFormatting.YELLOW, true, false),
        STOP_REC("stop_rec", Items.BARRIER, "Stop Recording", ChatFormatting.DARK_RED, false, false),
        RP_SLOWER("rp_slower", Items.DYE.red(), "Slow Down", ChatFormatting.RED, false, true),
        RP_PAUSE("rp_pause", Items.DYE.yellow(), "Pause / Resume", ChatFormatting.YELLOW, false, true),
        RP_FASTER("rp_faster", Items.DYE.lime(), "Speed Up", ChatFormatting.GREEN, false, true),
        RP_TELEPORT("rp_teleport", Items.ENDER_EYE, "Teleport to Replay", ChatFormatting.AQUA, false, true),
        RP_STOP("rp_stop", Items.BARRIER, "Stop Replay", ChatFormatting.DARK_RED, false, true),
        RP_GUI("rp_gui", Items.COMPASS, "SRM Route Recorder", ChatFormatting.GOLD, false, true),
        RP_REC_ITEMS("rp_rec_items", Items.DIAMOND_PICKAXE, "Recording Items", ChatFormatting.GREEN, false, true);

        private static final String KEY = "dungeonroute_item";
        private static final Map<String, Tool> BY_ID = Arrays.stream(values())
                .collect(Collectors.toUnmodifiableMap(Tool::id, Function.identity()));

        private final String id;
        private final Item item;
        private final String name;
        private final ChatFormatting color;
        private final boolean recordingBar;
        private final boolean replayBar;

        Tool(String id, Item item, String name, ChatFormatting color, boolean recordingBar, boolean replayBar) {
            this.id = id;
            this.item = item;
            this.name = name;
            this.color = color;
            this.recordingBar = recordingBar;
            this.replayBar = replayBar;
        }

        public static Optional<Tool> fromId(String id) {
            return id == null || id.isEmpty() ? Optional.empty() : Optional.ofNullable(BY_ID.get(id));
        }

        public static Optional<Tool> fromStack(ItemStack s) {
            if (s == null || s.isEmpty()) return Optional.empty();
            CustomData cd = s.get(DataComponents.CUSTOM_DATA);
            return cd == null ? Optional.empty() : fromId(cd.copyTag().getStringOr(KEY, ""));
        }

        public String id() {
            return id;
        }

        public ItemStack createStack() {
            ItemStack s = new ItemStack(item);
            s.set(DataComponents.CUSTOM_NAME,
                    Component.literal(name).withStyle(st
                            -> st.withColor(color).withItalic(false)));

            CompoundTag tag = new CompoundTag();
            tag.putString(KEY, id);
            s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            return s;
        }
    }

    private static final class BonzoBalloon {
        final ServerPlayer player;
        final ServerLevel level;
        final ItemEntity entity;
        final Vec3 direction;
        Vec3 pos;
        int ticksAlive;

        BonzoBalloon(ServerPlayer player, ServerLevel level, ItemEntity entity, Vec3 start, Vec3 direction) {
            this.player = player;
            this.level = level;
            this.entity = entity;
            this.pos = start;
            this.direction = direction;
        }
    }
}
