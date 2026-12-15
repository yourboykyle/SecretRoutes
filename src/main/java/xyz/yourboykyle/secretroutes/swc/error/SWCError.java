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

package xyz.yourboykyle.secretroutes.swc.error;

// Note everything is translated from another programming language
public sealed interface SWCError {
    // Bitstream
    record VarIntOverflow() implements SWCError {
    }

    record UnexpectedEof() implements SWCError {
    }

    record InvalidSectionLength(int length) implements SWCError {
    }

    // Block palette
    record InvalidPaletteSize(int size) implements SWCError {
    }

    record InvalidPaletteIndex(int index, int limit) implements SWCError {
    }

    record InvalidPrefixLength(int shared, int prevLen) implements SWCError {
    }

    record InvalidSuffixLength(int suffixLen) implements SWCError {
    }

    record PaletteEntryTooLong(int total) implements SWCError {
    }

    record InvalidPropertyFormat(String text) implements SWCError {
    }

    // Canonical Huffman
    record InvalidBitsPerLength(int bits) implements SWCError {
    }

    record InvalidHuffmanLength(int length) implements SWCError {
    }

    record InvalidRleRun(int run, int remaining) implements SWCError {
    }

    record EmptyHuffmanTable() implements SWCError {
    }

    record KraftInequalityViolated() implements SWCError {
    }

    record InvalidHuffmanCode() implements SWCError {
    }

    // rANS
    record InvalidRansTable() implements SWCError {
    }

    record InvalidRansState() implements SWCError {
    }

    record RansChecksumMismatch() implements SWCError {
    }

    record SymbolOutOfBounds(int symbol, int numSymbols) implements SWCError {
    }

    // DAG
    record InvalidBranchCount(int count) implements SWCError {
    }

    record InvalidSharedBranchCount(int shared, int total) implements SWCError {
    }

    record UniqueBranchMismatch(int actual, int expected) implements SWCError {
    }

    record UniqueBranchUnderflow() implements SWCError {
    }

    record BranchChildAtLevelZero() implements SWCError {
    }

    record RepeatOnInvalidOctant(int octant) implements SWCError {
    }

    record RepeatNegYOnBottomLayer(int octant) implements SWCError {
    }

    record BranchAtMaxDepth() implements SWCError {
    }

    // Chunk grid
    record InvalidChunkBounds(int sx, int sy, int sz) implements SWCError {
    }
}
