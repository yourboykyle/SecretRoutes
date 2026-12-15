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

import xyz.yourboykyle.secretroutes.swc.error.SWCError;
import xyz.yourboykyle.secretroutes.swc.error.SWCException;
import xyz.yourboykyle.secretroutes.swc.io.BitReader;
import xyz.yourboykyle.secretroutes.swc.io.BitWriter;

import java.util.ArrayList;
import java.util.List;

// Note everything is translated from another programming language
public final class ChunkGridCodec {
    public static final long MAX_GRID_CELLS = 16_000_000L;

    private ChunkGridCodec() {
    }

    public static void write(BitWriter w, ChunkGridLayout layout) {
        ChunkBounds b = layout.bounds;
        w.writeSignedVarInt(b.minX());
        w.writeSignedVarInt(b.minY());
        w.writeSignedVarInt(b.minZ());
        w.writeVarInt(b.sizeX());
        w.writeVarInt(b.sizeY());
        w.writeVarInt(b.sizeZ());

        for (int x = b.minX(); x <= b.maxX(); x++)
            for (int y = b.minY(); y <= b.maxY(); y++)
                for (int z = b.minZ(); z <= b.maxZ(); z++)
                    w.writeBits(layout.chunks.containsKey(new ChunkPosSWC(x, y, z)) ? 1 : 0, 1);
    }

    public static ChunkPosSWC[] read(BitReader r) {
        int minX = r.readSignedVarInt();
        int minY = r.readSignedVarInt();
        int minZ = r.readSignedVarInt();
        int sx = r.readVarInt();
        int sy = r.readVarInt();
        int sz = r.readVarInt();

        boolean valid = sx > 0 && sy > 0 && sz > 0
                && (long) minX + sx <= Integer.MAX_VALUE
                && (long) minY + sy <= Integer.MAX_VALUE
                && (long) minZ + sz <= Integer.MAX_VALUE
                && (long) sx * sy <= MAX_GRID_CELLS
                && (long) sx * sy * sz <= MAX_GRID_CELLS;
        if (!valid) throw new SWCException(new SWCError.InvalidChunkBounds(sx, sy, sz));

        List<ChunkPosSWC> active = new ArrayList<>();
        for (int x = minX; x < minX + sx; x++)
            for (int y = minY; y < minY + sy; y++)
                for (int z = minZ; z < minZ + sz; z++)
                    if (r.readBitsChecked(1) == 1) active.add(new ChunkPosSWC(x, y, z));
        return active.toArray(new ChunkPosSWC[0]);
    }
}
