package com.app.analysis;

public class AbfRecording {
    private final String fileName;
    private final String formatVersion;     // "ABF1" or "ABF2"
    private final int channelCount;
    private final double sampleIntervalSec;
    private final double sampleRateHz;
    private final String[] channelNames;
    private final String[] channelUnits;
    private final double[][] channelData;   // [channelIndex][sampleIndex]

    public AbfRecording(String fileName,
                        String formatVersion,
                        int channelCount,
                        double sampleIntervalSec,
                        String[] channelNames,
                        String[] channelUnits,
                        double[][] channelData) {
        this.fileName = fileName;
        this.formatVersion = formatVersion;
        this.channelCount = channelCount;
        this.sampleIntervalSec = sampleIntervalSec;
        this.sampleRateHz = sampleIntervalSec > 0 ? (1.0 / sampleIntervalSec) : 0;
        this.channelNames = channelNames;
        this.channelUnits = channelUnits;
        this.channelData = channelData;
    }

    public String getFileName() { return fileName; }
    public String getFormatVersion() { return formatVersion; }
    public int getChannelCount() { return channelCount; }
    public double getSampleIntervalSec() { return sampleIntervalSec; }
    public double getSampleRateHz() { return sampleRateHz; }
    public String[] getChannelNames() { return channelNames; }
    public String[] getChannelUnits() { return channelUnits; }
    public double[][] getChannelData() { return channelData; }
    public double[] getChannel(int index) { return channelData[index]; }

    public int getSamplesPerChannel() {
        return channelData.length > 0 ? channelData[0].length : 0;
    }
}
