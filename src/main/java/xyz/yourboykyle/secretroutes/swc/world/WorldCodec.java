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

import xyz.yourboykyle.secretroutes.swc.dag.*;
import xyz.yourboykyle.secretroutes.swc.error.SWCException;
import xyz.yourboykyle.secretroutes.swc.io.BitReader;
import xyz.yourboykyle.secretroutes.swc.io.BitWriter;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

// Note everything is translated from another programming language
public final class WorldCodec {
    private WorldCodec() {
    }

    public static void encode(WorldSnapshot snapshot, OutputStream out) {
        BitWriter writer = new BitWriter(out, 65536);
        int airLeaf = NodeHandle.leaf(0);

        Map<ChunkPosSWC, ChunkOctree> nonAirChunks = new HashMap<>();
        for (Map.Entry<ChunkPosSWC, ChunkOctree> e : snapshot.chunks.entrySet()) {
            if (e.getValue().rootHandle() != airLeaf) {
                nonAirChunks.put(e.getKey(), e.getValue());
            }
        }

        NonEmptyChunks nonEmpty = NonEmptyChunks.from(nonAirChunks);
        if (nonEmpty == null) {
            writer.writeBits(0, 1);
            writer.flush();
            return;
        }

        ChunkGridLayout layout = ChunkGridLayout.from(nonEmpty);
        StratifiedDAG stratified = DAGStratifier.stratify(
                snapshot.dag,
                snapshot.maxDepth,
                layout.orderedTrees,
                snapshot.registeredBlockCount,
                snapshot.stateOf,
                snapshot.idOf);

        CompletableFuture<byte[]> level0Future = CompletableFuture.supplyAsync(() ->
                DAGEncoder.encodeLevel0(snapshot.dag, stratified));

        int nUpper = snapshot.maxDepth - 1;

        CompletableFuture<byte[]>[] upperFutures = new CompletableFuture[nUpper];
        for (int lv = 1; lv < snapshot.maxDepth; lv++) {
            final int level = lv;
            upperFutures[lv - 1] = CompletableFuture.supplyAsync(() ->
                    DAGEncoder.encodeUpperLevel(snapshot.dag, level, stratified));
        }

        CompletableFuture<byte[]> rootsFuture = CompletableFuture.supplyAsync(() ->
                DAGEncoder.encodeChunkRoots(layout.orderedTrees, stratified, snapshot.maxDepth));

        writer.writeBits(1, 1);
        BlockPaletteCodec.write(writer, stratified.palette);
        ChunkGridCodec.write(writer, layout);
        writer.alignToByte();

        byte[] l0Bytes = joinUnwrapping(level0Future);
        writer.writeVarInt(l0Bytes.length);
        writer.writeByteArray(l0Bytes);

        for (CompletableFuture<byte[]> f : upperFutures) {
            byte[] bytes = joinUnwrapping(f);
            writer.writeVarInt(bytes.length);
            writer.writeByteArray(bytes);
        }

        byte[] rootBytes = joinUnwrapping(rootsFuture);
        writer.writeVarInt(rootBytes.length);
        writer.writeByteArray(rootBytes);
        writer.flush();
    }

    public static SomeWorldCompressor decode(InputStream in) {
        return decode(in, 4, 65536);
    }

    public static SomeWorldCompressor decode(InputStream in, int maxDepth, int initialCapacityBranches) {
        SomeWorldCompressor world = new SomeWorldCompressor(maxDepth, initialCapacityBranches);
        decodeInto(in, world);
        return world;
    }

    public static void decodeInto(InputStream in, SomeWorldCompressor target) {
        BitReader reader = new BitReader(in, 65536);
        int maxDepth = target.maxDepth;

        if (reader.readBitsChecked(1) == 0) {
            target.clear();
            return;
        }

        BlockStateSWC[] paletteStates = BlockPaletteCodec.read(reader);

        List<BlockStateSWC> uniqueStates = new ArrayList<>();
        Set<BlockStateSWC> seen = new HashSet<>();
        uniqueStates.add(BlockStateSWC.AIR);
        seen.add(BlockStateSWC.AIR);
        for (BlockStateSWC st : paletteStates) {
            if (seen.add(st)) uniqueStates.add(st);
        }
        int numBlockIds = uniqueStates.size();

        ChunkPosSWC[] activeCoords = ChunkGridCodec.read(reader);
        reader.alignToByte();

        byte[][] levelSlices = new byte[maxDepth][];
        int[] levelCounts = new int[maxDepth];
        int[] levelShared = new int[maxDepth];
        for (int lv = 0; lv < maxDepth; lv++) {
            byte[] slice = readSlice(reader);
            int[] hdr = DAGDecoder.peekLevelHeader(slice);
            levelSlices[lv] = slice;
            levelCounts[lv] = hdr[0];
            levelShared[lv] = hdr[1];
        }
        byte[] rootSlice = readSlice(reader);

        CompletableFuture<DAGDecoder.DecodedLevel0> l0Future =
                CompletableFuture.supplyAsync(() ->
                        DAGDecoder.decodeLevel0(levelSlices[0], numBlockIds));

        int nUpper = maxDepth - 1;

        CompletableFuture<DAGDecoder.DecodedUpperLevel>[] upperFutures =
                new CompletableFuture[nUpper];
        for (int lv = 1; lv < maxDepth; lv++) {
            final int level = lv;
            final byte[] slice = levelSlices[level];
            final int childBranches = levelCounts[level - 1];
            final int childShared = levelShared[level - 1];
            upperFutures[level - 1] = CompletableFuture.supplyAsync(() ->
                    DAGDecoder.decodeUpperLevel(slice, numBlockIds, childBranches, childShared));
        }

        final int topCounts = levelCounts[maxDepth - 1];
        final int topShared = levelShared[maxDepth - 1];
        final int nChunks = activeCoords.length;
        CompletableFuture<DAGDecoder.DecodedChunkRoots> rootsFuture =
                CompletableFuture.supplyAsync(() ->
                        DAGDecoder.decodeChunkRoots(rootSlice, numBlockIds, topCounts, topShared, nChunks));

        DAGDecoder.DecodedLevel0 decodedLevel0 = joinUnwrapping(l0Future);

        DAGDecoder.DecodedUpperLevel[] decodedUpper = new DAGDecoder.DecodedUpperLevel[nUpper];
        for (int lv = 0; lv < nUpper; lv++) {
            decodedUpper[lv] = joinUnwrapping(upperFutures[lv]);
        }
        DAGDecoder.DecodedChunkRoots decodedRoots = joinUnwrapping(rootsFuture);

        target.clear();
        for (int i = 1; i < uniqueStates.size(); i++) {
            target.registerBlock(uniqueStates.get(i));
        }

        SVDAG dag = target.dag;
        int[] tempChildren = new int[8];
        DAGDecoder.AllocatedLevel[] allocated = new DAGDecoder.AllocatedLevel[maxDepth];

        allocated[0] = DAGDecoder.insertLevel0(decodedLevel0, dag, tempChildren);
        for (int lv = 1; lv < maxDepth; lv++) {
            allocated[lv] = DAGDecoder.insertUpperLevel(
                    decodedUpper[lv - 1], allocated[lv - 1], dag, tempChildren);
        }

        int[] roots = DAGDecoder.resolveChunkRoots(decodedRoots, allocated[maxDepth - 1]);
        for (int c = 0; c < nChunks; c++) {
            ChunkOctree tree = new ChunkOctree(maxDepth, dag);
            tree.setRootHandle(roots[c]);
            dag.incRef(roots[c]);
            target.chunks.put(activeCoords[c], tree);
        }

        releaseLevels(dag, allocated, maxDepth - 1);
    }

    private static byte[] readSlice(BitReader reader) {
        int len = reader.readVarInt();
        return reader.readByteArray(len, DAGDecoder.MAX_LEVEL_BYTES);
    }

    private static void releaseLevels(SVDAG dag, DAGDecoder.AllocatedLevel[] levels, int topLevel) {
        for (int lv = topLevel; lv >= 0; lv--) {
            int[] handles = levels[lv].handles;
            for (int h : handles) dag.decRef(h);
        }
    }

    private static <T> T joinUnwrapping(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (CompletionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof SWCException) throw (SWCException) cause;
            if (cause instanceof RuntimeException) throw (RuntimeException) cause;
            if (cause instanceof Error) throw (Error) cause;
            throw e;
        }
    }
}