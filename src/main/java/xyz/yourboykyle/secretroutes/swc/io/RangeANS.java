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
public final class RangeANS {
    public static final long RANS_L = 1L << 16;
    public static final int MAX_RANS_PAYLOAD_ALPHABET = 256;
    public static final int MAX_SMALL_TABLE_ALPHABET = 16;
    public static final int MAX_MTF_ALPHABET = 512;
    public static final int MAX_STREAM_BYTES = 256 * 1024 * 1024;

    private static final double INV_LN2 = 1.0 / Math.log(2.0);

    private RangeANS() {
    }

    static int bitsFor(int cardinality) {
        return cardinality <= 1 ? 0 : 32 - Integer.numberOfLeadingZeros(cardinality - 1);
    }

    public static RansTable buildTable(int[] rawFreqs) {
        int n = rawFreqs.length;
        int[] norm = new int[n];
        long total = 0;
        int active = 0, maxIdx = 0;
        for (int i = 0; i < n; i++) {
            int f = rawFreqs[i];
            if (f > 0) {
                total += f;
                active++;
                if (f > rawFreqs[maxIdx]) maxIdx = i;
            }
        }
        if (active > RansTable.PROB_SCALE) {
            throw new IllegalArgumentException(
                    "rANS table cannot normalize " + active + " active symbols into " + RansTable.PROB_SCALE + " slots");
        }
        if (active == 0) {
            if (n > 0) norm[0] = RansTable.PROB_SCALE;
            return fromNormalized(norm);
        }
        if (active == 1) {
            norm[maxIdx] = RansTable.PROB_SCALE;
            return fromNormalized(norm);
        }

        int sum = 0;
        for (int i = 0; i < n; i++) {
            int f = rawFreqs[i];
            if (f > 0) {
                int scaled = Math.max(1, (int) ((f * (long) RansTable.PROB_SCALE + (total >>> 1)) / total));
                norm[i] = scaled;
                sum += scaled;
            }
        }
        int diff = RansTable.PROB_SCALE - sum;
        if (diff > 0) {
            norm[maxIdx] += diff;
        } else if (diff < 0) {
            int remaining = -diff;
            while (remaining > 0) {
                int best = -1;
                for (int j = 0; j < n; j++) {
                    if (norm[j] > 1 && (best == -1 || norm[j] > norm[best])) best = j;
                }
                int take = Math.clamp((norm[best] - 1) >>> 1, 1, remaining);
                norm[best] -= take;
                remaining -= take;
            }
        }
        return fromNormalized(norm);
    }

    private static RansTable fromNormalized(int[] norm) {
        int n = norm.length;
        int[] cum = new int[n];
        int[] slotToSym = new int[RansTable.PROB_SCALE];
        int acc = 0;
        for (int i = 0; i < n; i++) {
            cum[i] = acc;
            int f = norm[i];
            if (f > 0) {
                Arrays.fill(slotToSym, acc, acc + f, i);
                acc += f;
            }
        }
        return new RansTable(norm, cum, slotToSym);
    }

    public static void writeTable(BitWriter w, RansTable t) {
        int[] freq = t.freq;
        int n = freq.length;
        if (n <= 1) return;

        if (n <= MAX_SMALL_TABLE_ALPHABET) {
            int mask = 0, activeLeft = 0;
            for (int i = 0; i < n; i++) {
                if (freq[i] > 0) {
                    mask |= (1 << i);
                    activeLeft++;
                }
            }
            w.writeBits(mask, n);
            int sum = 0;
            for (int i = 0; i < n && activeLeft > 1; i++) {
                if (freq[i] > 0) {
                    int maxVal = RansTable.PROB_SCALE - sum - (activeLeft - 1);
                    int bits = bitsFor(maxVal);
                    if (bits > 0) w.writeBits(freq[i] - 1, bits);
                    sum += freq[i];
                    activeLeft--;
                }
            }
            return;
        }

        int singleSym = -1;
        for (int i = 0; i < n; i++) {
            if (freq[i] == RansTable.PROB_SCALE) singleSym = i;
        }
        if (singleSym != -1) {
            w.writeBits(1, 1);
            w.writeVarInt(singleSym);
            return;
        }

        w.writeBits(0, 1);
        int sum = 0, i = 0;
        while (i < n && sum < RansTable.PROB_SCALE) {
            if (freq[i] == 0) {
                int run = 1;
                while (i + run < n && freq[i + run] == 0) run++;
                w.writeVarInt(0);
                w.writeVarInt(run - 1);
                i += run;
            } else {
                w.writeVarInt(freq[i]);
                sum += freq[i];
                i++;
            }
        }
    }

    public static RansTable readTable(BitReader r, int alphabetSize) {
        if (alphabetSize <= 0) throw new SWCException(new SWCError.InvalidRansTable());
        int[] norm = new int[alphabetSize];
        if (alphabetSize == 1) {
            norm[0] = RansTable.PROB_SCALE;
            return fromNormalized(norm);
        }

        if (alphabetSize <= MAX_SMALL_TABLE_ALPHABET) {
            int mask = r.readBitsChecked(alphabetSize);
            int activeLeft = Integer.bitCount(mask);
            if (activeLeft == 0) throw new SWCException(new SWCError.InvalidRansTable());
            int sum = 0;
            for (int i = 0; i < alphabetSize; i++) {
                if ((mask & (1 << i)) != 0) {
                    if (activeLeft == 1) {
                        int f = RansTable.PROB_SCALE - sum;
                        if (f <= 0) throw new SWCException(new SWCError.InvalidRansTable());
                        norm[i] = f;
                        sum = RansTable.PROB_SCALE;
                    } else {
                        int maxVal = RansTable.PROB_SCALE - sum - (activeLeft - 1);
                        if (maxVal < 1) throw new SWCException(new SWCError.InvalidRansTable());
                        int bits = bitsFor(maxVal);
                        int v = bits > 0 ? r.readBitsChecked(bits) : 0;
                        if (v < 0 || v >= maxVal) throw new SWCException(new SWCError.InvalidRansTable());
                        int f = v + 1;
                        norm[i] = f;
                        sum += f;
                    }
                    activeLeft--;
                }
            }
            if (sum != RansTable.PROB_SCALE) throw new SWCException(new SWCError.InvalidRansTable());
            return fromNormalized(norm);
        }

        if (r.readBitsChecked(1) == 1) {
            int sym = r.readVarInt();
            if (sym < 0 || sym >= alphabetSize) throw new SWCException(new SWCError.InvalidRansTable());
            norm[sym] = RansTable.PROB_SCALE;
            return fromNormalized(norm);
        }

        int sum = 0, i = 0;
        while (i < alphabetSize && sum < RansTable.PROB_SCALE) {
            int v = r.readVarInt();
            if (v == 0) {
                int runMinus1 = r.readVarInt();
                if (runMinus1 < 0 || runMinus1 >= alphabetSize - i) {
                    throw new SWCException(new SWCError.InvalidRansTable());
                }
                i += runMinus1 + 1;
            } else if (v < 0 || v > RansTable.PROB_SCALE - sum) {
                throw new SWCException(new SWCError.InvalidRansTable());
            } else {
                norm[i] = v;
                sum += v;
                i++;
            }
        }
        if (sum != RansTable.PROB_SCALE) throw new SWCException(new SWCError.InvalidRansTable());
        return fromNormalized(norm);
    }

    public static byte[] encodeContextual(int[] symbols, int[] contexts, RansTable[] tables) {
        long x = RANS_L;
        int cap = Math.max(64, symbols.length >>> 1);
        short[] words = new short[cap];
        int wordCount = 0;
        for (int k = symbols.length - 1; k >= 0; k--) {
            RansTable t = tables[contexts[k]];
            int s = symbols[k];
            int f = t.freq[s], c = t.cumFreq[s];
            long xMax = ((RANS_L >>> RansTable.PROB_BITS) << 16) * (long) f;
            if (x >= xMax) {
                if (wordCount == words.length) words = Arrays.copyOf(words, words.length * 2);
                words[wordCount++] = (short) (x & 0xffffL);
                x >>>= 16;
            }
            x = ((x / f) << RansTable.PROB_BITS) + (x % f) + c;
        }
        byte[] out = new byte[4 + wordCount * 2];
        out[0] = (byte) ((x >>> 24) & 0xffL);
        out[1] = (byte) ((x >>> 16) & 0xffL);
        out[2] = (byte) ((x >>> 8) & 0xffL);
        out[3] = (byte) (x & 0xffL);
        int pos = 4;
        for (int w = wordCount - 1; w >= 0; w--) {
            int v = words[w] & 0xffff;
            out[pos++] = (byte) (v >>> 8);
            out[pos++] = (byte) v;
        }
        return out;
    }

    public static void writePayload(BitWriter w, int[] symbols, int alphabetSize) {
        w.writeVarInt(symbols.length);
        if (symbols.length == 0 || alphabetSize <= 1) return;

        int[] rawFreqs = new int[alphabetSize];
        int rawActive = 0;
        for (int s : symbols) {
            if (rawFreqs[s] == 0) rawActive++;
            rawFreqs[s]++;
        }

        int[] chosenSymbols = symbols, chosenFreqs = rawFreqs;
        int chosenActive = rawActive;

        if (alphabetSize <= MAX_MTF_ALPHABET) {
            boolean useMtf = false;
            if (symbols.length >= 16 && rawActive > 1) {
                int[] mtf = encodeMtf(symbols, alphabetSize);
                int[] mtfFreqs = new int[alphabetSize];
                int mtfActive = 0;
                for (int r : mtf) {
                    if (mtfFreqs[r] == 0) mtfActive++;
                    mtfFreqs[r]++;
                }
                if (distributionScore(mtfFreqs) > distributionScore(rawFreqs)) {
                    useMtf = true;
                    chosenSymbols = mtf;
                    chosenFreqs = mtfFreqs;
                    chosenActive = mtfActive;
                }
            }
            w.writeBits(useMtf ? 1 : 0, 1);
        }

        if (chosenActive <= MAX_RANS_PAYLOAD_ALPHABET) {
            w.writeBits(1, 1);
            RansTable table = buildTable(chosenFreqs);
            writeTable(w, table);
            RansEncoder enc = new RansEncoder(chosenSymbols.length);
            for (int k = chosenSymbols.length - 1; k >= 0; k--) enc.put(table, chosenSymbols[k]);
            byte[] bytes = enc.finish();
            w.writeVarInt(bytes.length);
            w.writeByteArray(bytes);
        } else {
            w.writeBits(0, 1);
            CanonicalHuffman.CodeLengths lengths = CanonicalHuffman.buildCodeLengths(chosenFreqs);
            CanonicalHuffman.Encoder enc = new CanonicalHuffman.Encoder(lengths);
            CanonicalHuffman.writeCodeLengthsRLE(w, lengths);
            for (int s : chosenSymbols) enc.writeSymbol(w, s);
        }
    }

    public static int[] readPayload(BitReader r, int alphabetSize, int maxCount) {
        int count = r.readVarInt();
        if (count < 0 || count > maxCount) throw new SWCException(new SWCError.InvalidBranchCount(count));
        if (count == 0) return new int[0];
        if (alphabetSize <= 0) throw new SWCException(new SWCError.InvalidRansTable());
        if (alphabetSize == 1) return new int[count];

        boolean useMtf = alphabetSize <= MAX_MTF_ALPHABET && r.readBitsChecked(1) == 1;
        boolean useRans = r.readBitsChecked(1) == 1;
        int[] out = new int[count];

        if (useRans) {
            RansTable table = readTable(r, alphabetSize);
            int len = r.readVarInt();
            byte[] bytes = r.readByteArray(len, MAX_STREAM_BYTES);
            RansDecoder dec = RansDecoder.create(bytes);
            for (int i = 0; i < count; i++) {
                int s = dec.decodeNext(table);
                if (s < 0) throw new SWCException(new SWCError.UnexpectedEof());
                out[i] = s;
            }
            if (!dec.verifyChecksum()) throw new SWCException(new SWCError.RansChecksumMismatch());
        } else {
            CanonicalHuffman.CodeLengths lengths = CanonicalHuffman.readCodeLengthsRLE(r, alphabetSize);
            CanonicalHuffman.Decoder dec = new CanonicalHuffman.Decoder(lengths);
            for (int i = 0; i < count; i++) {
                int s = dec.decodeNext(r);
                if (s < 0) throw new SWCException(new SWCError.InvalidHuffmanCode());
                out[i] = s;
            }
        }
        if (useMtf) decodeMtfInPlace(out, alphabetSize);
        return out;
    }

    private static int[] encodeMtf(int[] syms, int alphabetSize) {
        int[] list = new int[alphabetSize];
        for (int i = 0; i < alphabetSize; i++) list[i] = i;
        int[] out = new int[syms.length];
        for (int k = 0; k < syms.length; k++) {
            int s = syms[k], r = 0;
            while (list[r] != s) r++;
            out[k] = r;
            if (r > 0) {
                System.arraycopy(list, 0, list, 1, r);
                list[0] = s;
            }
        }
        return out;
    }

    private static void decodeMtfInPlace(int[] data, int alphabetSize) {
        int[] list = new int[alphabetSize];
        for (int i = 0; i < alphabetSize; i++) list[i] = i;
        for (int k = 0; k < data.length; k++) {
            int r = data[k];
            if (r < 0 || r >= alphabetSize) {
                throw new SWCException(new SWCError.SymbolOutOfBounds(r, alphabetSize));
            }
            int s = list[r];
            if (r > 0) {
                System.arraycopy(list, 0, list, 1, r);
                list[0] = s;
            }
            data[k] = s;
        }
    }

    private static double distributionScore(int[] freqs) {
        double score = 0;
        int active = 0;
        for (int f : freqs) {
            if (f > 0) {
                active++;
                score += f * Math.log(f) * INV_LN2;
            }
        }
        return score - active * 12.0;
    }
}