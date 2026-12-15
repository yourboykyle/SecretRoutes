/*
Written by ChrisTechs this file code is released into the public domain under The Unlicense.

This is free and unencumbered software released into the public domain.

Anyone is free to copy, modify, publish, use, compile, sell, or
distribute this software, either in source code form or as a compiled
binary, for any purpose, commercial or non-commercial, and by any
means.

In jurisdictions that recognize copyright laws, the author or authors
of this software dedicate any and all copyright interest in the
software to the public domain. We make this dedication for the benefit
of the public at large and to the detriment of our heirs and
successors. We intend this dedication to be an overt act of
relinquishment in perpetuity of all present and future rights to this
software under copyright law.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT.
IN NO EVENT SHALL THE AUTHORS BE LIABLE FOR ANY CLAIM, DAMAGES OR
OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE,
ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR
OTHER DEALINGS IN THE SOFTWARE.

For more information, please refer to <https://unlicense.org/>
*/

package xyz.yourboykyle.secretroutes.swc.world;

import xyz.yourboykyle.secretroutes.swc.dag.ChunkOctree;
import xyz.yourboykyle.secretroutes.swc.dag.SVDAG;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// Note everything is translated from another programming language
public final class SomeWorldCompressor {
    public final int maxDepth;
    public final SVDAG dag;
    public final Map<ChunkPosSWC, ChunkOctree> chunks = new HashMap<>();

    private final Map<BlockStateSWC, Integer> blockRegistry = new HashMap<>();
    private final List<BlockStateSWC> reverseRegistry = new ArrayList<>();

    public SomeWorldCompressor() {
        this(4, 65536);
    }

    public SomeWorldCompressor(int maxDepth, int initialCapacityBranches) {
        this.maxDepth = maxDepth;
        this.dag = new SVDAG(initialCapacityBranches);
        registerBlock(BlockStateSWC.AIR);
    }

    public void clear() {
        dag.clear();
        chunks.clear();
        blockRegistry.clear();
        reverseRegistry.clear();
        registerBlock(BlockStateSWC.AIR);
    }

    public WorldSnapshot snapshot() {
        return new WorldSnapshot(
                maxDepth, dag, chunks, reverseRegistry.size(),
                reverseRegistry::get,
                blockRegistry::get);
    }

    public int registerBlock(BlockStateSWC state) {
        Integer existing = blockRegistry.get(state);
        if (existing != null) return existing;
        int id = reverseRegistry.size();
        blockRegistry.put(state, id);
        reverseRegistry.add(state);
        return id;
    }

    public void setUniformChunk(ChunkPosSWC pos, int blockId) {
        chunks.computeIfAbsent(pos, p -> new ChunkOctree(maxDepth, dag))
                .setUniform(blockId);
    }

    public void setChunkBulk16(ChunkPosSWC pos, int[] blocks) {
        chunks.computeIfAbsent(pos, p -> new ChunkOctree(maxDepth, dag))
                .setBulk16(blocks);
    }

    public void setUniformSubchunk16(int sx, int sy, int sz, int blockId) {
        int extra = maxDepth - 4;
        int mask = (1 << extra) - 1;
        ChunkPosSWC pos = new ChunkPosSWC(sx >> extra, sy >> extra, sz >> extra);
        chunks.computeIfAbsent(pos, p -> new ChunkOctree(maxDepth, dag))
                .setUniformSubchunk16(sx & mask, sy & mask, sz & mask, blockId);
    }

    public void setSubchunk16(int sx, int sy, int sz, int[] blocks) {
        int extra = maxDepth - 4;
        int mask = (1 << extra) - 1;
        ChunkPosSWC pos = new ChunkPosSWC(sx >> extra, sy >> extra, sz >> extra);
        chunks.computeIfAbsent(pos, p -> new ChunkOctree(maxDepth, dag))
                .setSubchunk16(sx & mask, sy & mask, sz & mask, blocks);
    }

    public void setWorldBlock(int wx, int wy, int wz, BlockStateSWC state) {
        int blockId = registerBlock(state);
        int mask = (1 << maxDepth) - 1;
        ChunkPosSWC pos = new ChunkPosSWC(wx >> maxDepth, wy >> maxDepth, wz >> maxDepth);
        chunks.computeIfAbsent(pos, p -> new ChunkOctree(maxDepth, dag))
                .setBlock(wx & mask, wy & mask, wz & mask, blockId);
    }

    public BlockStateSWC getWorldBlock(int wx, int wy, int wz) {
        int mask = (1 << maxDepth) - 1;
        ChunkPosSWC pos = new ChunkPosSWC(wx >> maxDepth, wy >> maxDepth, wz >> maxDepth);
        ChunkOctree tree = chunks.get(pos);
        if (tree == null) return BlockStateSWC.AIR;
        int raw = tree.getBlock(wx & mask, wy & mask, wz & mask);
        if (raw >= 0 && raw < reverseRegistry.size()) return reverseRegistry.get(raw);
        return BlockStateSWC.AIR;
    }

    public void writeToStream(OutputStream out) {
        WorldCodec.encode(snapshot(), out);
    }

    public void readFromStream(InputStream in) {
        WorldCodec.decodeInto(in, this);
    }
}