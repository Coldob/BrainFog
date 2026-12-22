package com.app.analysis;

import java.util.ArrayList;
import java.util.List;

public class SlopeAnalyzer {

    public static class SlopeDetectionOutput {
        public final double[] slopes;
        public final double[] peakTimesSec; // Green markers
        public final double[] dipTimesSec;  // Black markers

        public SlopeDetectionOutput(int count) {
            this.slopes = new double[count];
            this.peakTimesSec = new double[count];
            this.dipTimesSec = new double[count];
        }
    }

    /**
     * Finds optimal response peak (green) and synaptic dip (black) pairs following each stimulus marker
     * using steepest negative slope weighted by a Gaussian time-separation score.
     */
    public static SlopeDetectionOutput analyze(double[] y,
                                               double[] stimulusMarkersSec,
                                               int frontBufferSamples,
                                               int proximityLimitSamples,
                                               double sampleRateHz) {
        int points = stimulusMarkersSec.length;
        SlopeDetectionOutput out = new SlopeDetectionOutput(points);
        if (y == null || y.length == 0 || points == 0) {
            return out;
        }

        int trainCutoff = Math.max(0, points - 9);
        int trainWindowSamples = (int) Math.round(0.0095 * sampleRateHz);   // 9.5 ms (95 @ 10 kHz)
        int recoveryWindowSamples = (int) Math.round(0.0300 * sampleRateHz); // 30.0 ms (300 @ 10 kHz)

        // Gaussian target centered at 3.0 ms separation with 1.5 ms sigma
        double targetSepMs = 3.0;
        double sigmaSepMs = 1.5;

        for (int i = 0; i < points; i++) {
            boolean isTrainPulse = (i < trainCutoff);
            int windowLength = isTrainPulse ? trainWindowSamples : recoveryWindowSamples;
            double distanceWeight = isTrainPulse ? 125.0 : 75.0;

            int stimSample = (int) Math.round(stimulusMarkersSec[i] * sampleRateHz);
            int searchStart = Math.max(5, stimSample + frontBufferSamples);
            int searchEnd = Math.min(y.length - 6, stimSample + windowLength);

            List<Integer> dips = new ArrayList<>();
            List<Integer> peaks = new ArrayList<>();

            for (int s = searchStart; s < searchEnd; s++) {
                if (y[s] <= y[s - 1] && y[s] <= y[s + 1] && y[s] <= y[s - 5] && y[s] <= y[s + 5]) {
                    dips.add(s);
                }
                if (y[s] >= y[s - 1] && y[s] >= y[s + 1] && y[s] >= y[s - 5] && y[s] >= y[s + 5]) {
                    peaks.add(s);
                }
            }

            // Pass 1: Find steepest downward slope (most negative) across valid peak -> dip pairs
            double steepestNegativeSlope = 0.0;
            for (int dipIdx : dips) {
                for (int peakIdx : peaks) {
                    if (dipIdx > peakIdx && (dipIdx - peakIdx) > proximityLimitSamples) {
                        double slope = (y[dipIdx] - y[peakIdx]) / (dipIdx - peakIdx);
                        if (slope < steepestNegativeSlope) {
                            steepestNegativeSlope = slope;
                        }
                    }
                }
            }

            if (steepestNegativeSlope == 0.0) {
                continue;
            }

            // Pass 2: Score each pair by normalized slope steepness + Gaussian separation bonus
            double bestScore = Double.NEGATIVE_INFINITY;
            for (int dipIdx : dips) {
                for (int peakIdx : peaks) {
                    int sampleDiff = dipIdx - peakIdx;
                    if (sampleDiff > proximityLimitSamples) {
                        double slope = (y[dipIdx] - y[peakIdx]) / sampleDiff;
                        double slopeScore = (slope / steepestNegativeSlope) * 100.0;

                        double diffMs = (sampleDiff / sampleRateHz) * 1000.0;
                        double z = (diffMs - targetSepMs) / sigmaSepMs;
                        double distanceScore = distanceWeight * Math.exp(-0.5 * z * z);

                        double totalScore = slopeScore + distanceScore;
                        if (totalScore > bestScore) {
                            bestScore = totalScore;
                            out.slopes[i] = slope;
                            out.peakTimesSec[i] = peakIdx / sampleRateHz;
                            out.dipTimesSec[i] = dipIdx / sampleRateHz;
                        }
                    }
                }
            }
        }

        return out;
    }
}
