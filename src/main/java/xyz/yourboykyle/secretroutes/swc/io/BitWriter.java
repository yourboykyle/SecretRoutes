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

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.Objects;

// Note everything is translated from another programming language
public final class BitWriter {
    private final OutputStream out;
    private final byte[] byteBuf;
    private int byteCursor = 0;
    private long bitBuf = 0L;
    private int bitCursor = 0;

    public BitWriter(OutputStream out) {
        this(out, 65536);
    }

    public BitWriter(OutputStream out, int bufSize) {
        this.out = Objects.requireNonNull(out);
        this.byteBuf = new byte[bufSize];
    }

    private static long mask(int n) {
        return n >= 32 ? 0xffffffffL : (1L << n) - 1L;
    }

    public void writeBits(int bits, int numBits) {
        if (numBits <= 0) return;
        long mask = mask(numBits);
        bitBuf = (bitBuf << numBits) | (bits & mask);
        bitCursor += numBits;
        flushCompleteBytes();
    }

    public void writeVarInt(int value) {
        int v = value;
        while ((v & ~0x7f) != 0) {
            writeBits((v & 0x7f) | 0x80, 8);
            v >>>= 7;
        }
        writeBits(v & 0x7f, 8);
    }

    public void writeSignedVarInt(int value) {
        writeVarInt((value << 1) ^ (value >> 31));
    }

    public void alignToByte() {
        flushCompleteBytes();
        if (bitCursor > 0) {
            byteBuf[byteCursor++] = (byte) ((bitBuf << (8 - bitCursor)) & 0xff);
            bitCursor = 0;
            if (byteCursor == byteBuf.length) flushByteBuf();
        }
    }

    public void writeByteArray(byte[] bytes) {
        alignToByte();
        flushByteBuf();
        try {
            out.write(bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void flush() {
        alignToByte();
        flushByteBuf();
        try {
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void flushByteBuf() {
        if (byteCursor > 0) {
            try {
                out.write(byteBuf, 0, byteCursor);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            byteCursor = 0;
        }
    }

    private void flushCompleteBytes() {
        while (bitCursor >= 8) {
            bitCursor -= 8;
            byteBuf[byteCursor++] = (byte) ((bitBuf >>> bitCursor) & 0xff);
            if (byteCursor == byteBuf.length) flushByteBuf();
        }
    }
}
