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

import xyz.yourboykyle.secretroutes.swc.world.BlockStateSWC;
import xyz.yourboykyle.secretroutes.swc.world.SortedPalette;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// Note everything is translated from another programming language
public final class DAGStratifier {
    private DAGStratifier() {
    }

    public static StratifiedDAG stratify(
            SVDAG dag, int maxDepth, ChunkOctree[] orderedTrees,
            int maxWorldId, StateOf stateOf, IdOf idOf) {

        int numSlots = dag.allocatedSlots();
        List<List<Integer>> branchesAtLevel = new ArrayList<>(maxDepth);
        for (int i = 0; i < maxDepth; i++) branchesAtLevel.add(new ArrayList<>());
        int[][] freqAtLevel = new int[maxDepth][numSlots];
        boolean[] activeLeaves = new boolean[maxWorldId];

        record Frame(int handle, int level) {
        }
        var stack = new ArrayDeque<Frame>();

        for (ChunkOctree tree : orderedTrees) stack.push(new Frame(tree.rootHandle(), maxDepth - 1));

        while (!stack.isEmpty()) {
            Frame f = stack.pop();
            int h = f.handle();
            if (NodeHandle.isLeaf(h)) {
                activeLeaves[NodeHandle.leafBlockId(h)] = true;
                continue;
            }
            int slot = NodeHandle.branchSlot(h);
            int[] freqs = freqAtLevel[f.level()];
            int prev = freqs[slot];
            freqs[slot] = prev + 1;
            if (prev == 0) {
                branchesAtLevel.get(f.level()).add(h);
                for (int i = 0; i < 8; i++) {
                    stack.push(new Frame(dag.getChild(h, i), f.level() - 1));
                }
            }
        }

        SortedPalette palette = SortedPalette.build(activeLeaves, stateOf::stateOf, idOf::idOf);
        int[][] sortedBranches = new int[maxDepth][];
        int[] numShared = new int[maxDepth];
        int[][] slotToLocalId = new int[maxDepth][numSlots];

        for (int lv = maxDepth - 1; lv >= 0; lv--) {
            int[] freqs = freqAtLevel[lv];
            List<Integer> allAtLv = branchesAtLevel.get(lv);

            int sharedCount = 0;
            for (int h : allAtLv) if (freqs[NodeHandle.branchSlot(h)] >= 2) sharedCount++;
            numShared[lv] = sharedCount;

            long[] sharedKeys = new long[sharedCount];
            int sPos = 0;
            for (int h : allAtLv) {
                int slot = NodeHandle.branchSlot(h);
                int f = freqs[slot];
                if (f >= 2) sharedKeys[sPos++] = ((long) (Integer.MAX_VALUE - f) << 32) | (slot & 0xffffffffL);
            }
            Arrays.sort(sharedKeys);

            int[] combined = new int[allAtLv.size()];
            for (int i = 0; i < sharedCount; i++)
                combined[i] = NodeHandle.branch((int) (sharedKeys[i] & 0xffffffffL));

            int uPos = sharedCount;
            if (lv == maxDepth - 1) {
                for (ChunkOctree tree : orderedTrees) {
                    int root = tree.rootHandle();
                    if (NodeHandle.isBranch(root) && freqs[NodeHandle.branchSlot(root)] == 1) combined[uPos++] = root;
                }
            } else {
                for (int parent : sortedBranches[lv + 1]) {
                    for (int oct = 0; oct < 8; oct++) {
                        int child = dag.getChild(parent, oct);
                        if (NodeHandle.isBranch(child) && freqs[NodeHandle.branchSlot(child)] == 1)
                            combined[uPos++] = child;
                    }
                }
            }

            sortedBranches[lv] = combined;
            int[] ids = slotToLocalId[lv];
            for (int i = 0; i < combined.length; i++) ids[NodeHandle.branchSlot(combined[i])] = i;
        }

        return new StratifiedDAG(palette, sortedBranches, numShared, slotToLocalId);
    }

    public interface StateOf {
        BlockStateSWC stateOf(int worldId);
    }

    public interface IdOf {
        int idOf(BlockStateSWC s);
    }
}
