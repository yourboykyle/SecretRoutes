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

package xyz.yourboykyle.secretroutes.swc.io;

import java.util.Arrays;

// Note everything is translated from another programming language
public final class RansEncoder {
    private static final long RANS_L = RangeANS.RANS_L;

    private long x = RANS_L;
    private short[] words;
    private int wordCount = 0;

    public RansEncoder(int expectedSymbols) {
        int cap = Math.max(64, expectedSymbols >>> 1);
        this.words = new short[cap];
    }

    public void put(RansTable t, int symbol) {
        int f = t.freq[symbol];
        int c = t.cumFreq[symbol];
        long xMax = ((RANS_L >>> RansTable.PROB_BITS) << 16) * f;
        if (x >= xMax) {
            if (wordCount == words.length) words = Arrays.copyOf(words, words.length * 2);
            words[wordCount++] = (short) (x & 0xffffL);
            x >>>= 16;
        }
        x = ((x / f) << RansTable.PROB_BITS) + (x % f) + c;
    }

    public byte[] finish() {
        byte[] out = new byte[4 + wordCount * 2];
        out[0] = (byte) (x >>> 24);
        out[1] = (byte) (x >>> 16);
        out[2] = (byte) (x >>> 8);
        out[3] = (byte) x;
        int pos = 4;
        for (int w = wordCount - 1; w >= 0; w--) {
            int v = words[w] & 0xffff;
            out[pos++] = (byte) (v >>> 8);
            out[pos++] = (byte) v;
        }
        return out;
    }
}
