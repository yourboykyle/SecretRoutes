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

// Note everything is translated from another programming language
public final class ChunkOctree {
    public final int maxDepth;
    public final SVDAG dag;
    private final int[] pathNodes;
    private final int[] pathOctants;
    private final int[] tempChildren = new int[8];
    private int rootHandle;

    public ChunkOctree(int maxDepth, SVDAG dag) {
        this.maxDepth = maxDepth;
        this.dag = dag;
        this.rootHandle = NodeHandle.leaf(0);
        this.pathNodes = new int[maxDepth];
        this.pathOctants = new int[maxDepth];
    }

    public int rootHandle() {
        return rootHandle;
    }

    public void setRootHandle(int h) {
        this.rootHandle = h;
    }

    public int getBlock(int x, int y, int z) {
        int curr = rootHandle;
        int shift = maxDepth - 1;
        while (true) {
            if (NodeHandle.isLeaf(curr)) {
                return NodeHandle.leafBlockId(curr);
            } else if (shift < 0) {
                throw new SWCException(new SWCError.BranchAtMaxDepth());
            } else {
                curr = dag.getChild(curr, Octant.fromCoords(x, y, z, shift));
                shift--;
            }
        }
    }

    public void setBlock(int x, int y, int z, int blockId) {
        setSubtreeAt(x, y, z, maxDepth, NodeHandle.leaf(blockId));
    }

    public void setUniform(int blockId) {
        dag.decRef(rootHandle);
        rootHandle = NodeHandle.leaf(blockId);
    }

    public void setBulk16(int[] blocks) {
        int newRoot = buildSubtree16(blocks, 0, 0, 0, 8);
        dag.decRef(rootHandle);
        rootHandle = newRoot;
    }

    public void setSubchunk16(int localSx, int localSy, int localSz, int[] blocks) {
        int subRoot = buildSubtree16(blocks, 0, 0, 0, 8);
        setSubtreeAt(localSx, localSy, localSz, maxDepth - 4, subRoot);
    }

    public void setUniformSubchunk16(int localSx, int localSy, int localSz, int blockId) {
        setSubtreeAt(localSx, localSy, localSz, maxDepth - 4, NodeHandle.leaf(blockId));
    }

    private void setSubtreeAt(int lx, int ly, int lz, int steps, int newSubtree) {
        if (steps == 0) {
            dag.decRef(rootHandle);
            rootHandle = newSubtree;
            return;
        }

        int curr = rootHandle;
        int d = 0;
        boolean unchanged = false;

        while (d < steps && !unchanged) {
            int octant = Octant.fromCoords(lx, ly, lz, steps - 1 - d);
            pathNodes[d] = curr;
            pathOctants[d] = octant;

            if (NodeHandle.isLeaf(curr) && curr == newSubtree) {
                unchanged = true;
            } else if (NodeHandle.isBranch(curr)) {
                curr = dag.getChild(curr, octant);
            }
            d++;
        }

        if (unchanged || curr == newSubtree) {
            dag.decRef(newSubtree);
            return;
        }

        int newChild = newSubtree;
        d = steps - 1;
        while (d >= 0) {
            int parent = pathNodes[d];
            if (NodeHandle.isLeaf(parent)) {
                int leaf = parent;
                for (int i = 0; i < 8; i++) tempChildren[i] = leaf;
            } else {
                dag.getChildren(parent, tempChildren);
            }
            tempChildren[pathOctants[d]] = newChild;
            int next = dag.getOrCreateBranch(tempChildren);
            dag.decRef(newChild);
            newChild = next;
            d--;
        }

        dag.decRef(rootHandle);
        rootHandle = newChild;
    }

    private int buildSubtree16(int[] blocks, int x0, int y0, int z0, int half) {
        if (half == 1) {
            int row00 = (y0 << 8) | (z0 << 4) | x0;
            int row01 = (y0 << 8) | ((z0 + 1) << 4) | x0;
            int row10 = ((y0 + 1) << 8) | (z0 << 4) | x0;
            int row11 = ((y0 + 1) << 8) | ((z0 + 1) << 4) | x0;

            int b0 = blocks[row00];
            int b1 = blocks[row00 + 1];
            int b2 = blocks[row01];
            int b3 = blocks[row01 + 1];
            int b4 = blocks[row10];
            int b5 = blocks[row10 + 1];
            int b6 = blocks[row11];
            int b7 = blocks[row11 + 1];

            if (b1 == b0 && b2 == b0 && b3 == b0 && b4 == b0 &&
                    b5 == b0 && b6 == b0 && b7 == b0) {
                return NodeHandle.leaf(b0);
            }
            return dag.getOrCreateBranch(
                    NodeHandle.leaf(b0), NodeHandle.leaf(b1),
                    NodeHandle.leaf(b2), NodeHandle.leaf(b3),
                    NodeHandle.leaf(b4), NodeHandle.leaf(b5),
                    NodeHandle.leaf(b6), NodeHandle.leaf(b7));
        }

        int next = half >>> 1;
        int c0 = buildSubtree16(blocks, x0, y0, z0, next);
        int c1 = buildSubtree16(blocks, x0 + half, y0, z0, next);
        int c2 = buildSubtree16(blocks, x0, y0, z0 + half, next);
        int c3 = buildSubtree16(blocks, x0 + half, y0, z0 + half, next);
        int c4 = buildSubtree16(blocks, x0, y0 + half, z0, next);
        int c5 = buildSubtree16(blocks, x0 + half, y0 + half, z0, next);
        int c6 = buildSubtree16(blocks, x0, y0 + half, z0 + half, next);
        int c7 = buildSubtree16(blocks, x0 + half, y0 + half, z0 + half, next);

        if (NodeHandle.isLeaf(c0) && c1 == c0 && c2 == c0 && c3 == c0 &&
                c4 == c0 && c5 == c0 && c6 == c0 && c7 == c0) {
            return c0;
        }

        int branch = dag.getOrCreateBranch(c0, c1, c2, c3, c4, c5, c6, c7);
        dag.decRef(c0);
        dag.decRef(c1);
        dag.decRef(c2);
        dag.decRef(c3);
        dag.decRef(c4);
        dag.decRef(c5);
        dag.decRef(c6);
        dag.decRef(c7);
        return branch;
    }
}