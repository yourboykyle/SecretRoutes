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

package xyz.yourboykyle.secretroutes.swc.op;

import xyz.yourboykyle.secretroutes.swc.dag.LevelChildRef;
import xyz.yourboykyle.secretroutes.swc.dag.NodeHandle;
import xyz.yourboykyle.secretroutes.swc.dag.Octant;

// Note everything is translated from another programming language
public final class UpperLevelContext {
    public static final int COUNT = 15;
    public static final int AIR_LEAF = NodeHandle.leaf(0);

    private UpperLevelContext() {
    }

    public static int ofNodeHandles(int octant, int[] children) {
        int i = octant;
        if (i == 0) return 0;
        if (i == 1 || i == 2) {
            int negXZ = children[0];
            if (negXZ == AIR_LEAF) return 1;
            return NodeHandle.isLeaf(negXZ) ? 2 : 3;
        }
        if (i == 3) return children[2] == children[1] ? 4 : 5;
        if (i == 4) {
            int negY = children[0];
            if (negY == AIR_LEAF) return 6;
            return NodeHandle.isLeaf(negY) ? 7 : 8;
        }
        int negXZ = children[Octant.negXOrZ(octant)];
        int negY = children[i - 4];
        if (negXZ == negY) {
            if (negXZ == AIR_LEAF) return 9;
            return NodeHandle.isLeaf(negXZ) ? 10 : 11;
        }
        if (negXZ == AIR_LEAF) return 12;
        if (negY == AIR_LEAF) return 13;
        return 14;
    }

    public static int ofLevelChildRefs(int octant, int[] children, int base) {
        int i = octant;
        if (i == 0) return 0;
        if (i == 1 || i == 2) {
            int negXZ = children[base];
            if (LevelChildRef.isAir(negXZ)) return 1;
            return LevelChildRef.isLeaf(negXZ) ? 2 : 3;
        }
        if (i == 3) return children[base + 2] == children[base + 1] ? 4 : 5;
        if (i == 4) {
            int negY = children[base];
            if (LevelChildRef.isAir(negY)) return 6;
            return LevelChildRef.isLeaf(negY) ? 7 : 8;
        }
        int negXZ = children[base + Octant.negXOrZ(octant)];
        int negY = children[base + i - 4];
        if (negXZ == negY) {
            if (LevelChildRef.isAir(negXZ)) return 9;
            return LevelChildRef.isLeaf(negXZ) ? 10 : 11;
        }
        if (LevelChildRef.isAir(negXZ)) return 12;
        if (LevelChildRef.isAir(negY)) return 13;
        return 14;
    }
}
