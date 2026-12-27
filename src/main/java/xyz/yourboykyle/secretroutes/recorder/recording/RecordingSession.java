package xyz.yourboykyle.secretroutes.recorder.recording;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import xyz.yourboykyle.secretroutes.dungeons.detection.Rotations;
import xyz.yourboykyle.secretroutes.recorder.data.RoomRoutes;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.*;
import xyz.yourboykyle.secretroutes.recorder.data.RouteStorage;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class RecordingSession {
    private final String room;
    private final String profile;
    private final int step;
    private final Rotations rotation;
    private final Vec3 anchor;

    private final List<Frame> frames = new ArrayList<>();
    private final List<RouteEvent> events = new ArrayList<>();
    private final List<BlockDelta> blockDeltas = new ArrayList<>();
    private int tick;
    private Frame prev;
    private DungeonRouteTools.Tool lastHeldTool;

    public RecordingSession(String room, String profile, int step, Rotations rotation, Vec3 anchor) {
        this.room = Objects.requireNonNull(room, "room");
        this.profile = RouteStorage.normalizeProfile(profile);
        this.step = Math.max(0, step);
        this.rotation = rotation == null ? Rotations.NONE : rotation;
        this.anchor = Objects.requireNonNull(anchor, "anchor");
    }

    public int step() {
        return step;
    }

    public int tick() {
        return tick;
    }

    public int rotationOrdinal() {
        return rotation.ordinal();
    }

    public String profile() {
        return profile;
    }

    public void tick(ServerPlayer p) {
        if (p == null) return;
        Vec3 rel = RoomRoutes.toRelative(p.position(), anchor, rotation);
        double vx = prev == null ? p.getDeltaMovement().x : rel.x - prev.x();
        double vy = prev == null ? p.getDeltaMovement().y : rel.y - prev.y();
        double vz = prev == null ? p.getDeltaMovement().z : rel.z - prev.z();

        int flags = Frame.packFlags(
                p.onGround(), p.isShiftKeyDown(), p.isSprinting()
        );
        prev = new Frame(
                rel.x, rel.y, rel.z,
                vx, vy, vz,
                p.getYRot(), p.getXRot(),
                p.getYHeadRot(), flags);
        frames.add(prev);
        tick++;

        DungeonRouteTools.heldTool(p).ifPresent(tool -> {
            if (tool != lastHeldTool) {
                lastHeldTool = tool;
                events.add(new RouteEvent(
                        Math.max(0, tick - 1),
                        EventType.HELD, p.position(),
                        tool.id())
                );
            }
        });
    }

    public void event(EventType type, Vec3 relPos, String data) {
        events.add(new RouteEvent(Math.max(0, tick - 1), type, relPos, data));
    }

    public boolean removeLastEvent(EventType type, Vec3 relPos) {
        for (int i = events.size() - 1; i >= 0; i--) {
            RouteEvent e = events.get(i);
            if (e.type() == type && e.pos().distanceToSqr(relPos) < 0.25) {
                events.remove(i);
                return true;
            }
        }
        return false;
    }

    public void recordBlockDelta(BlockPos worldPos, BlockState newState) {
        Vec3 rel = RoomRoutes.toRelative(Vec3.atLowerCornerOf(worldPos), anchor, rotation);
        blockDeltas.add(new BlockDelta(
                Math.max(0, tick - 1),
                (int) Math.round(rel.x),
                (int) Math.round(rel.y),
                (int) Math.round(rel.z),
                RouteStorage.encodeBlockState(newState)
        ));
    }

    public Recording finish() {
        return new Recording(
                0L, room, profile, step, rotation.ordinal(),
                Math.max(1, tick), System.currentTimeMillis(),
                List.of(), frames, events, blockDeltas
        );
    }
}
