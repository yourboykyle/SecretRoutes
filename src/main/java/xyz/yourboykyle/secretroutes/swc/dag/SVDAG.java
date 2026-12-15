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

import java.util.Arrays;

// Note everything is translated from another programming language
public final class SVDAG {
    private int capacity;
    private int[] pool;
    private int[] refCounts;
    private int nextSlot = 0;
    private int freeListHead = -1;

    private int hashCapacity;
    private int hashMask;
    private int[] hashTable;
    private boolean hashTableDirty = false;

    public SVDAG() {
        this(65536);
    }

    public SVDAG(int initialCapacityBranches) {
        this.capacity = Math.max(16, initialCapacityBranches);
        this.pool = new int[capacity * 8];
        this.refCounts = new int[capacity];
        this.hashCapacity = nextPowerOfTwo(capacity * 2);
        this.hashMask = hashCapacity - 1;
        this.hashTable = new int[hashCapacity];
        Arrays.fill(hashTable, -1);
    }

    private static int hashChildren(int c0, int c1, int c2, int c3,
                                    int c4, int c5, int c6, int c7) {
        int h = c0 * 31 + c1;
        h = h * 31 + c2;
        h = h * 31 + c3;
        h = h * 31 + c4;
        h = h * 31 + c5;
        h = h * 31 + c6;
        h = h * 31 + c7;
        return h ^ (h >>> 16);
    }

    private static int nextPowerOfTwo(int n) {
        if (n <= 16) return 16;
        return 1 << (32 - Integer.numberOfLeadingZeros(n - 1));
    }

    public int allocatedSlots() {
        return nextSlot;
    }

    public void clear() {
        nextSlot = 0;
        freeListHead = -1;
        hashTableDirty = true;
    }

    private int hashSlot(int slot) {
        int base = slot << 3;
        return hashChildren(pool[base], pool[base + 1], pool[base + 2], pool[base + 3],
                pool[base + 4], pool[base + 5], pool[base + 6], pool[base + 7]);
    }

    private void rebuildHashTable() {
        int targetCap = nextPowerOfTwo(Math.max(hashCapacity, capacity * 2));
        int[] newTable = new int[targetCap];
        Arrays.fill(newTable, -1);
        int newMask = targetCap - 1;

        for (int s = 0; s < nextSlot; s++) {
            if (refCounts[s] > 0) {
                int h = hashSlot(s);
                int pos = h & newMask;
                while (newTable[pos] != -1) pos = (pos + 1) & newMask;
                newTable[pos] = s;
            }
        }
        hashCapacity = targetCap;
        hashMask = newMask;
        hashTable = newTable;
        hashTableDirty = false;
    }

    private void rehash(int newHashCap) {
        int[] newTable = new int[newHashCap];
        Arrays.fill(newTable, -1);
        int newMask = newHashCap - 1;

        for (int i = 0; i < hashCapacity; i++) {
            int slot = hashTable[i];
            if (slot == -1) continue;
            int h = hashSlot(slot);
            int pos = h & newMask;
            while (newTable[pos] != -1) pos = (pos + 1) & newMask;
            newTable[pos] = slot;
        }
        hashCapacity = newHashCap;
        hashMask = newMask;
        hashTable = newTable;
    }

    private void grow() {
        int newCap = capacity * 2;
        pool = Arrays.copyOf(pool, newCap * 8);
        refCounts = Arrays.copyOf(refCounts, newCap);
        capacity = newCap;
        if (!hashTableDirty && capacity * 2 > hashCapacity) rehash(hashCapacity * 2);
    }

    public int getChild(int branch, int octant) {
        int slot = NodeHandle.branchSlot(branch);
        return pool[(slot << 3) + octant];
    }

    public void getChildren(int branch, int[] out) {
        int base = NodeHandle.branchSlot(branch) << 3;
        System.arraycopy(pool, base, out, 0, 8);
    }

    public void incRefBranch(int branch) {
        refCounts[NodeHandle.branchSlot(branch)]++;
    }

    public void incRef(int handle) {
        if (NodeHandle.isBranch(handle)) incRefBranch(handle);
    }

    public void decRef(int handle) {
        if (NodeHandle.isBranch(handle)) decRefBranch(handle);
    }

    private void decRefBranch(int branch) {
        int slot = NodeHandle.branchSlot(branch);
        refCounts[slot]--;
        if (refCounts[slot] == 0) {
            int base = slot << 3;
            if (!hashTableDirty) removeFromHashTable(slot, base);

            for (int i = 0; i < 8; i++) {
                decRef(pool[base + i]);
            }
            pool[base] = freeListHead;
            freeListHead = slot;
        }
    }

    private void removeFromHashTable(int slot, int base) {
        int h = hashChildren(pool[base], pool[base + 1], pool[base + 2], pool[base + 3],
                pool[base + 4], pool[base + 5], pool[base + 6], pool[base + 7]);
        int pos = h & hashMask;
        while (hashTable[pos] != slot && hashTable[pos] != -1) {
            pos = (pos + 1) & hashMask;
        }
        if (hashTable[pos] == slot) {
            int emptyPos = pos;
            int scanPos = (pos + 1) & hashMask;
            while (hashTable[scanPos] != -1) {
                int s = hashTable[scanPos];
                int sh = hashSlot(s) & hashMask;
                if ((emptyPos <= scanPos && (sh <= emptyPos || sh > scanPos)) ||
                        (emptyPos > scanPos && (sh <= emptyPos && sh > scanPos))) {
                    hashTable[emptyPos] = s;
                    emptyPos = scanPos;
                }
                scanPos = (scanPos + 1) & hashMask;
            }
            hashTable[emptyPos] = -1;
        }
    }

    public int insertBranchUnchecked(int[] children) {
        int c0 = children[0], c1 = children[1], c2 = children[2], c3 = children[3];
        int c4 = children[4], c5 = children[5], c6 = children[6], c7 = children[7];

        if (NodeHandle.isLeaf(c0) && c1 == c0 && c2 == c0 && c3 == c0 &&
                c4 == c0 && c5 == c0 && c6 == c0 && c7 == c0) {
            return c0;
        }

        hashTableDirty = true;
        int slot;
        if (freeListHead == -1) {
            if (nextSlot >= capacity) grow();
            slot = nextSlot++;
        } else {
            slot = freeListHead;
            freeListHead = pool[slot << 3];
        }

        int base = slot << 3;
        pool[base] = c0;
        incRef(c0);
        pool[base + 1] = c1;
        incRef(c1);
        pool[base + 2] = c2;
        incRef(c2);
        pool[base + 3] = c3;
        incRef(c3);
        pool[base + 4] = c4;
        incRef(c4);
        pool[base + 5] = c5;
        incRef(c5);
        pool[base + 6] = c6;
        incRef(c6);
        pool[base + 7] = c7;
        incRef(c7);

        refCounts[slot] = 1;
        return NodeHandle.branch(slot);
    }

    public int getOrCreateBranch(int[] children) {
        return getOrCreateBranch(children[0], children[1], children[2], children[3],
                children[4], children[5], children[6], children[7]);
    }

    public int getOrCreateBranch(int h0, int h1, int h2, int h3,
                                 int h4, int h5, int h6, int h7) {
        int c0 = h0, c1 = h1, c2 = h2, c3 = h3, c4 = h4, c5 = h5, c6 = h6, c7 = h7;

        if (NodeHandle.isLeaf(h0) && c1 == c0 && c2 == c0 && c3 == c0 &&
                c4 == c0 && c5 == c0 && c6 == c0 && c7 == c0) {
            return h0;
        }

        if (hashTableDirty) rebuildHashTable();

        int h = hashChildren(c0, c1, c2, c3, c4, c5, c6, c7);
        int pos = h & hashMask;
        while (hashTable[pos] != -1) {
            int existingSlot = hashTable[pos];
            int base = existingSlot << 3;
            if (pool[base] == c0 && pool[base + 1] == c1 &&
                    pool[base + 2] == c2 && pool[base + 3] == c3 &&
                    pool[base + 4] == c4 && pool[base + 5] == c5 &&
                    pool[base + 6] == c6 && pool[base + 7] == c7) {
                int existingBranch = NodeHandle.branch(existingSlot);
                incRefBranch(existingBranch);
                return existingBranch;
            }
            pos = (pos + 1) & hashMask;
        }

        int slot;
        if (freeListHead == -1) {
            if (nextSlot >= capacity) {
                grow();
                pos = h & hashMask;
                while (hashTable[pos] != -1) pos = (pos + 1) & hashMask;
            }
            slot = nextSlot++;
        } else {
            slot = freeListHead;
            freeListHead = pool[slot << 3];
        }

        int base = slot << 3;
        pool[base] = c0;
        incRef(h0);
        pool[base + 1] = c1;
        incRef(h1);
        pool[base + 2] = c2;
        incRef(h2);
        pool[base + 3] = c3;
        incRef(h3);
        pool[base + 4] = c4;
        incRef(h4);
        pool[base + 5] = c5;
        incRef(h5);
        pool[base + 6] = c6;
        incRef(h6);
        pool[base + 7] = c7;
        incRef(h7);

        refCounts[slot] = 1;
        hashTable[pos] = slot;
        return NodeHandle.branch(slot);
    }
}