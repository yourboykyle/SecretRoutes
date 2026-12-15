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

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Objects;

// Note everything is translated from another programming language
public final class BitReader {
    private final InputStream in;
    private final byte[] byteBuf;
    private int byteCursor = 0;
    private int bytesAvailable = 0;
    private boolean eof = false;
    private long bitBuf = 0L;
    private int bitCursor = 0;
    private int eofPadBits = 0;

    public BitReader(InputStream in) {
        this(in, 65536);
    }

    public BitReader(InputStream in, int bufSize) {
        this.in = Objects.requireNonNull(in);
        this.byteBuf = new byte[bufSize];
    }

    private static long mask(int n) {
        return n >= 32 ? 0xffffffffL : (1L << n) - 1L;
    }

    private int realBitsInBuffer() {
        return bitCursor - eofPadBits;
    }

    private void fillBuffer() {
        if (eof) return;
        try {
            bytesAvailable = in.read(byteBuf, 0, byteBuf.length);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (bytesAvailable == -1) {
            eof = true;
            bytesAvailable = 0;
        }
        byteCursor = 0;
    }

    private void ensureBits(int numBits) {
        while (bitCursor < numBits) {
            if (byteCursor >= bytesAvailable) fillBuffer();
            int next;
            if (eof) {
                eofPadBits += 8;
                next = 0;
            } else next = byteBuf[byteCursor++] & 0xff;
            bitBuf = (bitBuf << 8) | next;
            bitCursor += 8;
        }
    }

    public int peekBits(int numBits) {
        if (numBits <= 0) return 0;
        ensureBits(numBits);
        return (int) ((bitBuf >>> (bitCursor - numBits)) & mask(numBits));
    }

    public boolean skipBitsChecked(int numBits) {
        if (numBits > realBitsInBuffer()) return false;
        bitCursor -= numBits;
        return true;
    }

    public int readBits(int numBits) {
        int r = peekBits(numBits);
        bitCursor -= numBits;
        if (bitCursor < eofPadBits) eofPadBits = Math.max(0, bitCursor);
        return r;
    }

    public int readBitsChecked(int numBits) {
        if (numBits <= 0) return 0;
        ensureBits(numBits);
        if (realBitsInBuffer() < numBits)
            throw new SWCException(new SWCError.UnexpectedEof());
        int r = (int) ((bitBuf >>> (bitCursor - numBits)) & mask(numBits));
        bitCursor -= numBits;
        return r;
    }

    public void alignToByte() {
        int rem = bitCursor & 7;
        if (rem != 0 && realBitsInBuffer() >= rem) bitCursor -= rem;
    }

    public byte[] readByteArray(int len, int maxLen) {
        if (len < 0 || len > maxLen)
            throw new SWCException(new SWCError.InvalidSectionLength(len));
        alignToByte();
        byte[] r = new byte[len];
        int off = 0;
        while (off < len && realBitsInBuffer() >= 8) {
            bitCursor -= 8;
            r[off++] = (byte) ((bitBuf >>> bitCursor) & 0xff);
        }
        while (off < len) {
            if (byteCursor >= bytesAvailable) {
                fillBuffer();
                if (eof) throw new SWCException(new SWCError.UnexpectedEof());
            }
            int n = Math.min(len - off, bytesAvailable - byteCursor);
            System.arraycopy(byteBuf, byteCursor, r, off, n);
            byteCursor += n;
            off += n;
        }
        return r;
    }

    public int readVarInt() {
        int acc = 0, shift = 0;
        while (true) {
            ensureBits(8);
            if (realBitsInBuffer() < 8)
                throw new SWCException(new SWCError.UnexpectedEof());
            int b = (int) ((bitBuf >>> (bitCursor - 8)) & 0xff);
            bitCursor -= 8;
            if ((b & 0x80) == 0) {
                if (shift == 28 && (b & 0xf0) != 0)
                    throw new SWCException(new SWCError.VarIntOverflow());
                return acc | (b << shift);
            }
            if (shift >= 28) throw new SWCException(new SWCError.VarIntOverflow());
            acc |= (b & 0x7f) << shift;
            shift += 7;
        }
    }

    public int readSignedVarInt() {
        int z = readVarInt();
        return (z >>> 1) ^ -(z & 1);
    }
}