package com.app.analysis;

public class StimulusDetector {

    /**
     * Detects stimulus artifact timestamps (in seconds) for the Replenishment protocol:
     * Returns exactly `pointCount` total markers (default 50):
     * - First (pointCount - 9) markers on the 100 Hz conditioning train (10 ms spacing)
     * - Skips remaining train pulses to the end of the 50-pulse train
     * - Next 7 markers on the 125 ms recovery pulses
     * - Final 2 markers at +1.125 s and +4.125 s after the 7th recovery pulse
     */
    public static double[] detectReplenishment(double[] signal, double threshold, int pointCount, double sampleRateHz) {
        if (signal == null || signal.length == 0 || pointCount <= 0) {
            return new double[0];
        }

        double[] markersSec = new double[pointCount];
        int startSearch = (int) Math.round(0.01 * sampleRateHz); // Skip first 10 ms
        int firstPeakIdx = findFirstPeakAbove(signal, threshold, Math.max(10, startSearch));
        if (firstPeakIdx < 0) {
            return new double[0];
        }

        double step10ms = 0.010 * sampleRateHz;     // 100 samples @ 10 kHz
        double step125ms = 0.125 * sampleRateHz;    // 1250 samples @ 10 kHz
        double gap1000ms = 1.000 * sampleRateHz;    // 10000 samples @ 10 kHz
        double gap4000ms = 4.000 * sampleRateHz;    // 40000 samples @ 10 kHz

        double currentSample = firstPeakIdx;
        int trainMarkers = Math.max(0, pointCount - 9);

        // 1. Conditioning train markers (e.g., 41 markers @ 10 ms spacing)
        for (int i = 0; i < trainMarkers; i++) {
            markersSec[i] = currentSample / sampleRateHz;
            currentSample += step10ms;
        }

        // Skip remaining pulses of the train + 125 ms to reach the 1st recovery pulse (0.715s)
        int skippedTrainPulses = Math.max(0, 50 - trainMarkers);
        currentSample += (skippedTrainPulses * step10ms) + step125ms;

        // 2. Next 7 recovery pulses (125 ms spacing: 0.715s -> 1.465s)
        int recoveryEnd = Math.max(trainMarkers, pointCount - 2);
        for (int i = trainMarkers; i < recoveryEnd; i++) {
            markersSec[i] = currentSample / sampleRateHz;
            currentSample += step125ms;
        }

        // currentSample is now 1.590s (125 ms past the 7th recovery pulse at 1.465s).
        // +1.000s lands at 2.590s (8th recovery pulse); +4.000s lands at 5.590s (9th recovery pulse).
        if (pointCount >= 2) {
            markersSec[pointCount - 2] = (currentSample + gap1000ms) / sampleRateHz;
        }
        if (pointCount >= 1) {
            markersSec[pointCount - 1] = (currentSample + gap4000ms) / sampleRateHz;
        }

        // Snap every predicted timestamp to the exact local stimulus artifact peak (±5 ms window)
        return snapToLocalMax(signal, markersSec, 0.005, sampleRateHz);
    }



    /**
     * Detects stimulus artifact timestamps (in seconds) for the ThetaBurst protocol:
     * 4-pulse bursts (auto-measured intra-burst ~10 ms & inter-burst ~170-200 ms spacing).
     */
    public static double[] detectThetaBurst(double[] signal, double threshold, int pointCount, double sampleRateHz) {
        double[] markersSec = new double[pointCount];
        if (signal == null || signal.length == 0 || pointCount <= 0) {
            return markersSec;
        }

        // Skip initial baseline (~200 ms, matching 17392 @ 86.956 kHz)
        int startSearch = (int) Math.round(0.20 * sampleRateHz);
        int firstPeakIdx = findFirstPeakAbove(signal, threshold, Math.max(10, startSearch));
        if (firstPeakIdx < 0) {
            return markersSec;
        }

        int minIntraSamples = (int) Math.round(0.0045 * sampleRateHz); // > 4.5 ms (~400 @ 87 kHz)
        int minInterSamples = (int) Math.round(0.055 * sampleRateHz);  // > 55 ms (~5000 @ 87 kHz)

        int secondPeakIdx = findNextPeakAfter(signal, threshold, firstPeakIdx, minIntraSamples);
        int smallGap = (secondPeakIdx > firstPeakIdx)
                ? (secondPeakIdx - firstPeakIdx)
                : (int) Math.round(0.010 * sampleRateHz);

        int fourthBurstPulseIdx = firstPeakIdx + (smallGap * 3);
        int nextBurstFirstIdx = findNextPeakAfter(signal, threshold, fourthBurstPulseIdx, minInterSamples);
        int largeGap = (nextBurstFirstIdx > fourthBurstPulseIdx)
                ? (nextBurstFirstIdx - fourthBurstPulseIdx) - smallGap
                : (int) Math.round(0.170 * sampleRateHz);

        int currentSample = firstPeakIdx;
        for (int i = 0; i < pointCount; i++) {
            markersSec[i] = currentSample / sampleRateHz;
            currentSample += smallGap;
            if ((i + 1) % 4 == 0) {
                currentSample += largeGap;
            }
        }

        // Snap predicted timestamps to the exact local stimulus artifact peak (±6 ms window)
        return snapToLocalMax(signal, markersSec, 0.006, sampleRateHz);
    }

    private static int findFirstPeakAbove(double[] y, double threshold, int startIdx) {
        int limit = y.length - 10;
        for (int i = Math.max(10, startIdx); i < limit; i++) {
            if (y[i] > threshold
                    && y[i] >= y[i - 1] && y[i] >= y[i + 1]
                    && y[i] >= y[i - 10] && y[i] >= y[i + 10]) {
                return i;
            }
        }
        return -1;
    }

    private static int findNextPeakAfter(double[] y, double threshold, int referenceIdx, int minDistanceSamples) {
        int start = referenceIdx + Math.max(1, minDistanceSamples);
        return findFirstPeakAbove(y, threshold, start);
    }

    private static double[] snapToLocalMax(double[] y, double[] markersSec, double halfWindowSec, double sampleRateHz) {
        double[] corrected = new double[markersSec.length];
        int halfWindowSamples = Math.max(1, (int) Math.round(halfWindowSec * sampleRateHz));

        for (int i = 0; i < markersSec.length; i++) {
            int center = (int) Math.round(markersSec[i] * sampleRateHz);
            if (center < 0 || center >= y.length) {
                corrected[i] = markersSec[i];
                continue;
            }

            int lo = Math.max(0, center - halfWindowSamples);
            int hi = Math.min(y.length - 1, center + halfWindowSamples);
            int bestIdx = center;
            double bestVal = y[center];

            for (int j = lo; j <= hi; j++) {
                if (y[j] > bestVal) {
                    bestVal = y[j];
                    bestIdx = j;
                }
            }
            corrected[i] = bestIdx / sampleRateHz;
        }
        return corrected;
    }
}
