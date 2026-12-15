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

import java.util.Arrays;

// Note everything is translated from another programming language
public final class CanonicalHuffman {
    public static final int MAX_BITS = 20;

    private CanonicalHuffman() {
    }

    public static CodeLengths buildCodeLengths(int[] frequencies) {
        int n = frequencies.length;
        int[] lengths = new int[n];
        if (n == 0) return new CodeLengths(lengths, 1);

        int active = 0, lastActive = 0;
        for (int i = 0; i < n; i++)
            if (frequencies[i] > 0) {
                active++;
                lastActive = i;
            }
        if (active == 0) {
            lengths[0] = 1;
            return new CodeLengths(lengths, 1);
        }
        if (active == 1) {
            lengths[lastActive] = 1;
            return new CodeLengths(lengths, 1);
        }

        int totalNodes = active * 2 - 1;
        long[] nodeFreq = new long[totalNodes];
        int[] leafSym = new int[active];
        int[] left = new int[totalNodes];
        int[] right = new int[totalNodes];
        BinaryHeap heap = new BinaryHeap(nodeFreq, active);

        for (int i = 0; i < n; i++) {
            int f = frequencies[i];
            if (f > 0) {
                int id = heap.size();
                leafSym[id] = i;
                nodeFreq[id] = f;
                heap.push(id);
            }
        }

        int nextInternal = active;
        while (heap.size() > 1) {
            int a = heap.pop();
            int b = heap.pop();
            int p = nextInternal++;
            left[p] = a;
            right[p] = b;
            nodeFreq[p] = nodeFreq[a] + nodeFreq[b];
            heap.push(p);
        }

        int[] depth = new int[totalNodes];
        for (int p = totalNodes - 1; p >= active; p--) {
            int d = depth[p] + 1;
            depth[left[p]] = d;
            depth[right[p]] = d;
        }

        int maxDepth = 1;
        for (int i = 0; i < active; i++) {
            int d = Math.max(1, depth[i]);
            lengths[leafSym[i]] = d;
            if (d > maxDepth) maxDepth = d;
        }

        if (maxDepth <= MAX_BITS) return new CodeLengths(lengths, maxDepth);
        limitLengthsToMaxBits(frequencies, lengths);
        return new CodeLengths(lengths, MAX_BITS);
    }

    private static void limitLengthsToMaxBits(int[] freq, int[] rawLengths) {
        int active = 0;
        for (int f : freq) if (f > 0) active++;
        Integer[] syms = new Integer[active];
        int idx = 0;
        for (int i = 0; i < freq.length; i++) if (freq[i] > 0) syms[idx++] = i;
        Arrays.sort(syms, (a, b) -> Integer.compare(freq[a], freq[b]));

        int[] lenCounts = new int[MAX_BITS + 1];
        for (int s : syms) lenCounts[Math.min(rawLengths[s], MAX_BITS)]++;

        long kraftSum = 0;
        for (int b = 1; b <= MAX_BITS; b++) kraftSum += (long) lenCounts[b] << (MAX_BITS - b);
        long maxKraft = 1L << MAX_BITS;

        while (kraftSum > maxKraft) {
            int b = MAX_BITS - 1;
            while (b >= 1 && lenCounts[b] == 0) b--;
            lenCounts[b]--;
            lenCounts[b + 1]++;
            kraftSum -= 1L << (MAX_BITS - 1 - b);
        }

        int symIdx = 0;
        for (int b = MAX_BITS; b >= 1; b--) {
            int count = lenCounts[b];
            while (count > 0 && symIdx < syms.length) {
                rawLengths[syms[symIdx++]] = b;
                count--;
            }
        }
    }

    static int[] computeCanonicalCodes(int[] lengths) {
        int n = lengths.length;
        int[] codes = new int[n];
        int[] counts = new int[MAX_BITS + 1];
        for (int l : lengths) if (l > 0) counts[l]++;
        int[] nextCode = new int[MAX_BITS + 1];
        int code = 0;
        for (int bits = 1; bits <= MAX_BITS; bits++) {
            code = (code + counts[bits - 1]) << 1;
            nextCode[bits] = code;
        }
        for (int i = 0; i < n; i++) {
            int l = lengths[i];
            if (l > 0) codes[i] = nextCode[l]++;
        }
        return codes;
    }

    public static void writeCodeLengthsRLE(BitWriter w, CodeLengths cl) {
        int[] lengths = cl.lengths;
        int n = lengths.length;
        if (n == 0) return;
        int bitsPerLen = 32 - Integer.numberOfLeadingZeros(cl.maxLen);
        w.writeBits(bitsPerLen, 5);
        int i = 0;
        while (i < n) {
            int curLen = lengths[i];
            int run = 1;
            while (i + run < n && lengths[i + run] == curLen) run++;
            w.writeBits(curLen, bitsPerLen);
            if (run == 1) w.writeBits(0, 1);
            else {
                w.writeBits(1, 1);
                w.writeVarInt(run - 2);
            }
            i += run;
        }
    }

    public static CodeLengths readCodeLengthsRLE(BitReader r, int n) {
        int[] lengths = new int[n];
        if (n == 0) return new CodeLengths(lengths, 1);

        int bitsPerLen = r.readBitsChecked(5);
        if (bitsPerLen <= 0 || bitsPerLen > 5)
            throw new SWCException(new SWCError.InvalidBitsPerLength(bitsPerLen));

        int maxLen = 1;
        long kraft = 0;
        int i = 0;
        while (i < n) {
            int curLen = r.readBitsChecked(bitsPerLen);
            if (curLen > MAX_BITS)
                throw new SWCException(new SWCError.InvalidHuffmanLength(curLen));
            if (curLen > maxLen) maxLen = curLen;
            boolean isRun = r.readBitsChecked(1) == 1;
            int run = 1;
            if (isRun) {
                int raw = r.readVarInt();
                if (raw < 0 || raw > n - i - 2)
                    throw new SWCException(new SWCError.InvalidRleRun(raw, n - i));
                run = raw + 2;
            }
            if (curLen > 0) kraft += (long) run << (MAX_BITS - curLen);
            for (int k = 0; k < run; k++) lengths[i++] = curLen;
        }
        if (kraft == 0L) throw new SWCException(new SWCError.EmptyHuffmanTable());
        if (kraft > (1L << MAX_BITS)) throw new SWCException(new SWCError.KraftInequalityViolated());
        return new CodeLengths(lengths, maxLen);
    }

    public static final class CodeLengths {
        public final int[] lengths;
        public final int maxLen;

        CodeLengths(int[] lengths, int maxLen) {
            this.lengths = lengths;
            this.maxLen = maxLen;
        }
    }

    public static final class Encoder {
        private final int[] lengths, codes;

        public Encoder(CodeLengths cl) {
            this.lengths = cl.lengths;
            this.codes = computeCanonicalCodes(cl.lengths);
        }

        public void writeSymbol(BitWriter w, int sym) {
            w.writeBits(codes[sym], lengths[sym]);
        }
    }

    public static final class Decoder {
        private final int maxLen;
        private final long[] lookup;

        public Decoder(CodeLengths cl) {
            this.maxLen = cl.maxLen;
            this.lookup = new long[1 << maxLen];
            int[] codes = computeCanonicalCodes(cl.lengths);
            for (int sym = 0; sym < cl.lengths.length; sym++) {
                int len = cl.lengths[sym];
                if (len > 0) {
                    int code = codes[sym];
                    int shift = maxLen - len;
                    long packed = ((long) sym << 8) | len;
                    Arrays.fill(lookup, code << shift, (code + 1) << shift, packed);
                }
            }
        }

        public int decodeNext(BitReader r) {
            long packed = lookup[r.peekBits(maxLen)];
            if (packed == 0L) return -1;
            int len = (int) (packed & 0xff);
            if (!r.skipBitsChecked(len)) return -1;
            return (int) (packed >>> 8);
        }
    }
}
