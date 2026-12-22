package com.app.analysis;

public record ExportOptions(
        boolean includeX,
        boolean includeY,
        boolean includeSlope,
        boolean includeMeanY,
        boolean includeArea
) {
    public boolean hasAnySelection() {
        return includeX || includeY || includeSlope || includeMeanY || includeArea;
    }
}
