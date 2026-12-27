package xyz.yourboykyle.secretroutes.recorder.relpay;

import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.util.Pair;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import xyz.yourboykyle.secretroutes.dungeons.detection.Rotations;
import xyz.yourboykyle.secretroutes.recorder.data.RecordingUtil;
import xyz.yourboykyle.secretroutes.recorder.data.RoomRoutes;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.EventType;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.Frame;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.Recording;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.RouteEvent;
import xyz.yourboykyle.secretroutes.recorder.recording.DungeonRouteTools;

import java.lang.reflect.Field;
import java.util.*;
import java.util.function.Consumer;

public final class ReplayController {

    public enum Mode {
        MAIN("Mode: Main"),
        GHOST_ROUTE("Mode: Ghost Route"),
        GHOST("Mode: Ghost Step");

        public final String label;

        Mode(String label) {
            this.label = label;
        }

        public boolean isGhost() {
            return this != MAIN;
        }

        public Mode toggle() {
            return switch (this) {
                case MAIN -> GHOST_ROUTE;
                case GHOST_ROUTE -> GHOST;
                case GHOST -> MAIN;
            };
        }
    }

    private final ServerPlayer requester;
    private final FakePlayer fake;
    private final Mode mode;
    private final List<Recording> sequence;
    private final Vec3 anchor;
    private final Rotations rotation;
    private final ServerLevel level;
    private final Consumer<ReplayController> onFinished;
    private final Map<BlockPos, BlockState> modifiedBlocks = new LinkedHashMap<>();
    private final Map<BlockPos, ScheduledRestore> scheduledRestores = new LinkedHashMap<>();
    private List<Frame> frames;
    private List<RouteEvent> events;
    private int seqIndex;
    private int cursor;
    private int simTick;
    private int totalSimTick;
    private boolean paused;
    private float speed = 1.0f;
    private float tickAccumulator;

    public ReplayController(
            ServerPlayer requester, Recording rec, Vec3 anchor, Rotations rotation,
            Mode mode, Consumer<ReplayController> onFinished
    ) {
        this(requester, List.of(Objects.requireNonNull(rec, "rec")), anchor, rotation, mode, onFinished);
    }

    public ReplayController(
            ServerPlayer requester, List<Recording> recordings, Vec3 anchor, Rotations rotation,
            Mode mode, Consumer<ReplayController> onFinished
    ) {
        this.requester = Objects.requireNonNull(requester, "requester");
        this.mode = mode == null ? Mode.MAIN : mode;
        this.level = requester.level() instanceof ServerLevel sl
                ? sl
                : requester.level().getServer().overworld();

        this.sequence = Objects.requireNonNull(recordings, "recordings").stream()
                .filter(Objects::nonNull)
                .toList();
        if (this.sequence.isEmpty()) throw new IllegalArgumentException("recordings must not be empty");

        Recording first = this.sequence.getFirst();
        this.frames = first.frames();
        this.events = first.events();
        this.anchor = Objects.requireNonNull(anchor, "anchor");
        this.rotation = rotation == null ? Rotations.NONE : rotation;
        this.onFinished = onFinished;

        String rawName = requester.getGameProfile().name();
        String safeBase = rawName.length() > 8 ? rawName.substring(0, 8) : rawName;
        GameProfile profile = new GameProfile(
                UUID.randomUUID(),
                safeBase + (this.mode.isGhost() ? "_Ghost" : "_Replay")
        );

        this.fake = new FakePlayer(level.getServer(), level, profile);
        this.fake.setNoGravity(true);
        this.fake.setPermanentlyInvulnerable(true);
        this.fake.setInvisible(this.mode.isGhost());
        this.fake.setGlowingTag(!this.mode.isGhost());
        updateCustomName(first);
        this.fake.setCustomNameVisible(true);

        Frame firstFrame = frames.isEmpty() ? Frame.DEFAULT_START : frames.getFirst();
        Vec3 startWorld = RoomRoutes.toWorld(
                this.anchor, this.rotation,
                firstFrame.x(), firstFrame.y(), firstFrame.z()
        );
        this.fake.setPos(startWorld.x, startWorld.y, startWorld.z);

        level.getChunk(
                (int) Math.floor(startWorld.x) >> 4,
                (int) Math.floor(startWorld.z) >> 4
        );

        level.addFreshEntity(fake);
        broadcastInfo(true);
        sendSpawnAndSync(firstFrame, startWorld);
        events.stream()
                .filter(ev -> ev.tick() == 0 && ev.type() == EventType.HELD)
                .forEach(this::executeEvent);
    }

    public FakePlayer player() {
        return fake;
    }

    public Mode mode() {
        return mode;
    }

    public int currentStepNumber() {
        return sequence.get(Math.min(seqIndex, sequence.size() - 1)).step();
    }

    public int sequenceIndex() {
        return seqIndex;
    }

    public int sequenceSize() {
        return sequence.size();
    }

    public void pause() {
        paused = true;
    }

    public void resume() {
        paused = false;
    }

    public boolean paused() {
        return paused;
    }

    public void setSpeed(float s) {
        speed = Math.clamp(s, 0.1f, 5.0f);
    }

    public float speed() {
        return speed;
    }

    public void stop() {
        finish();
    }

    public void tick() {
        if (fake.isRemoved() || paused) return;
        tickAccumulator += speed;
        while (tickAccumulator >= 1.0f) {
            tickAccumulator -= 1.0f;
            while (cursor >= frames.size()) {
                if (!advanceRecording()) {
                    finish();
                    return;
                }
            }
            int currentTick = simTick++;
            totalSimTick++;
            tickScheduledRestores();
            applyFrame(frames.get(cursor++));
            runEventsAtTick(currentTick);
        }
    }

    private boolean advanceRecording() {
        if (seqIndex + 1 >= sequence.size()) return false;
        Recording next = sequence.get(++seqIndex);
        frames = next.frames();
        events = next.events();
        cursor = 0;
        simTick = 0;
        updateCustomName(next);
        return true;
    }

    private void updateCustomName(Recording rec) {
        String stepTag = sequence.size() > 1 ? " S" + rec.step() : "";
        fake.setCustomName(mode.isGhost()
                ? RecordingUtil.text("[Ghost" + stepTag + "] #" + rec.id(), ChatFormatting.GRAY)
                : RecordingUtil.text("Replay" + stepTag + " #" + rec.id(), ChatFormatting.YELLOW));
    }

    private void finish() {
        if (fake.isRemoved()) return;
        scheduledRestores.clear();
        if (!mode.isGhost()) restoreWorld();
        broadcastInfo(false);
        fake.remove(Entity.RemovalReason.DISCARDED);
        if (!mode.isGhost() && !requester.isRemoved())
            DungeonRouteTools.giveRecordingInventory(requester);

        if (onFinished != null) onFinished.accept(this);
    }

    private void recordAndSetBlock(BlockPos pos, BlockState newState) {
        if (mode.isGhost()) return;
        BlockPos imm = pos.immutable();
        BlockState oldState = level.getBlockState(imm);
        modifiedBlocks.putIfAbsent(imm, oldState);
        level.setBlock(imm, newState, 3);
        level.sendBlockUpdated(imm, oldState, newState, 3);
    }

    private void scheduleReplayRestore(BlockPos pos, BlockState original) {
        if (original.isAir()) return;
        scheduledRestores.remove(pos);
        while (scheduledRestores.size() >= 20) {
            var oldest = scheduledRestores.entrySet().iterator().next();
            scheduledRestores.remove(oldest.getKey());
            restoreScheduledBlock(oldest.getValue());
        }
        scheduledRestores.put(pos, new ScheduledRestore(pos, original, totalSimTick + 200));
    }

    private void tickScheduledRestores() {
        if (scheduledRestores.isEmpty()) return;
        var it = scheduledRestores.entrySet().iterator();
        while (it.hasNext()) {
            ScheduledRestore entry = it.next().getValue();
            if (totalSimTick >= entry.restoreAtTick()) {
                it.remove();
                restoreScheduledBlock(entry);
            }
        }
    }

    private void restoreScheduledBlock(ScheduledRestore entry) {
        BlockState cur = level.getBlockState(entry.pos());
        if (cur.isAir()) {
            level.setBlock(entry.pos(), entry.originalState(), 3);
            level.sendBlockUpdated(entry.pos(), cur, entry.originalState(), 3);
        }
    }

    private void restoreWorld() {
        List<Map.Entry<BlockPos, BlockState>> entries = new ArrayList<>(modifiedBlocks.entrySet());
        Collections.reverse(entries);
        for (var e : entries) {
            BlockState oldState = level.getBlockState(e.getKey());
            level.setBlock(e.getKey(), e.getValue(), 3);
            level.sendBlockUpdated(e.getKey(), oldState, e.getValue(), 3);
        }
        modifiedBlocks.clear();
    }

    private void runEventsAtTick(int t) {
        events.stream()
                .filter(ev -> ev.tick() == t)
                .forEach(this::executeEvent);
    }

    private void executeEvent(RouteEvent ev) {
        Vec3 worldPos = RoomRoutes.toWorld(anchor, rotation, ev.pos().x, ev.pos().y, ev.pos().z);
        switch (ev.type()) {
            case HELD -> {
                ItemStack stack = DungeonRouteTools.Tool
                        .fromId(ev.data())
                        .map(DungeonRouteTools.Tool::createStack)
                        .orElse(ItemStack.EMPTY);

                fake.setItemSlot(EquipmentSlot.MAINHAND, stack);
                var packet = new ClientboundSetEquipmentPacket(
                        fake.getId(),
                        List.of(Pair.of(EquipmentSlot.MAINHAND, stack))
                );
                level.players().forEach(v -> v.connection.send(packet));
            }
            case MINE -> {
                if (!mode.isGhost()) {
                    BlockPos pos = BlockPos.containing(worldPos).immutable();
                    BlockState prev = level.getBlockState(pos);
                    recordAndSetBlock(pos, Blocks.AIR.defaultBlockState());
                    scheduleReplayRestore(pos, prev);
                }
            }
            case TNT -> {
                if (!mode.isGhost()) {
                    BlockPos tntPos = BlockPos.containing(worldPos);
                    DungeonRouteTools.applySuperboomClear(level, tntPos, p -> {
                        scheduledRestores.remove(p);
                        recordAndSetBlock(p, Blocks.AIR.defaultBlockState());
                    });
                    scheduledRestores.remove(tntPos);
                    recordAndSetBlock(tntPos, Blocks.TNT.defaultBlockState());
                }
            }
            case PLACE -> {
                if (!mode.isGhost()) {
                    BlockPos pos = BlockPos.containing(worldPos).immutable();
                    scheduledRestores.remove(pos);
                    recordAndSetBlock(pos, Blocks.OAK_PLANKS.defaultBlockState());
                }
            }
            case ETHERWARP -> {
                BlockPos target = BlockPos.containing(worldPos).above();
                fake.setPos(target.getX() + 0.5, target.getY(), target.getZ() + 0.5);
            }
            case PEARL -> {
                if (!mode.isGhost()) spawnRecordedPearl(ev.data());
            }
            case BONZO, SECRET -> {
            }
        }
    }

    private void spawnRecordedPearl(String data) {
        float yaw = fake.getYRot(), pitch = fake.getXRot();
        if (data != null && !data.isEmpty()) {
            try {
                for (String part : data
                        .replace("{", "")
                        .replace("}", "")
                        .split(",")) {
                    String[] kv = part.split(":");
                    if (kv.length == 2) {
                        String k = kv[0].replace("\"", "").trim();
                        float v = Float.parseFloat(kv[1].trim());
                        if ("yaw".equals(k)) yaw = v;
                        else if ("pitch".equals(k)) pitch = v;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        DungeonRouteTools.spawnPearlAt(level, fake, new Vec3(fake.getX(), fake.getEyeY() - 0.1, fake.getZ()), yaw, pitch);
    }

    private void applyFrame(Frame f) {
        Vec3 world = RoomRoutes.toWorld(anchor, rotation, f.x(), f.y(), f.z());
        fake.setDeltaMovement(f.vx(), f.vy(), f.vz());
        fake.setPos(world.x, world.y, world.z);
        fake.setYRot(f.yaw());
        fake.setXRot(f.pitch());
        fake.setYHeadRot(f.headYaw());
        fake.setOnGround(f.onGround());
        fake.setShiftKeyDown(f.sneaking());
        fake.setSprinting(f.sprinting());
        fake.setPose(f.sneaking() ? Pose.CROUCHING : Pose.STANDING);
        level.getChunkSource().move(fake);
        sendSyncPackets(f, world);
    }

    private void sendSpawnAndSync(Frame f, Vec3 world) {
        var spawn = new ClientboundAddEntityPacket(
                fake.getId(), fake.getUUID(), world.x, world.y, world.z,
                f.pitch(), f.yaw(), fake.getType(), 0, f.velocity(), f.headYaw());
        level.players().forEach(v -> v.connection.send(spawn));
        sendSyncPackets(f, world);
    }

    private void sendSyncPackets(Frame f, Vec3 world) {
        var tp = new ClientboundTeleportEntityPacket(
                fake.getId(), new PositionMoveRotation(world, f.velocity(), f.yaw(), f.pitch()), Set.of(), f.onGround());
        var head = new ClientboundRotateHeadPacket(fake, (byte) Math.floor(f.headYaw() * 256.0f / 360.0f));
        var data = fake.getEntityData().getNonDefaultValues();
        var meta = data != null ? new ClientboundSetEntityDataPacket(fake.getId(), data) : null;

        for (ServerPlayer viewer : level.players()) {
            viewer.connection.send(tp);
            viewer.connection.send(head);
            if (meta != null) viewer.connection.send(meta);
        }
    }

    private void broadcastInfo(boolean add) {
        Packet<?> packet = add
                ? new ClientboundPlayerInfoUpdatePacket(EnumSet.of(
                ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER,
                ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LISTED,
                ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LATENCY,
                ClientboundPlayerInfoUpdatePacket.Action.UPDATE_GAME_MODE), List.of(fake))
                : new ClientboundPlayerInfoRemovePacket(List.of(fake.getUUID()));
        level.players().forEach(v -> v.connection.send(packet));
    }

    public static final class FakePlayer extends ServerPlayer {
        FakePlayer(MinecraftServer server, ServerLevel level, GameProfile profile) {
            super(server, level, profile, ClientInformation.createDefault());
            this.connection = new ServerGamePacketListenerImpl(
                    server, new DummyConnection(), this,
                    CommonListenerCookie.createInitial(getGameProfile(), false)
            ) {
                @Override
                public void send(Packet<?> packet, @Nullable ChannelFutureListener l) {
                }
            };
        }

        @Override
        public void tick() {
        }
    }

    private static final class DummyConnection extends net.minecraft.network.Connection {
        private final EmbeddedChannel embedded = new EmbeddedChannel();

        DummyConnection() {
            super(PacketFlow.CLIENTBOUND);
            for (Field f : net.minecraft.network.Connection.class.getDeclaredFields()) {
                if (f.getType().isAssignableFrom(EmbeddedChannel.class) || f.getName().equals("channel")) {
                    try {
                        f.setAccessible(true);
                        f.set(this, embedded);
                    } catch (Exception ignored) {
                    }
                }
            }
        }

        @Override
        public boolean isConnected() {
            return true;
        }

        @Override
        public void send(Packet<?> packet, @Nullable ChannelFutureListener l, boolean flush) {
            embedded.writeOutbound(packet);
        }

        @Override
        public void handleDisconnection() {
            embedded.close();
        }
    }

    private record ScheduledRestore(BlockPos pos, BlockState originalState, int restoreAtTick) {
    }
}
