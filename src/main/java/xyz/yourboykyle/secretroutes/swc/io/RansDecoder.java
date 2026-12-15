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

import xyz.yourboykyle.secretroutes.swc.error.SWCError;
import xyz.yourboykyle.secretroutes.swc.error.SWCException;

// Note everything is translated from another programming language
public final class RansDecoder {
    private static final long RANS_L = RangeANS.RANS_L;

    private final byte[] data;
    private long x;
    private int pos = 4;

    private RansDecoder(byte[] data, long x) {
        this.data = data;
        this.x = x;
    }

    public static RansDecoder create(byte[] data) {
        if (data.length < 4 || ((data.length - 4) & 1) != 0)
            throw new SWCException(new SWCError.InvalidRansState());
        long x = ((data[0] & 0xffL) << 24)
                | ((data[1] & 0xffL) << 16)
                | ((data[2] & 0xffL) << 8)
                | (data[3] & 0xffL);
        if (x < RANS_L) throw new SWCException(new SWCError.InvalidRansState());
        return new RansDecoder(data, x);
    }

    public int decodeNext(RansTable t) {
        int slot = (int) (x & RansTable.PROB_MASK);
        int sym = t.slotToSym[slot];
        x = (long) t.freq[sym] * (x >>> RansTable.PROB_BITS) + slot - t.cumFreq[sym];
        if (x < RANS_L) {
            if (pos + 2 > data.length) return -1;
            int w = ((data[pos] & 0xff) << 8) | (data[pos + 1] & 0xff);
            pos += 2;
            x = (x << 16) | w;
        }
        return sym;
    }

    public boolean verifyChecksum() {
        return x == RANS_L && pos == data.length;
    }
}
