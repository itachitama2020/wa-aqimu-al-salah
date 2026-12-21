package com.awqat.masjid;

import java.util.Random;

/** Single-step alerts choose an action directly. Longer drags arm snooze on intermediate hits. */
final class AlertGesture {
    static final int MAX = 10;
    enum Result { NONE, STOP, SNOOZE }
    final int total;
    final boolean snoozable;
    private final Random random;
    private final int firstTarget;
    private int hits;
    private int target;
    private boolean done;

    AlertGesture(int moves, boolean snoozable, Random random) {
        total = limit(moves);
        this.snoozable = snoozable;
        this.random = random;
        firstTarget = total == 1 ? random.nextInt(4) : -1;
        reset();
    }

    static int limit(int n) { return Math.max(1, Math.min(MAX, n)); }
    static int alertLimit(int n) { return Math.max(0, Math.min(MAX, n)); }

    void reset() {
        hits = 0;
        done = false;
        target = firstTarget;
    }

    boolean directChoice() { return total == 1 && snoozable; }
    boolean visible(int direction) { return directChoice() || target == -1 || direction == target; }
    boolean stops(int direction) { return last() && direction == target; }
    int step() { return Math.min(total, hits + 1); }
    boolean last() { return step() == total; }

    Result hit(int direction) {
        if (done || direction < 0 || direction >= 4 || !visible(direction)) return Result.NONE;
        if (last()) {
            done = true;
            return stops(direction) ? Result.STOP : Result.SNOOZE;
        }
        hits++;
        target = (direction + 1 + random.nextInt(3)) % 4;
        return Result.NONE;
    }

    Result release() {
        if (!snoozable || done || hits == 0) return Result.NONE;
        done = true;
        return Result.SNOOZE;
    }
}
