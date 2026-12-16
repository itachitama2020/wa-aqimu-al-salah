package com.awqat.masjid;

import java.util.Random;

/** One continuous drag. Only a successful non-final hit arms snooze. */
final class AlertGesture {
    static final int MAX = 10;
    enum Result { NONE, STOP, SNOOZE }
    final int total;
    final boolean snoozable;
    private final Random random;
    private int hits;
    private int target;
    private boolean done;

    AlertGesture(int moves, boolean snoozable, Random random) {
        total = limit(moves);
        this.snoozable = snoozable && total > 1;
        this.random = random;
        reset();
    }

    static int limit(int n) { return Math.max(1, Math.min(MAX, n)); }

    void reset() {
        hits = 0;
        done = false;
        target = total == 1 ? random.nextInt(4) : -1;
    }

    boolean visible(int direction) { return target == -1 || direction == target; }
    int step() { return Math.min(total, hits + 1); }
    boolean last() { return step() == total; }

    Result hit(int direction) {
        if (done || direction < 0 || direction >= 4 || !visible(direction)) return Result.NONE;
        if (++hits == total) {
            done = true;
            return Result.STOP;
        }
        target = (direction + 1 + random.nextInt(3)) % 4;
        return Result.NONE;
    }

    Result release() {
        if (!snoozable || done || hits == 0) return Result.NONE;
        done = true;
        return Result.SNOOZE;
    }
}
