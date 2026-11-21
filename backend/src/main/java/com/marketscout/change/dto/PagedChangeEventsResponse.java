package com.marketscout.change.dto;

import java.util.List;

public record PagedChangeEventsResponse(
        List<ChangeEventSummaryResponse> items,
        String nextCursor,
        boolean hasMore
) {}
