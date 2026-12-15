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

import java.util.Map;

// Note everything is translated from another programming language
public final class ChunkGridLayout {
    public final ChunkBounds bounds;
    public final ChunkOctree[] orderedTrees;
    final Map<ChunkPosSWC, ChunkOctree> chunks;

    ChunkGridLayout(ChunkBounds bounds, ChunkOctree[] orderedTrees,
                    Map<ChunkPosSWC, ChunkOctree> chunks) {
        this.bounds = bounds;
        this.orderedTrees = orderedTrees;
        this.chunks = chunks;
    }

    public static ChunkGridLayout from(NonEmptyChunks nonEmpty) {
        Map<ChunkPosSWC, ChunkOctree> map = nonEmpty.map;

        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (ChunkPosSWC pos : map.keySet()) {
            if (pos.x() < minX) minX = pos.x();
            if (pos.x() > maxX) maxX = pos.x();
            if (pos.y() < minY) minY = pos.y();
            if (pos.y() > maxY) maxY = pos.y();
            if (pos.z() < minZ) minZ = pos.z();
            if (pos.z() > maxZ) maxZ = pos.z();
        }
        ChunkBounds bounds = new ChunkBounds(minX, minY, minZ, maxX, maxY, maxZ);

        ChunkOctree[] orderedTrees = new ChunkOctree[map.size()];
        int idx = 0;
        for (int x = bounds.minX(); x <= bounds.maxX(); x++)
            for (int y = bounds.minY(); y <= bounds.maxY(); y++)
                for (int z = bounds.minZ(); z <= bounds.maxZ(); z++) {
                    ChunkOctree tree = map.get(new ChunkPosSWC(x, y, z));
                    if (tree != null) orderedTrees[idx++] = tree;
                }

        return new ChunkGridLayout(bounds, orderedTrees, map);
    }
}