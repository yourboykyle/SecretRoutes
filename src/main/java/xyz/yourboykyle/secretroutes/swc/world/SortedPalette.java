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

import java.util.ArrayList;
import java.util.Arrays;

// Note everything is translated from another programming language
public final class SortedPalette {
    public final BlockStateSWC[] sortedStates;
    private final int[] worldToSerial;

    SortedPalette(BlockStateSWC[] sortedStates, int[] worldToSerial) {
        this.sortedStates = sortedStates;
        this.worldToSerial = worldToSerial;
    }

    public static SortedPalette build(boolean[] activeFlags, StateLookup stateOf, IdLookup idOf) {
        var buf = new ArrayList<BlockStateSWC>();
        for (int id = 1; id < activeFlags.length; id++) if (activeFlags[id]) buf.add(stateOf.stateOf(id));
        BlockStateSWC[] sorted = buf.toArray(new BlockStateSWC[0]);
        Arrays.sort(sorted);

        int[] remap = new int[activeFlags.length];
        for (int i = 0; i < sorted.length; i++) remap[idOf.idOf(sorted[i])] = i + 1;
        return new SortedPalette(sorted, remap);
    }

    public int numBlockIds() {
        return sortedStates.length + 1;
    }

    public int remap(int worldId) {
        return worldToSerial[worldId];
    }

    public interface IdLookup {
        int idOf(BlockStateSWC s);
    }

    public interface StateLookup {
        BlockStateSWC stateOf(int worldId);
    }
}
