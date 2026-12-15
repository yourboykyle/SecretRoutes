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
import xyz.yourboykyle.secretroutes.swc.io.BitWriter;
import xyz.yourboykyle.secretroutes.swc.io.RangeANS;
import xyz.yourboykyle.secretroutes.swc.io.RansTable;
import xyz.yourboykyle.secretroutes.swc.op.*;
import xyz.yourboykyle.secretroutes.swc.world.FacePredictor;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

// Note everything is translated from another programming language
public final class DAGEncoder {
    private DAGEncoder() {
    }

    private static void writeContextualOps(BitWriter w, int[] ops, int[] contexts, int[][] ctxFreqs) {
        RansTable[] tables = new RansTable[ctxFreqs.length];
        for (int c = 0; c < ctxFreqs.length; c++) {
            tables[c] = RangeANS.buildTable(ctxFreqs[c]);
            RangeANS.writeTable(w, tables[c]);
        }
        byte[] encoded = RangeANS.encodeContextual(ops, contexts, tables);
        w.writeVarInt(encoded.length);
        w.writeByteArray(encoded);
    }

    public static byte[] encodeLevel0(SVDAG dag, StratifiedDAG stratified) {
        var baos = new ByteArrayOutputStream();
        var w = new BitWriter(baos, 16384);

        int[] branches = stratified.branchesByLevel[0];
        w.writeVarInt(branches.length);
        if (branches.length > 0) {
            w.writeVarInt(stratified.numSharedByLevel[0]);

            int totalOctants = branches.length * 8;
            int[] ops = new int[totalOctants];
            int[] contexts = new int[totalOctants];
            int[][] ctxFreqs = new int[Level0Context.COUNT][Level0Op.COUNT];
            int[] leafPayloads = new int[totalOctants];
            int leafCount = 0;

            int numBlockIds = stratified.palette.numBlockIds();
            FacePredictor predictor = new FacePredictor(numBlockIds);
            int[] children = new int[8];
            int[] serialChildren = new int[8];

            int sIdx = 0;
            for (int branch : branches) {
                dag.getChildren(branch, children);
                for (int i = 0; i < 8; i++) {
                    int oct = Octant.fromIndex(i);
                    int child = children[i];
                    if (!NodeHandle.isLeaf(child)) throw new SWCException(new SWCError.BranchChildAtLevelZero());
                    int serialId = stratified.palette.remap(NodeHandle.leafBlockId(child));
                    serialChildren[i] = serialId;

                    int ctx = Level0Context.of(oct, serialChildren);
                    int op;
                    if (Octant.hasNegXOrZ(oct) && serialId == serialChildren[Octant.negXOrZ(oct)])
                        op = Level0Op.COPY_NEG_X_OR_Z;
                    else if (Octant.hasNegXAndZ(oct) && serialId == serialChildren[Octant.negZ(oct)])
                        op = Level0Op.COPY_CORNER_NEG_Z;
                    else if (Octant.hasNegY(oct) && serialId == serialChildren[Octant.negY(oct)])
                        op = Level0Op.COPY_NEG_Y;
                    else if (serialId == 0)
                        op = Level0Op.AIR;
                    else if (Octant.hasNegY(oct)
                            && predictor.predictFromNegY(serialChildren[Octant.negY(oct)]) == serialId)
                        op = Level0Op.PREDICT_FROM_NEG_Y;
                    else if (Octant.hasNegXOrZ(oct)
                            && predictor.predictFromNegXOrZ(serialChildren[Octant.negXOrZ(oct)]) == serialId)
                        op = Level0Op.PREDICT_FROM_NEG_X_OR_Z;
                    else {
                        leafPayloads[leafCount++] = serialId - 1;
                        op = Level0Op.SOLID_LEAF;
                    }

                    predictor.observe(oct, serialId, serialChildren);
                    ops[sIdx] = op;
                    contexts[sIdx] = ctx;
                    ctxFreqs[ctx][op]++;
                    sIdx++;
                }
            }

            writeContextualOps(w, ops, contexts, ctxFreqs);
            RangeANS.writePayload(w, Arrays.copyOf(leafPayloads, leafCount), Math.max(0, numBlockIds - 1));
        }
        w.flush();
        return baos.toByteArray();
    }

    public static byte[] encodeUpperLevel(SVDAG dag, int level, StratifiedDAG stratified) {
        var baos = new ByteArrayOutputStream();
        var w = new BitWriter(baos, 16384);

        int[] branches = stratified.branchesByLevel[level];
        w.writeVarInt(branches.length);
        if (branches.length > 0) {
            w.writeVarInt(stratified.numSharedByLevel[level]);

            int totalOctants = branches.length * 8;
            int[] ops = new int[totalOctants];
            int[] contexts = new int[totalOctants];
            int[][] ctxFreqs = new int[UpperLevelContext.COUNT][UpperLevelOp.COUNT];
            int[] leafPayloads = new int[totalOctants];
            int[] branchPayloads = new int[totalOctants];
            int leafCount = 0, branchCount = 0;
            int[] children = new int[8];
            int numChildShared = stratified.numSharedByLevel[level - 1];

            int sIdx = 0;
            for (int branch : branches) {
                dag.getChildren(branch, children);
                for (int i = 0; i < 8; i++) {
                    int oct = Octant.fromIndex(i);
                    int child = children[i];
                    int ctx = UpperLevelContext.ofNodeHandles(oct, children);
                    int op;
                    if (Octant.hasNegXOrZ(oct) && child == children[Octant.negXOrZ(oct)])
                        op = UpperLevelOp.COPY_NEG_X_OR_Z;
                    else if (Octant.hasNegXAndZ(oct) && child == children[Octant.negZ(oct)])
                        op = UpperLevelOp.COPY_CORNER_NEG_Z;
                    else if (Octant.hasNegY(oct) && child == children[Octant.negY(oct)])
                        op = UpperLevelOp.COPY_NEG_Y;
                    else if (NodeHandle.isLeaf(child)) {
                        int serialId = stratified.palette.remap(NodeHandle.leafBlockId(child));
                        if (serialId == 0) op = UpperLevelOp.AIR;
                        else {
                            leafPayloads[leafCount++] = serialId - 1;
                            op = UpperLevelOp.SOLID_LEAF;
                        }
                    } else {
                        int localId = stratified.localId(level - 1, child);
                        if (localId < numChildShared) {
                            branchPayloads[branchCount++] = localId;
                            op = UpperLevelOp.SHARED_BRANCH;
                        } else {
                            op = UpperLevelOp.UNIQUE_BRANCH;
                        }
                    }

                    ops[sIdx] = op;
                    contexts[sIdx] = ctx;
                    ctxFreqs[ctx][op]++;
                    sIdx++;
                }
            }

            writeContextualOps(w, ops, contexts, ctxFreqs);
            RangeANS.writePayload(w, Arrays.copyOf(leafPayloads, leafCount),
                    Math.max(0, stratified.palette.numBlockIds() - 1));
            RangeANS.writePayload(w, Arrays.copyOf(branchPayloads, branchCount), numChildShared);
        }
        w.flush();
        return baos.toByteArray();
    }

    public static byte[] encodeChunkRoots(ChunkOctree[] orderedTrees, StratifiedDAG stratified, int maxDepth) {
        var baos = new ByteArrayOutputStream();
        var w = new BitWriter(baos, 16384);

        int topLv = maxDepth - 1;
        int numTopShared = stratified.numSharedByLevel[topLv];
        int n = orderedTrees.length;

        int[] ops = new int[n];
        int[] contexts = new int[n];
        int[][] ctxFreqs = new int[ChunkRootContext.COUNT][ChunkRootOp.COUNT];
        int[] leafPayloads = new int[n];
        int[] branchPayloads = new int[n];
        int leafCount = 0, branchCount = 0;
        int prevCtx = 0;

        for (int i = 0; i < n; i++) {
            int root = orderedTrees[i].rootHandle();
            int op;
            if (NodeHandle.isLeaf(root)) {
                int serialId = stratified.palette.remap(NodeHandle.leafBlockId(root));
                if (serialId == 0) op = ChunkRootOp.SOLID_LEAF;
                else {
                    leafPayloads[leafCount++] = serialId - 1;
                    op = ChunkRootOp.SOLID_LEAF;
                }
            } else {
                int localId = stratified.localId(topLv, root);
                if (localId < numTopShared) {
                    branchPayloads[branchCount++] = localId;
                    op = ChunkRootOp.SHARED_BRANCH;
                } else op = ChunkRootOp.UNIQUE_BRANCH;
            }
            ops[i] = op;
            contexts[i] = prevCtx;
            ctxFreqs[prevCtx][op]++;
            prevCtx = op + 1;
        }

        writeContextualOps(w, ops, contexts, ctxFreqs);
        RangeANS.writePayload(w, Arrays.copyOf(leafPayloads, leafCount),
                Math.max(0, stratified.palette.numBlockIds() - 1));
        RangeANS.writePayload(w, Arrays.copyOf(branchPayloads, branchCount), numTopShared);
        w.flush();
        return baos.toByteArray();
    }
}
