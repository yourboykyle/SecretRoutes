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

// Note everything is translated from another programming language
public final class Octant {
    public static final int ZERO = 0;

    private Octant() {
    }

    public static int fromCoords(int x, int y, int z, int shift) {
        int ix = (x >>> shift) & 1, iy = (y >>> shift) & 1, iz = (z >>> shift) & 1;
        return ix | (iz << 1) | (iy << 2);
    }

    public static int fromIndex(int i) {
        return i & 7;
    }

    public static boolean hasNegX(int o) {
        return (o & 1) != 0;
    }

    public static boolean hasNegZ(int o) {
        return (o & 2) != 0;
    }

    public static boolean hasNegY(int o) {
        return (o & 4) != 0;
    }

    public static boolean hasNegXOrZ(int o) {
        return (o & 3) != 0;
    }

    public static boolean hasNegXAndZ(int o) {
        return (o & 3) == 3;
    }

    public static int negX(int o) {
        return o - 1;
    }

    public static int negZ(int o) {
        return o - 2;
    }

    public static int negY(int o) {
        return o - 4;
    }

    public static int negXOrZ(int o) {
        return (o & 1) != 0 ? o - 1 : o - 2;
    }
}
