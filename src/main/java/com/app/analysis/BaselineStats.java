package com.app.analysis;

import java.util.Arrays;

public class BaselineStats {
    private final double baseline;
    private final double noiseSigma;
    private final double peakThreshold;

    public BaselineStats(double baseline, double noiseSigma, double peakThreshold) {
        this.baseline = baseline;
        this.noiseSigma = noiseSigma;
        this.peakThreshold = peakThreshold;
    }

    public double getBaseline() {
        return baseline;
    }

    public double getNoiseSigma() {
        return noiseSigma;
    }

    public double getPeakThreshold() {
        return peakThreshold;
    }

    /**
     * Computes robust baseline (median) and noise floor (MAD-estimated sigma),
     * then sets the stimulus detection threshold at baseline + zScore * noiseSigma.
     */
    public static BaselineStats analyze(double[] signal, double zScore) {
        if (signal == null || signal.length == 0) {
            return new BaselineStats(0.0, 0.0, 0.0);
        }

        double[] sorted = signal.clone();
        Arrays.sort(sorted);

        double median = percentileSorted(sorted, 0.50);

        // Compute Median Absolute Deviation (MAD) from baseline
        double[] absDevs = new double[signal.length];
        for (int i = 0; i < signal.length; i++) {
            absDevs[i] = Math.abs(signal[i] - median);
        }
        Arrays.sort(absDevs);

        double mad = percentileSorted(absDevs, 0.50);
        // 1.4826 scales MAD to match standard deviation for Gaussian baseline noise
        double robustSigma = 1.4826 * mad;

        // Fallback if signal is ultra-clean/quantized and MAD is 0
        if (robustSigma == 0.0) {
            double q75 = percentileSorted(sorted, 0.75);
            double q25 = percentileSorted(sorted, 0.25);
            robustSigma = Math.max(1e-6, (q75 - q25) / 1.349);
        }

        double threshold = median + (zScore * robustSigma);
        return new BaselineStats(median, robustSigma, threshold);
    }

    private static double percentileSorted(double[] sorted, double fraction) {
        int idx = (int) Math.round(fraction * (sorted.length - 1));
        idx = Math.max(0, Math.min(sorted.length - 1, idx));
        return sorted[idx];
    }
}
