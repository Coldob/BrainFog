package com.app.analysis;

public class SignalSmoother {

    public static double[] downsampleAverage(double[] signal) {
        return downsampleAverage(signal, 5);
    }

    public static double[] downsampleAverage(double[] signal, int binSize) {
        if (signal == null || signal.length == 0 || binSize <= 1) {
            return signal == null ? new double[0] : signal.clone();
        }

        int outLength = (int) Math.ceil((double) signal.length / binSize);
        double[] smoothed = new double[outLength];

        for (int i = 0; i < signal.length; i += binSize) {
            int limit = Math.min(binSize, signal.length - i);
            double sum = 0.0;
            for (int j = 0; j < limit; j++) {
                sum += signal[i + j];
            }
            smoothed[i / binSize] = sum / limit;
        }
        return smoothed;
    }
}
