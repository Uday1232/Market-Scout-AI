package com.marketscout.diff;

public record DiffContext(
    boolean sourceTruncated,
    boolean injectionSuspected,
    boolean extractionUnstable
) {
    public static final DiffContext EMPTY = new DiffContext(false, false, false);
}
