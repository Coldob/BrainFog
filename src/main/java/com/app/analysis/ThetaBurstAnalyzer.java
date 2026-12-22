package com.app.analysis;

public class ThetaBurstAnalyzer {

    public static class ThetaDetectionOutput {
        public final double[] frontTimesSec; // Start of fEPSP chord (Green marker)
        public final double[] rearTimesSec;  // End of fEPSP chord (Amber marker)
        public final double[] areasMsMv;     // Integrated negative area (units * ms)
        public final double[] troughValues;  // Minimum value inside each chord

        public ThetaDetectionOutput(int count) {
            this.frontTimesSec = new double[count];
            this.rearTimesSec = new double[count];
            this.areasMsMv = new double[count];
            this.troughValues = new double[count];
        }
    }

    /**
     * Detects fEPSP onset (frontPoint) and recovery (rearPoint) boundaries for each ThetaBurst pulse
     * by maximizing chord-enclosed negative area, trough capture, and a Gaussian duration prior (~5.81 ms).
     */
    public static ThetaDetectionOutput analyze(double[] y,
                                               double[] stimulusMarkersSec,
                                               int frontBufferSamples,
                                               int minPeakDistanceSamples,
                                               double sampleRateHz) {
        int points = stimulusMarkersSec.length;
        ThetaDetectionOutput out = new ThetaDetectionOutput(points);
        if (y == null || y.length == 0 || points == 0 || sampleRateHz <= 0) {
            return out;
        }

        double sampleIntervalSec = 1.0 / sampleRateHz;
        int guardBeforeNextStim = Math.max(1, (int) Math.round(0.0005 * sampleRateHz)); // 0.5 ms
        int fourthPulseWindow = Math.max(10, (int) Math.round(0.015 * sampleRateHz));   // 15 ms for 4th burst pulse

        // Empirical duration prior from your baseline ThetaBurst calibration
        final double targetDurationMs = 5.808506401;
        final double sigmaDurationMs = 1.357564155;

        for (int x = 0; x < points; x++) {
            int stimSample = (int) Math.round(stimulusMarkersSec[x] * sampleRateHz);
            int startIdx = Math.max(0, stimSample + frontBufferSamples);

            int endIdx;
            boolean isFourthInBurst = ((x + 1) % 4 == 0);
            if (isFourthInBurst || x + 1 >= points) {
                endIdx = Math.min(y.length - 1, stimSample + fourthPulseWindow);
            } else {
                int nextStimSample = (int) Math.round(stimulusMarkersSec[x + 1] * sampleRateHz);
                endIdx = Math.min(y.length - 1, nextStimSample - guardBeforeNextStim);
            }

            int windowLen = endIdx - startIdx;
            if (windowLen <= minPeakDistanceSamples + 1) {
                continue;
            }


            double[] prefixSum = new double[windowLen + 1];
            double windowMinY = Double.POSITIVE_INFINITY;
            for (int i = 0; i < windowLen; i++) {
                double val = y[startIdx + i];
                prefixSum[i + 1] = prefixSum[i] + val;
                if (val < windowMinY) {
                    windowMinY = val;
                }
            }

            double maxAreaSamples = 0.0;
            for (int f = 0; f < windowLen; f++) {
                double yF = y[startIdx + f];
                for (int r = f + minPeakDistanceSamples + 1; r < windowLen; r++) {
                    double yR = y[startIdx + r];
                    double area = computeChordAreaSamples(prefixSum, f, r, yF, yR);
                    if (area > maxAreaSamples) {
                        maxAreaSamples = area;
                    }
                }
            }

            if (maxAreaSamples <= 0.0) {
                continue;
            }

            // Pass 2: Score each candidate pair using Area (150) + Trough Depth (50) + Gaussian Duration (50)
            double bestScore = Double.NEGATIVE_INFINITY;
            for (int f = 0; f < windowLen; f++) {
                double yF = y[startIdx + f];
                double runningMinY = yF;

                for (int r = f + 1; r < windowLen; r++) {
                    double yCurr = y[startIdx + r];
                    if (yCurr < runningMinY) {
                        runningMinY = yCurr;
                    }

                    int sampleSpan = r - f;
                    if (sampleSpan <= minPeakDistanceSamples) {
                        continue;
                    }

                    double rawArea = computeChordAreaSamples(prefixSum, f, r, yF, yCurr);
                    if (rawArea <= 0.0) {
                        continue;
                    }

                    double areaScore = (rawArea / maxAreaSamples) * 150.0;

                    double actualDurationMs = sampleSpan * sampleIntervalSec * 1000.0;
                    double z = (actualDurationMs - targetDurationMs) / sigmaDurationMs;
                    double durationScore = 50.0 * Math.exp(-0.5 * z * z);

                    double yScore = 0.0;
                    if (windowMinY != 0.0 && runningMinY != 0.0) {
                        if (Math.abs(runningMinY) < Math.abs(windowMinY)) {
                            yScore = (runningMinY / windowMinY) * 50.0;
                        } else {
                            yScore = (windowMinY / runningMinY) * 50.0;
                        }
                    }

                    double totalScore = areaScore + durationScore + yScore;
                    if (totalScore > bestScore) {
                        bestScore = totalScore;
                        out.frontTimesSec[x] = (startIdx + f) * sampleIntervalSec;
                        out.rearTimesSec[x] = (startIdx + r) * sampleIntervalSec;
                        // Convert sample-sum area into physical units * ms
                        out.areasMsMv[x] = rawArea * sampleIntervalSec * 1000.0;
                        out.troughValues[x] = runningMinY;
                    }
                }
            }
        }

        return out;
    }

    /**
     * Computes sum_{k=f}^{r-1} [ (yF + ((yR - yF)/(r - f))*(k - f)) - y[k] ]
     */
    private static double computeChordAreaSamples(double[] prefixSum, int f, int r, double yF, double yR) {
        int n = r - f;
        double chordSum = 0.5 * n * (yF + yR) - 0.5 * (yR - yF);
        double signalSum = prefixSum[r] - prefixSum[f];
        return chordSum - signalSum;
    }
}
