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
public final class BinaryHeap {
    private final long[] weights;
    private int[] heap;
    private int size;

    public BinaryHeap(long[] weights, int capacity) {
        this.weights = weights;
        this.heap = new int[Math.max(1, capacity)];
    }

    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return size <= 0;
    }

    public void push(int node) {
        if (size == heap.length)
            heap = Arrays.copyOf(heap, heap.length * 2);
        heap[size] = node;
        siftUp(size);
        size++;
    }

    public int pop() {
        int min = heap[0];
        size--;
        if (size > 0) {
            heap[0] = heap[size];
            siftDown(0);
        }
        return min;
    }

    private void siftUp(int index) {
        int i = index;
        int node = heap[i];
        long w = weights[node];
        while (i > 0) {
            int parent = (i - 1) >>> 1;
            int pNode = heap[parent];
            if (w >= weights[pNode]) {
                heap[i] = node;
                return;
            }
            heap[i] = pNode;
            i = parent;
        }
        heap[i] = node;
    }

    private void siftDown(int index) {
        int i = index;
        int node = heap[i];
        long w = weights[node];
        int half = size >>> 1;
        while (i < half) {
            int child = (i << 1) + 1;
            int right = child + 1;
            if (right < size && weights[heap[right]] < weights[heap[child]])
                child = right;
            if (w <= weights[heap[child]]) {
                heap[i] = node;
                return;
            }
            heap[i] = heap[child];
            i = child;
        }
        heap[i] = node;
    }
}
