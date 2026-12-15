package xyz.yourboykyle.secretroutes.recorder.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.piston.PistonHeadBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class EtherwarpCalc {
    private static final int AIR = 1, PASSABLE = 1 << 1, OBSTRUCTS = 1 << 2, FAILS_HIT = 1 << 3;
    private static final int STAND_OFFSET_SHIFT = 4;
    private static volatile int[] blockFlags;

    private EtherwarpCalc() {
    }

    public static EtherPos getEtherPos(ServerLevel level, ServerPlayer player, double distance) {
        double eye = player.getPose() == Pose.SWIMMING ? 0.4 : player.isShiftKeyDown() ? 1.27 : 1.62;
        Vec3 start = player.position().add(0, eye, 0);
        return traverse(level, start, start.add(player.getLookAngle().scale(distance)));
    }

    private static EtherPos traverse(ServerLevel level, Vec3 start, Vec3 end) {
        double x0 = start.x, y0 = start.y, z0 = start.z;
        double dirX = end.x - x0, dirY = end.y - y0, dirZ = end.z - z0;

        int x = (int) Math.floor(x0), y = (int) Math.floor(y0), z = (int) Math.floor(z0);
        int stepX = (int) Math.signum(dirX), stepY = (int) Math.signum(dirY), stepZ = (int) Math.signum(dirZ);

        double tDeltaX = Math.abs(1.0 / dirX), tDeltaY = Math.abs(1.0 / dirY), tDeltaZ = Math.abs(1.0 / dirZ);
        double tMaxX = (stepX < 0 ? x0 - x : x + 1 - x0) * tDeltaX;
        double tMaxY = (stepY < 0 ? y0 - y : y + 1 - y0) * tDeltaY;
        double tMaxZ = (stepZ < 0 ? z0 - z : z + 1 - z0) * tDeltaZ;

        int remaining = Math.abs((int) Math.floor(end.x) - x)
                + Math.abs((int) Math.floor(end.y) - y)
                + Math.abs((int) Math.floor(end.z) - z);

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        while (true) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) return EtherPos.NONE;

            BlockState state = chunk.getBlockState(pos.set(x, y, z));
            int flags = flagsOf(state);

            if ((flags & FAILS_HIT) != 0) return EtherPos.NONE;

            if ((flags & PASSABLE) == 0) {
                int feetY = y + (flags >>> STAND_OFFSET_SHIFT);
                boolean ok = !obstructs(chunk, new BlockPos(x, feetY, z))
                        && !obstructs(chunk, new BlockPos(x, feetY + 1, z));
                return new EtherPos(ok, pos.immutable(), state);
            }

            if (remaining-- == 0) {
                return (flags & AIR) != 0 ? EtherPos.NONE : new EtherPos(false, pos.immutable(), state);
            }

            if (tMaxX <= tMaxY && tMaxX <= tMaxZ) {
                tMaxX += tDeltaX;
                x += stepX;
            } else if (tMaxY <= tMaxZ) {
                tMaxY += tDeltaY;
                y += stepY;
            } else {
                tMaxZ += tDeltaZ;
                z += stepZ;
            }
        }
    }

    private static boolean obstructs(LevelChunk chunk, BlockPos p) {
        return (flagsOf(chunk.getBlockState(p)) & OBSTRUCTS) != 0;
    }

    private static int flagsOf(BlockState state) {
        int[] f = blockFlags;
        if (f == null) {
            synchronized (EtherwarpCalc.class) {
                if ((f = blockFlags) == null) {
                    f = new int[Block.BLOCK_STATE_REGISTRY.size()];
                    for (int id = 0; id < f.length; id++) {
                        BlockState s = Block.BLOCK_STATE_REGISTRY.byId(id);
                        f[id] = s == null ? 0 : computeFlags(s);
                    }
                    blockFlags = f;
                }
            }
        }
        return f[Block.getId(state)];
    }

    private static int computeFlags(BlockState state) {
        Block block = state.getBlock();
        VoxelShape collision = state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);

        boolean noHitbox = block instanceof SignBlock || block instanceof AbstractBannerBlock
                || block instanceof TripWireHookBlock || block instanceof BasePressurePlateBlock;
        boolean failsHit = block instanceof SkullBlock || block instanceof WallSkullBlock
                || block instanceof FenceBlock || block instanceof FenceGateBlock;
        boolean listedPassable = !failsHit && (block instanceof ButtonBlock || block instanceof LadderBlock
                || block instanceof BubbleColumnBlock || block instanceof FlowerPotBlock
                || block instanceof PistonHeadBlock || block instanceof LeverBlock || block instanceof NetherWartBlock
                || block instanceof ComparatorBlock || block instanceof RedstoneTorchBlock || block instanceof RepeaterBlock);
        boolean passable = !noHitbox && (listedPassable || collision.isEmpty());
        boolean blocksFeet = block instanceof SkullBlock || block instanceof WallSkullBlock
                || block instanceof ComparatorBlock || block instanceof RepeaterBlock
                || block instanceof FlowerPotBlock || block instanceof LadderBlock;

        int standOffset = Math.max(1, (int) Math.ceil(collision.max(Direction.Axis.Y)));
        return (standOffset << STAND_OFFSET_SHIFT)
                | (state.isAir() ? AIR : 0)
                | (passable ? PASSABLE : 0)
                | (((!passable && !noHitbox) || blocksFeet) ? OBSTRUCTS : 0)
                | (failsHit ? FAILS_HIT : 0);
    }

    public record EtherPos(boolean succeeded, BlockPos pos, BlockState state) {
        public static final EtherPos NONE = new EtherPos(false, null, null);
    }
}
