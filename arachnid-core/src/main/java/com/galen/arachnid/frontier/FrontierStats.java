package com.galen.arachnid.frontier;

/** How many URLs are in each state. */
public record FrontierStats(int pending, int inProgress, int done, int failed) {
    public int total() {
        return pending + inProgress + done + failed;
    }

    public boolean isFinished() {
        return pending == 0 && inProgress == 0;
    }
}
