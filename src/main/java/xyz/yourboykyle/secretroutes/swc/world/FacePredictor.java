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

import xyz.yourboykyle.secretroutes.swc.dag.Octant;

// Note everything is translated from another programming language
public final class FacePredictor {
    private final int[] predXZ;
    private final int[] predY;

    public FacePredictor(int numBlockIds) {
        this.predXZ = new int[numBlockIds];
        this.predY = new int[numBlockIds];
    }

    public int predictFromNegXOrZ(int neighbor) {
        return predXZ[neighbor];
    }

    public int predictFromNegY(int neighbor) {
        return predY[neighbor];
    }

    public void observe(int octant, int child, int[] serialChildren) {
        if (child == 0) return;
        if (Octant.hasNegX(octant)) {
            int xId = serialChildren[Octant.negX(octant)];
            if (child != xId) predXZ[xId] = child;
        }
        if (Octant.hasNegZ(octant)) {
            int zId = serialChildren[Octant.negZ(octant)];
            if (child != zId) predXZ[zId] = child;
        }
        if (Octant.hasNegY(octant)) {
            int yId = serialChildren[Octant.negY(octant)];
            if (child != yId) predY[yId] = child;
        }
    }
}
