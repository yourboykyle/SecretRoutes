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
import xyz.yourboykyle.secretroutes.swc.io.CanonicalHuffman;
import xyz.yourboykyle.secretroutes.swc.io.RangeANS;

import java.nio.charset.StandardCharsets;
import java.util.*;

// Note everything is translated from another programming language
public final class BlockPaletteCodec {
    public static final int MAX_PALETTE_SIZE = 1 << CanonicalHuffman.MAX_BITS;
    public static final int MAX_ENTRY_BYTES = 4096;

    private BlockPaletteCodec() {
    }

    static int bitsFor(int n) {
        return n <= 1 ? 0 : 32 - Integer.numberOfLeadingZeros(n - 1);
    }

    public static void write(BitWriter w, SortedPalette palette) {
        BlockStateSWC[] states = palette.sortedStates;

        var nsSet = new TreeSet<String>();
        var nameSet = new TreeSet<String>();
        var propSet = new TreeSet<String>();
        int maxPropCount = 0;
        for (BlockStateSWC s : states) {
            nsSet.add(s.namespace());
            nameSet.add(s.name());
            maxPropCount = Math.max(maxPropCount, s.properties().size());
            for (var e : s.properties().entrySet()) propSet.add(e.getKey() + "=" + e.getValue());
        }

        String[] namespaces = nsSet.toArray(new String[0]);
        String[] names = nameSet.toArray(new String[0]);
        String[] props = propSet.toArray(new String[0]);
        Map<String, Integer> nsToId = index(namespaces);
        Map<String, Integer> nameToId = index(names);
        Map<String, Integer> propToId = index(props);

        var suffixBuf = new ArrayList<Integer>();
        writeFrontCodedMeta(w, namespaces, suffixBuf);
        writeFrontCodedMeta(w, names, suffixBuf);
        writeFrontCodedMeta(w, props, suffixBuf);
        if (!suffixBuf.isEmpty()) RangeANS.writePayload(w, suffixBuf.stream().mapToInt(i -> i).toArray(), 256);

        w.writeVarInt(states.length);
        if (states.length == 0) return;

        int nsBits = bitsFor(namespaces.length);
        int nameBits = bitsFor(names.length);
        int propBits = bitsFor(props.length);
        int propCountBits = bitsFor(maxPropCount + 1);
        w.writeBits(propCountBits, 5);

        int i = 0;
        while (i < states.length) {
            BlockStateSWC first = states[i];
            int end = i + 1;
            while (end < states.length
                    && states[end].namespace().equals(first.namespace())
                    && states[end].name().equals(first.name())) end++;
            int groupLen = end - i;

            if (nsBits > 0) w.writeBits(nsToId.get(first.namespace()), nsBits);
            if (nameBits > 0) w.writeBits(nameToId.get(first.name()), nameBits);
            if (groupLen == 1) w.writeBits(0, 1);
            else {
                w.writeBits(1, 1);
                w.writeVarInt(groupLen - 2);
            }

            for (int g = i; g < end; g++) {
                BlockStateSWC s = states[g];
                if (propCountBits > 0) w.writeBits(s.properties().size(), propCountBits);
                List<Map.Entry<String, String>> entries = new ArrayList<>(s.properties().entrySet());
                entries.sort(Map.Entry.comparingByKey());
                for (var e : entries) {
                    if (propBits > 0) w.writeBits(propToId.get(e.getKey() + "=" + e.getValue()), propBits);
                }
            }
            i = end;
        }
    }

    public static BlockStateSWC[] read(BitReader r) {
        FrontCodedMeta nsMeta = readFrontCodedMeta(r);
        FrontCodedMeta nameMeta = readFrontCodedMeta(r);
        FrontCodedMeta propMeta = readFrontCodedMeta(r);

        long totalSuffixLong = (long) nsMeta.totalSuffixBytes + nameMeta.totalSuffixBytes + propMeta.totalSuffixBytes;
        if (totalSuffixLong > RangeANS.MAX_STREAM_BYTES)
            throw new SWCException(new SWCError.InvalidSectionLength((int) totalSuffixLong));
        int totalSuffix = (int) totalSuffixLong;

        int[] suffixBytes = totalSuffix == 0
                ? new int[0]
                : RangeANS.readPayload(r, 256, totalSuffix);

        String[] namespaces = reconstructStrings(nsMeta, suffixBytes, 0);
        int off1 = nsMeta.totalSuffixBytes;
        String[] names = reconstructStrings(nameMeta, suffixBytes, off1);
        int off2 = off1 + nameMeta.totalSuffixBytes;
        String[] rawProps = reconstructStrings(propMeta, suffixBytes, off2);
        String[][] props = parseProps(rawProps);

        return readStates(r, namespaces, names, props);
    }

    private static void writeFrontCodedMeta(BitWriter w, String[] strings, List<Integer> suffixBuf) {
        w.writeVarInt(strings.length);
        byte[] prev = new byte[0];
        for (String s : strings) {
            byte[] cur = s.getBytes(StandardCharsets.UTF_8);
            int maxCommon = Math.min(prev.length, cur.length);
            int shared = 0;
            while (shared < maxCommon && prev[shared] == cur[shared]) shared++;
            w.writeVarInt(shared);
            w.writeVarInt(cur.length - shared);
            for (int j = shared; j < cur.length; j++) suffixBuf.add(cur[j] & 0xff);
            prev = cur;
        }
    }

    private static FrontCodedMeta readFrontCodedMeta(BitReader r) {
        int count = r.readVarInt();
        if (count < 0 || count > MAX_PALETTE_SIZE)
            throw new SWCException(new SWCError.InvalidPaletteSize(count));
        int[] shared = new int[count], suffixLen = new int[count];
        int prevLen = 0, totalSuffix = 0;
        for (int i = 0; i < count; i++) {
            int s = r.readVarInt();
            if (s < 0 || s > prevLen) throw new SWCException(new SWCError.InvalidPrefixLength(s, prevLen));
            int len = r.readVarInt();
            if (len < 0 || len > MAX_ENTRY_BYTES) throw new SWCException(new SWCError.InvalidSuffixLength(len));
            int total = s + len;
            if (total > MAX_ENTRY_BYTES) throw new SWCException(new SWCError.PaletteEntryTooLong(total));
            shared[i] = s;
            suffixLen[i] = len;
            prevLen = total;
            totalSuffix += len;
            if (totalSuffix > RangeANS.MAX_STREAM_BYTES)
                throw new SWCException(new SWCError.InvalidSectionLength(totalSuffix));
        }
        return new FrontCodedMeta(shared, suffixLen, totalSuffix);
    }

    private static String[] reconstructStrings(FrontCodedMeta meta, int[] suffixBytes, int startOffset) {
        int count = meta.shared.length;
        String[] out = new String[count];
        byte[] prev = new byte[0];
        int cursor = startOffset;
        for (int i = 0; i < count; i++) {
            int shared = meta.shared[i], suffixLen = meta.suffixLen[i];
            byte[] cur = new byte[shared + suffixLen];
            System.arraycopy(prev, 0, cur, 0, shared);
            for (int j = 0; j < suffixLen; j++) cur[shared + j] = (byte) suffixBytes[cursor++];
            out[i] = new String(cur, StandardCharsets.UTF_8);
            prev = cur;
        }
        return out;
    }

    private static String[][] parseProps(String[] raw) {
        String[][] out = new String[raw.length][];
        for (int i = 0; i < raw.length; i++) {
            int eq = raw[i].indexOf('=');
            if (eq <= 0) throw new SWCException(new SWCError.InvalidPropertyFormat(raw[i]));
            out[i] = new String[]{raw[i].substring(0, eq), raw[i].substring(eq + 1)};
        }
        return out;
    }

    private static BlockStateSWC[] readStates(BitReader r, String[] namespaces, String[] names, String[][] props) {
        int count = r.readVarInt();
        if (count < 0 || count > MAX_PALETTE_SIZE)
            throw new SWCException(new SWCError.InvalidPaletteSize(count));
        if (count == 0) return new BlockStateSWC[0];

        int nsBits = bitsFor(namespaces.length);
        int nameBits = bitsFor(names.length);
        int propBits = bitsFor(props.length);
        int propCountBits = r.readBitsChecked(5);
        if (propCountBits > CanonicalHuffman.MAX_BITS)
            throw new SWCException(new SWCError.InvalidBitsPerLength(propCountBits));

        BlockStateSWC[] out = new BlockStateSWC[count];
        int i = 0;
        while (i < count) {
            int nsIdx = nsBits > 0 ? r.readBitsChecked(nsBits) : 0;
            if (nsIdx < 0 || nsIdx >= namespaces.length)
                throw new SWCException(new SWCError.InvalidPaletteIndex(nsIdx, namespaces.length));
            int nameIdx = nameBits > 0 ? r.readBitsChecked(nameBits) : 0;
            if (nameIdx < 0 || nameIdx >= names.length)
                throw new SWCException(new SWCError.InvalidPaletteIndex(nameIdx, names.length));

            boolean isMulti = r.readBitsChecked(1) == 1;
            int groupLen = 1;
            if (isMulti) {
                int raw = r.readVarInt();
                if (raw < 0 || raw > count - i - 2)
                    throw new SWCException(new SWCError.InvalidRleRun(raw, count - i));
                groupLen = raw + 2;
            }

            for (int g = 0; g < groupLen; g++) {
                int pc = propCountBits > 0 ? r.readBitsChecked(propCountBits) : 0;
                if (pc < 0 || pc > props.length)
                    throw new SWCException(new SWCError.InvalidPaletteIndex(pc, props.length));
                Map<String, String> m = pc == 0 ? Map.of() : new HashMap<>();
                for (int p = 0; p < pc; p++) {
                    int pIdx = propBits > 0 ? r.readBitsChecked(propBits) : 0;
                    if (pIdx < 0 || pIdx >= props.length)
                        throw new SWCException(new SWCError.InvalidPaletteIndex(pIdx, props.length));
                    m.put(props[pIdx][0], props[pIdx][1]);
                }
                out[i++] = new BlockStateSWC(namespaces[nsIdx], names[nameIdx], m);
            }
        }
        return out;
    }

    private static Map<String, Integer> index(String[] arr) {
        Map<String, Integer> m = new HashMap<>();
        for (int i = 0; i < arr.length; i++) m.put(arr[i], i);
        return m;
    }

    private record FrontCodedMeta(int[] shared, int[] suffixLen, int totalSuffixBytes) {
    }
}
