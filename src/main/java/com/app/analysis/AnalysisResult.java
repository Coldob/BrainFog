package com.app.analysis;

import java.util.Arrays;
import java.util.Objects;

public class AnalysisResult {
    private final String mode;
    private final int channelIndex;
    private final double baseline;
    private final double threshold;
    private double[] stimulusMarkersSec; // Blue vertical lines (visual verification only)
    private double[] peakMarkersSec;     // Green vertical lines (t1, or manual points in Manual mode)
    private double[] dipMarkersSec;      // Amber vertical lines (t2)
    private double[] slopes;             // Calculated peak-to-dip slopes or areas

    public AnalysisResult(String mode,
                          int channelIndex,
                          double baseline,
                          double threshold,
                          double[] stimulusMarkersSec,
                          double[] peakMarkersSec,
                          double[] dipMarkersSec,
                          double[] slopes) {
        this.mode = mode;
        this.channelIndex = channelIndex;
        this.baseline = baseline;
        this.threshold = threshold;
        this.stimulusMarkersSec = stimulusMarkersSec;
        this.peakMarkersSec = peakMarkersSec;
        this.dipMarkersSec = dipMarkersSec;
        this.slopes = slopes;
    }

    public static AnalysisResult emptyManual(int channelIndex) {
        return new AnalysisResult(
                "Manual",
                channelIndex,
                0.0,
                0.0,
                new double[0],
                new double[0],
                new double[0],
                new double[0]
        );
    }

    public boolean isManualMode() {
        return "Manual".equalsIgnoreCase(mode);
    }

    public AnalysisResult copy() {
        return new AnalysisResult(
                mode,
                channelIndex,
                baseline,
                threshold,
                stimulusMarkersSec != null ? stimulusMarkersSec.clone() : null,
                peakMarkersSec != null ? peakMarkersSec.clone() : null,
                dipMarkersSec != null ? dipMarkersSec.clone() : null,
                slopes != null ? slopes.clone() : null
        );
    }

    public static AnalysisResult createEmptyManual(int channelIndex) {
        return new AnalysisResult(
                "Manual",
                channelIndex,
                0.0,
                0.0,
                new double[0],
                new double[0],
                new double[0],
                new double[0]
        );
    }



    public enum MarkerType {
        STIMULUS,   // Blue
        PEAK_START, // Green (t1, or manual point)
        DIP_END     // Amber (t2)
    }

    public static class MarkerSelection {
        public final MarkerType type;
        public final int pulseIndex;

        public MarkerSelection(MarkerType type, int pulseIndex) {
            this.type = type;
            this.pulseIndex = pulseIndex;
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof MarkerSelection other)) return false;
            return this.type == other.type && this.pulseIndex == other.pulseIndex;
        }

        @Override
        public int hashCode() {
            return Objects.hash(type, pulseIndex);
        }
    }

    /**
     * Manual mode: adds a single point at timeSec, keeping points sorted chronologically.
     * Returns the index of the newly inserted point.
     */
    public int addManualPointSec(double timeSec, double[] trace, double sampleRate) {
        if (trace == null || trace.length == 0 || sampleRate <= 0) return -1;
        double maxTime = (trace.length - 1) / sampleRate;
        double clamped = Math.max(0.0, Math.min(maxTime, timeSec));

        double[] existing = (peakMarkersSec != null) ? peakMarkersSec : new double[0];
        int insertIdx = 0;
        while (insertIdx < existing.length && existing[insertIdx] < clamped) {
            insertIdx++;
        }

        double[] next = new double[existing.length + 1];
        System.arraycopy(existing, 0, next, 0, insertIdx);
        next[insertIdx] = clamped;
        System.arraycopy(existing, insertIdx, next, insertIdx + 1, existing.length - insertIdx);
        this.peakMarkersSec = next;
        return insertIdx;
    }

    /**
     * Automated modes (Replenishment / ThetaBurst): adds a ready-to-drag (t1, t2) pair
     * at the cursor without creating a fake blue stimulus artifact line.
     */
    public int addMeasurementPairSec(double t1Sec, double t2Sec, double[] trace, double sampleRate) {
        if (trace == null || trace.length == 0 || sampleRate <= 0) return -1;
        double maxTime = (trace.length - 1) / sampleRate;
        double minStep = 1.0 / sampleRate;

        double c1 = Math.max(0.0, Math.min(maxTime - minStep, t1Sec));
        double c2 = Math.max(c1 + minStep, Math.min(maxTime, t2Sec));

        double[] oldPeaks = (peakMarkersSec != null) ? peakMarkersSec : new double[0];
        double[] oldDips = (dipMarkersSec != null) ? dipMarkersSec : new double[0];
        double[] oldSlopes = (slopes != null) ? slopes : new double[0];

        int n = Math.min(oldPeaks.length, oldDips.length);
        int insertIdx = 0;
        while (insertIdx < n && oldPeaks[insertIdx] < c1) {
            insertIdx++;
        }

        this.peakMarkersSec = insertIntoArray(oldPeaks, n, insertIdx, c1);
        this.dipMarkersSec = insertIntoArray(oldDips, n, insertIdx, c2);
        this.slopes = insertIntoArray(oldSlopes, Math.min(n, oldSlopes.length), insertIdx, 0.0);

        recomputeSinglePulse(insertIdx, trace, sampleRate);
        return insertIdx;
    }

    /**
     * Removes a manual point (in Manual mode) or an entire (t1, t2) pair (in Automated modes).
     */
    public void removeEntryAt(int idx) {
        if (idx < 0) return;
        if (isManualMode()) {
            if (peakMarkersSec != null && idx < peakMarkersSec.length) {
                this.peakMarkersSec = removeFromArray(peakMarkersSec, idx);
            }
            return;
        }
        if (peakMarkersSec != null && idx < peakMarkersSec.length) {
            this.peakMarkersSec = removeFromArray(peakMarkersSec, idx);
        }
        if (dipMarkersSec != null && idx < dipMarkersSec.length) {
            this.dipMarkersSec = removeFromArray(dipMarkersSec, idx);
        }
        if (slopes != null && idx < slopes.length) {
            this.slopes = removeFromArray(slopes, idx);
        }
    }

    public int updateMarkerTime(MarkerType type, int idx, double newTimeSec, double[] trace, double sampleRate) {
        if (trace == null || trace.length == 0 || sampleRate <= 0) return idx;

        double maxTime = (trace.length - 1) / sampleRate;
        newTimeSec = Math.max(0.0, Math.min(maxTime, newTimeSec));

        if (isManualMode()) {
            if (peakMarkersSec != null && idx >= 0 && idx < peakMarkersSec.length) {
                peakMarkersSec[idx] = newTimeSec;
                int cur = idx;
                while (cur > 0 && peakMarkersSec[cur] < peakMarkersSec[cur - 1]) {
                    double tmp = peakMarkersSec[cur - 1];
                    peakMarkersSec[cur - 1] = peakMarkersSec[cur];
                    peakMarkersSec[cur] = tmp;
                    cur--;
                }
                while (cur < peakMarkersSec.length - 1 && peakMarkersSec[cur] > peakMarkersSec[cur + 1]) {
                    double tmp = peakMarkersSec[cur + 1];
                    peakMarkersSec[cur + 1] = peakMarkersSec[cur];
                    peakMarkersSec[cur] = tmp;
                    cur++;
                }
                return cur;
            }
            return idx;
        }

        switch (type) {
            case STIMULUS -> {
                if (stimulusMarkersSec != null && idx >= 0 && idx < stimulusMarkersSec.length) {
                    stimulusMarkersSec[idx] = newTimeSec;
                }
            }
            case PEAK_START -> {
                if (peakMarkersSec != null && idx >= 0 && idx < peakMarkersSec.length) {
                    if (dipMarkersSec != null && idx < dipMarkersSec.length && dipMarkersSec[idx] > 0
                            && newTimeSec >= dipMarkersSec[idx]) {
                        newTimeSec = dipMarkersSec[idx] - (1.0 / sampleRate);
                    }
                    peakMarkersSec[idx] = newTimeSec;
                }
            }
            case DIP_END -> {
                if (dipMarkersSec != null && idx >= 0 && idx < dipMarkersSec.length) {
                    if (peakMarkersSec != null && idx < peakMarkersSec.length && peakMarkersSec[idx] > 0
                            && newTimeSec <= peakMarkersSec[idx]) {
                        newTimeSec = peakMarkersSec[idx] + (1.0 / sampleRate);
                    }
                    dipMarkersSec[idx] = newTimeSec;
                }
            }
        }

        recomputeSinglePulse(idx, trace, sampleRate);
        return idx;
    }


    private void recomputeSinglePulse(int idx, double[] trace, double sampleRate) {
        if (slopes == null || idx < 0 || idx >= slopes.length) return;
        if (peakMarkersSec == null || dipMarkersSec == null
                || idx >= peakMarkersSec.length || idx >= dipMarkersSec.length) return;

        double t1 = peakMarkersSec[idx];
        double t2 = dipMarkersSec[idx];
        if (t1 <= 0 || t2 <= t1) return;

        int i1 = Math.max(0, Math.min(trace.length - 1, (int) Math.round(t1 * sampleRate)));
        int i2 = Math.max(0, Math.min(trace.length - 1, (int) Math.round(t2 * sampleRate)));
        if (i2 <= i1) return;

        double y1 = trace[i1];
        double y2 = trace[i2];
        double dtMs = (t2 - t1) * 1000.0;

        if ("ThetaBurst".equalsIgnoreCase(mode)) {
            int numSamples = 0;
            double sumY = 0.0;
            for (int s = i1; s < i2; s++) {
                sumY += trace[s];
                numSamples++;
            }
            double meanY = numSamples > 0 ? (sumY / numSamples) : ((y1 + y2) / 2.0);
            slopes[idx] = (((y1 + y2) / 2.0) - meanY) * dtMs;
        } else {
            slopes[idx] = (y2 - y1) / dtMs;
        }
    }

    private static double[] insertIntoArray(double[] src, int validLen, int insertIdx, double val) {
        int len = Math.min(src.length, validLen);
        int safeIdx = Math.max(0, Math.min(len, insertIdx));
        double[] dst = new double[len + 1];
        System.arraycopy(src, 0, dst, 0, safeIdx);
        dst[safeIdx] = val;
        System.arraycopy(src, safeIdx, dst, safeIdx + 1, len - safeIdx);
        return dst;
    }

    private static double[] removeFromArray(double[] src, int removeIdx) {
        if (removeIdx < 0 || removeIdx >= src.length) return src;
        double[] dst = new double[src.length - 1];
        System.arraycopy(src, 0, dst, 0, removeIdx);
        System.arraycopy(src, removeIdx + 1, dst, removeIdx, src.length - removeIdx - 1);
        return dst;
    }

    public String getMode() { return mode; }
    public int getChannelIndex() { return channelIndex; }
    public double getBaseline() { return baseline; }
    public double getThreshold() { return threshold; }
    public double[] getStimulusMarkersSec() { return stimulusMarkersSec; }
    public double[] getPeakMarkersSec() { return peakMarkersSec; }
    public double[] getDipMarkersSec() { return dipMarkersSec; }
    public double[] getSlopes() { return slopes; }
}
