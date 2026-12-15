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
        GHOST("Mode: Ghost");

        public final String label;

        Mode(String label) {
            this.label = label;
        }

        public Mode toggle() {
            return this == MAIN ? GHOST : MAIN;
        }
    }

    private final ServerPlayer requester;
    private final FakePlayer fake;
    private final Mode mode;
    private final List<Frame> frames;
    private final List<RouteEvent> events;
    private final Vec3 anchor;
    private final Rotations rotation;
    private final ServerLevel level;
    private final Consumer<ReplayController> onFinished;
    private final Map<BlockPos, BlockState> modifiedBlocks = new LinkedHashMap<>();
    private int cursor;
    private int simTick;
    private boolean paused;
    private float speed = 1.0f;
    private float tickAccumulator;

    public ReplayController(
            ServerPlayer requester, Recording rec, Vec3 anchor, Rotations rotation,
            Mode mode, Consumer<ReplayController> onFinished
    ) {
        this.requester = Objects.requireNonNull(requester, "requester");
        this.mode = mode == null ? Mode.MAIN : mode;
        this.level = requester.level() instanceof ServerLevel sl
                ? sl
                : requester.level().getServer().overworld();

        this.frames = rec.frames();
        this.events = rec.events();
        this.anchor = Objects.requireNonNull(anchor, "anchor");
        this.rotation = rotation == null ? Rotations.NONE : rotation;
        this.onFinished = onFinished;

        String rawName = requester.getGameProfile().name();
        String safeBase = rawName.length() > 8 ? rawName.substring(0, 8) : rawName;
        GameProfile profile = new GameProfile(
                UUID.randomUUID(),
                safeBase + (this.mode == Mode.GHOST ? "_Ghost" : "_Replay")
        );

        this.fake = new FakePlayer(level.getServer(), level, profile);
        this.fake.setNoGravity(true);
        this.fake.setPermanentlyInvulnerable(true);
        this.fake.setInvisible(this.mode == Mode.GHOST);
        this.fake.setGlowingTag(this.mode == Mode.MAIN);
        this.fake.setCustomName(this.mode == Mode.GHOST
                ? RecordingUtil.text("[Ghost] #" + rec.id(), ChatFormatting.GRAY)
                : RecordingUtil.text("Replay #" + rec.id(), ChatFormatting.YELLOW));
        this.fake.setCustomNameVisible(true);

        Frame firstFrame = frames.isEmpty() ? Frame.DEFAULT_START : frames.getFirst();
        Vec3 startWorld = RoomRoutes.toWorld(
                this.anchor, this.rotation,
                firstFrame.x(), firstFrame.y(), firstFrame.z()
        );
        this.fake.setPos(startWorld.x, startWorld.y, startWorld.z);

        level.getChunk(
                (int) Math.floor(startWorld.x) >> 4,
                (int) Math.floor(startWorld.z) >> 4)
        ;

        level.addFreshEntity(fake);
        broadcastInfo(true);
        sendSpawnAndSync(firstFrame, startWorld);
        runEventsAtTick(0);
    }

    public FakePlayer player() {
        return fake;
    }

    public Mode mode() {
        return mode;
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
            if (cursor >= frames.size()) {
                finish();
                return;
            }
            int currentTick = simTick++;
            applyFrame(frames.get(cursor++));
            runEventsAtTick(currentTick);
        }
    }

    private void finish() {
        if (fake.isRemoved()) return;
        if (mode == Mode.MAIN) restoreWorld();
        broadcastInfo(false);
        fake.remove(Entity.RemovalReason.DISCARDED);
        if (mode == Mode.MAIN && !requester.isRemoved())
            DungeonRouteTools.giveRecordingInventory(requester);

        if (onFinished != null) onFinished.accept(this);
    }

    private void recordAndSetBlock(BlockPos pos, BlockState newState) {
        if (mode == Mode.GHOST) return;
        BlockPos imm = pos.immutable();
        BlockState oldState = level.getBlockState(imm);
        modifiedBlocks.putIfAbsent(imm, oldState);
        level.setBlock(imm, newState, 3);
        level.sendBlockUpdated(imm, oldState, newState, 3);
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
                if (mode == Mode.MAIN) recordAndSetBlock(BlockPos.containing(worldPos), Blocks.AIR.defaultBlockState());
            }
            case TNT -> {
                if (mode == Mode.MAIN) {
                    BlockPos tntPos = BlockPos.containing(worldPos);
                    DungeonRouteTools.applySuperboomClear(level, tntPos,
                            p -> recordAndSetBlock(p, Blocks.AIR.defaultBlockState()));
                    recordAndSetBlock(tntPos, Blocks.TNT.defaultBlockState());
                }
            }
            case PLACE -> {
                if (mode == Mode.MAIN)
                    recordAndSetBlock(BlockPos.containing(worldPos), Blocks.OAK_PLANKS.defaultBlockState());
            }
            case ETHERWARP -> {
                BlockPos target = BlockPos.containing(worldPos).above();
                fake.setPos(target.getX() + 0.5, target.getY(), target.getZ() + 0.5);
            }
            case PEARL -> {
                if (mode == Mode.MAIN) spawnRecordedPearl(ev.data());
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
}
