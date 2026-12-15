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

package xyz.yourboykyle.secretroutes.swc.dag;

import xyz.yourboykyle.secretroutes.swc.error.SWCError;
import xyz.yourboykyle.secretroutes.swc.error.SWCException;
import xyz.yourboykyle.secretroutes.swc.io.BitReader;
import xyz.yourboykyle.secretroutes.swc.io.RangeANS;
import xyz.yourboykyle.secretroutes.swc.io.RansDecoder;
import xyz.yourboykyle.secretroutes.swc.io.RansTable;
import xyz.yourboykyle.secretroutes.swc.op.*;
import xyz.yourboykyle.secretroutes.swc.world.FacePredictor;

import java.io.ByteArrayInputStream;

// Note everything is translated from another programming language
public final class DAGDecoder {
    public static final int MAX_BRANCHES_PER_LEVEL = 1 << 22;
    public static final int MAX_LEVEL_BYTES = 256 * 1024 * 1024;

    private DAGDecoder() {
    }

    private static int[] readHeader(BitReader r) {
        int numBranches = r.readVarInt();
        if (numBranches < 0 || numBranches > MAX_BRANCHES_PER_LEVEL)
            throw new SWCException(new SWCError.InvalidBranchCount(numBranches));
        if (numBranches == 0) return new int[]{0, 0};
        int numShared = r.readVarInt();
        if (numShared < 0 || numShared > numBranches)
            throw new SWCException(new SWCError.InvalidSharedBranchCount(numShared, numBranches));
        return new int[]{numBranches, numShared};
    }

    private static RansTable[] readContextTables(BitReader r, int numContexts, int numOps) {
        RansTable[] t = new RansTable[numContexts];
        for (int c = 0; c < numContexts; c++) t[c] = RangeANS.readTable(r, numOps);
        return t;
    }

    public static int[] peekLevelHeader(byte[] slice) {
        BitReader r = new BitReader(new ByteArrayInputStream(slice), 64);
        return readHeader(r);
    }

    public static DecodedLevel0 decodeLevel0(byte[] slice, int numBlockIds) {
        var r = new BitReader(new ByteArrayInputStream(slice), 16384);
        int[] hdr = readHeader(r);
        int numBranches = hdr[0], numShared = hdr[1];
        if (numBranches == 0) return new DecodedLevel0(0, 0, new int[0]);

        RansTable[] tables = readContextTables(r, Level0Context.COUNT, Level0Op.COUNT);
        int opLen = r.readVarInt();
        byte[] opBytes = r.readByteArray(opLen, RangeANS.MAX_STREAM_BYTES);
        int[] leafPayloads = RangeANS.readPayload(r, Math.max(0, numBlockIds - 1), numBranches * 8);

        int[] leafChildren = new int[numBranches * 8];
        FacePredictor predictor = new FacePredictor(numBlockIds);
        int[] serialChildren = new int[8];
        int leafCursor = 0;

        RansDecoder dec = RansDecoder.create(opBytes);
        for (int b = 0; b < numBranches; b++) {
            int base = b << 3;
            for (int i = 0; i < 8; i++) {
                int oct = Octant.fromIndex(i);
                int ctx = Level0Context.of(oct, serialChildren);
                int op = dec.decodeNext(tables[ctx]);
                if (op < 0) throw new SWCException(new SWCError.UnexpectedEof());

                int childId;
                switch (op) {
                    case Level0Op.COPY_NEG_X_OR_Z -> {
                        if (!Octant.hasNegXOrZ(oct)) throw new SWCException(new SWCError.RepeatOnInvalidOctant(i));
                        childId = serialChildren[Octant.negXOrZ(oct)];
                    }
                    case Level0Op.COPY_CORNER_NEG_Z -> {
                        if (!Octant.hasNegXAndZ(oct)) throw new SWCException(new SWCError.RepeatOnInvalidOctant(i));
                        childId = serialChildren[Octant.negZ(oct)];
                    }
                    case Level0Op.COPY_NEG_Y -> {
                        if (!Octant.hasNegY(oct)) throw new SWCException(new SWCError.RepeatNegYOnBottomLayer(i));
                        childId = serialChildren[Octant.negY(oct)];
                    }
                    case Level0Op.AIR -> childId = 0;
                    case Level0Op.PREDICT_FROM_NEG_Y -> {
                        if (!Octant.hasNegY(oct)) throw new SWCException(new SWCError.RepeatNegYOnBottomLayer(i));
                        childId = predictor.predictFromNegY(serialChildren[Octant.negY(oct)]);
                        if (childId == 0) throw new SWCException(new SWCError.SymbolOutOfBounds(op, Level0Op.COUNT));
                    }
                    case Level0Op.PREDICT_FROM_NEG_X_OR_Z -> {
                        if (!Octant.hasNegXOrZ(oct)) throw new SWCException(new SWCError.RepeatOnInvalidOctant(i));
                        childId = predictor.predictFromNegXOrZ(serialChildren[Octant.negXOrZ(oct)]);
                        if (childId == 0) throw new SWCException(new SWCError.SymbolOutOfBounds(op, Level0Op.COUNT));
                    }
                    case Level0Op.SOLID_LEAF -> {
                        if (leafCursor >= leafPayloads.length) throw new SWCException(new SWCError.UnexpectedEof());
                        childId = leafPayloads[leafCursor++] + 1;
                    }
                    default -> throw new SWCException(new SWCError.SymbolOutOfBounds(op, Level0Op.COUNT));
                }
                serialChildren[i] = childId;
                leafChildren[base + i] = childId;
                predictor.observe(oct, childId, serialChildren);
            }
        }
        if (!dec.verifyChecksum()) throw new SWCException(new SWCError.RansChecksumMismatch());
        if (leafCursor != leafPayloads.length) throw new SWCException(new SWCError.UnexpectedEof());
        return new DecodedLevel0(numBranches, numShared, leafChildren);
    }

    public static DecodedUpperLevel decodeUpperLevel(byte[] slice, int numBlockIds,
                                                     int numChildBranches, int numChildShared) {
        var r = new BitReader(new ByteArrayInputStream(slice), 16384);
        int[] hdr = readHeader(r);
        int numBranches = hdr[0], numShared = hdr[1];

        if (numBranches == 0) {
            if (numChildShared != numChildBranches)
                throw new SWCException(new SWCError.UniqueBranchMismatch(0, numChildBranches - numChildShared));
            return new DecodedUpperLevel(0, 0, new int[0]);
        }

        RansTable[] tables = readContextTables(r, UpperLevelContext.COUNT, UpperLevelOp.COUNT);
        int opLen = r.readVarInt();
        byte[] opBytes = r.readByteArray(opLen, RangeANS.MAX_STREAM_BYTES);
        int[] leafPayloads = RangeANS.readPayload(r, Math.max(0, numBlockIds - 1), numBranches * 8);
        int[] branchPayloads = RangeANS.readPayload(r, numChildShared, numBranches * 8);

        int[] childRefs = new int[numBranches * 8];
        int uniqueCursor = numChildShared, leafCursor = 0, branchCursor = 0;

        RansDecoder dec = RansDecoder.create(opBytes);
        for (int b = 0; b < numBranches; b++) {
            int base = b << 3;
            for (int i = 0; i < 8; i++) {
                int oct = Octant.fromIndex(i);
                int ctx = UpperLevelContext.ofLevelChildRefs(oct, childRefs, base);
                int op = dec.decodeNext(tables[ctx]);
                if (op < 0) throw new SWCException(new SWCError.UnexpectedEof());

                int ref;
                switch (op) {
                    case UpperLevelOp.COPY_NEG_X_OR_Z -> {
                        if (!Octant.hasNegXOrZ(oct)) throw new SWCException(new SWCError.RepeatOnInvalidOctant(i));
                        ref = childRefs[base + Octant.negXOrZ(oct)];
                    }
                    case UpperLevelOp.COPY_CORNER_NEG_Z -> {
                        if (!Octant.hasNegXAndZ(oct)) throw new SWCException(new SWCError.RepeatOnInvalidOctant(i));
                        ref = childRefs[base + Octant.negZ(oct)];
                    }
                    case UpperLevelOp.COPY_NEG_Y -> {
                        if (!Octant.hasNegY(oct)) throw new SWCException(new SWCError.RepeatNegYOnBottomLayer(i));
                        ref = childRefs[base + Octant.negY(oct)];
                    }
                    case UpperLevelOp.UNIQUE_BRANCH -> {
                        if (uniqueCursor >= numChildBranches)
                            throw new SWCException(new SWCError.UniqueBranchUnderflow());
                        ref = LevelChildRef.branch(uniqueCursor++);
                    }
                    case UpperLevelOp.AIR -> ref = LevelChildRef.AIR;
                    case UpperLevelOp.SOLID_LEAF -> {
                        if (leafCursor >= leafPayloads.length) throw new SWCException(new SWCError.UnexpectedEof());
                        ref = LevelChildRef.leaf(leafPayloads[leafCursor++] + 1);
                    }
                    case UpperLevelOp.SHARED_BRANCH -> {
                        if (branchCursor >= branchPayloads.length) throw new SWCException(new SWCError.UnexpectedEof());
                        int idx = branchPayloads[branchCursor++];
                        if (idx < 0 || idx >= numChildShared)
                            throw new SWCException(new SWCError.SymbolOutOfBounds(idx, numChildShared));
                        ref = LevelChildRef.branch(idx);
                    }
                    default -> throw new SWCException(new SWCError.SymbolOutOfBounds(op, UpperLevelOp.COUNT));
                }
                childRefs[base + i] = ref;
            }
        }
        if (!dec.verifyChecksum()) throw new SWCException(new SWCError.RansChecksumMismatch());
        if (uniqueCursor != numChildBranches)
            throw new SWCException(new SWCError.UniqueBranchMismatch(uniqueCursor - numChildShared, numChildBranches - numChildShared));
        if (leafCursor != leafPayloads.length || branchCursor != branchPayloads.length)
            throw new SWCException(new SWCError.UnexpectedEof());
        return new DecodedUpperLevel(numBranches, numShared, childRefs);
    }

    public static DecodedChunkRoots decodeChunkRoots(byte[] slice, int numBlockIds,
                                                     int numTopBranches, int numTopShared, int numChunks) {
        var r = new BitReader(new ByteArrayInputStream(slice), 16384);
        RansTable[] tables = readContextTables(r, ChunkRootContext.COUNT, ChunkRootOp.COUNT);
        int opLen = r.readVarInt();
        byte[] opBytes = r.readByteArray(opLen, RangeANS.MAX_STREAM_BYTES);
        int[] leafPayloads = RangeANS.readPayload(r, Math.max(0, numBlockIds - 1), numChunks);
        int[] branchPayloads = RangeANS.readPayload(r, numTopShared, numChunks);

        int[] rootRefs = new int[numChunks];
        int uniqueCursor = numTopShared, leafCursor = 0, branchCursor = 0;
        int prevCtx = 0;

        RansDecoder dec = RansDecoder.create(opBytes);
        for (int c = 0; c < numChunks; c++) {
            int op = dec.decodeNext(tables[prevCtx]);
            if (op < 0) throw new SWCException(new SWCError.UnexpectedEof());

            switch (op) {
                case ChunkRootOp.UNIQUE_BRANCH -> {
                    if (uniqueCursor >= numTopBranches) throw new SWCException(new SWCError.UniqueBranchUnderflow());
                    rootRefs[c] = LevelChildRef.branch(uniqueCursor++);
                }
                case ChunkRootOp.SOLID_LEAF -> {
                    if (leafCursor >= leafPayloads.length) throw new SWCException(new SWCError.UnexpectedEof());
                    rootRefs[c] = LevelChildRef.leaf(leafPayloads[leafCursor++] + 1);
                }
                case ChunkRootOp.SHARED_BRANCH -> {
                    if (branchCursor >= branchPayloads.length) throw new SWCException(new SWCError.UnexpectedEof());
                    int idx = branchPayloads[branchCursor++];
                    if (idx < 0 || idx >= numTopShared)
                        throw new SWCException(new SWCError.SymbolOutOfBounds(idx, numTopShared));
                    rootRefs[c] = LevelChildRef.branch(idx);
                }
                default -> throw new SWCException(new SWCError.SymbolOutOfBounds(op, ChunkRootOp.COUNT));
            }
            prevCtx = op + 1;
        }
        if (!dec.verifyChecksum()) throw new SWCException(new SWCError.RansChecksumMismatch());
        if (uniqueCursor != numTopBranches)
            throw new SWCException(new SWCError.UniqueBranchMismatch(uniqueCursor - numTopShared, numTopBranches - numTopShared));
        if (leafCursor != leafPayloads.length || branchCursor != branchPayloads.length)
            throw new SWCException(new SWCError.UnexpectedEof());
        return new DecodedChunkRoots(rootRefs);
    }

    public static AllocatedLevel insertLevel0(DecodedLevel0 dec, SVDAG dag, int[] tempChildren) {
        int n = dec.numBranches;
        if (n == 0) return new AllocatedLevel(new int[0], 0);
        int[] handles = new int[n];
        for (int b = 0; b < n; b++) {
            int base = b << 3;
            for (int i = 0; i < 8; i++) tempChildren[i] = NodeHandle.leaf(dec.leafChildren[base + i]);
            handles[b] = dag.insertBranchUnchecked(tempChildren);
        }
        return new AllocatedLevel(handles, dec.numShared);
    }

    public static AllocatedLevel insertUpperLevel(DecodedUpperLevel dec, AllocatedLevel childLevel,
                                                  SVDAG dag, int[] tempChildren) {
        int n = dec.numBranches;
        if (n == 0) return new AllocatedLevel(new int[0], 0);
        int[] handles = new int[n];
        for (int b = 0; b < n; b++) {
            int base = b << 3;
            for (int i = 0; i < 8; i++) {
                int ref = dec.childRefs[base + i];
                tempChildren[i] = LevelChildRef.isLeaf(ref)
                        ? NodeHandle.leaf(LevelChildRef.leafSerialId(ref))
                        : childLevel.handles[LevelChildRef.branchLocalId(ref)];
            }
            handles[b] = dag.insertBranchUnchecked(tempChildren);
        }
        return new AllocatedLevel(handles, dec.numShared);
    }

    public static int[] resolveChunkRoots(DecodedChunkRoots roots, AllocatedLevel topLevel) {
        int[] out = new int[roots.rootRefs.length];
        for (int c = 0; c < roots.rootRefs.length; c++) {
            int ref = roots.rootRefs[c];
            out[c] = LevelChildRef.isLeaf(ref)
                    ? NodeHandle.leaf(LevelChildRef.leafSerialId(ref))
                    : topLevel.handles[LevelChildRef.branchLocalId(ref)];
        }
        return out;
    }

    public static final class DecodedLevel0 {
        public final int numBranches, numShared;
        public final int[] leafChildren;

        DecodedLevel0(int nb, int ns, int[] lc) {
            numBranches = nb;
            numShared = ns;
            leafChildren = lc;
        }
    }

    public static final class DecodedUpperLevel {
        public final int numBranches, numShared;
        public final int[] childRefs;

        DecodedUpperLevel(int nb, int ns, int[] cr) {
            numBranches = nb;
            numShared = ns;
            childRefs = cr;
        }
    }

    public static final class DecodedChunkRoots {
        public final int[] rootRefs;

        DecodedChunkRoots(int[] rr) {
            rootRefs = rr;
        }
    }

    public static final class AllocatedLevel {
        public final int[] handles;
        public final int numShared;

        AllocatedLevel(int[] handles, int numShared) {
            this.handles = handles;
            this.numShared = numShared;
        }
    }
}