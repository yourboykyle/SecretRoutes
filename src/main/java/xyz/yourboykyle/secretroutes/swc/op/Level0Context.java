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

import xyz.yourboykyle.secretroutes.swc.dag.Octant;

// Note everything is translated from another programming language
public final class Level0Context {
    public static final int COUNT = 12;

    private Level0Context() {
    }

    public static int of(int octant, int[] serialChildren) {
        int i = octant;
        if (i == 0) return 0;
        if (i == 1 || i == 2) return serialChildren[0] == 0 ? 1 : 2;
        if (i == 3) return serialChildren[2] == serialChildren[1] ? 3 : 4;
        if (i == 4) return serialChildren[0] == 0 ? 5 : 6;

        int negXZ = serialChildren[Octant.negXOrZ(octant)];
        int negY = serialChildren[i - 4];
        if (negXZ == negY) return negXZ == 0 ? 7 : 8;
        if (negXZ == 0) return 9;
        if (negY == 0) return 10;
        return 11;
    }
}
