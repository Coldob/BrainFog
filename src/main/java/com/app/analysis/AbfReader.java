package com.app.analysis;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

public class AbfReader {

    private static final int BLOCK_SIZE = 512;

    public static AbfRecording read(File file) throws IOException {
        if (file == null || !file.exists()) {
            throw new IOException("ABF file does not exist.");
        }

        byte[] bytes = Files.readAllBytes(file.toPath());
        if (bytes.length < 512) {
            throw new IOException("File is too small to be a valid ABF file.");
        }

        String signature = new String(bytes, 0, 4, StandardCharsets.US_ASCII);
        ByteBuffer buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);

        if ("ABF ".equals(signature)) {
            return readAbf1(file.getName(), buf);
        } else if ("ABF2".equals(signature)) {
            return readAbf2(file.getName(), buf);
        } else {
            throw new IOException("Unsupported or invalid ABF header signature: '" + signature + "'");
        }
    }

    // =========================================================================
    // ABF v1 Parser (pCLAMP 9 and earlier — fixed monolithic header)
    // =========================================================================
    private static AbfRecording readAbf1(String fileName, ByteBuffer buf) throws IOException {
        int totalSamples = buf.getInt(10);          // lActualAcqLength
        int dataStartBlock = buf.getInt(40);        // lDataSectionPtr
        short dataFormat = buf.getShort(100);       // nDataFormat: 0 = int16, 1 = float32
        int channelCount = buf.getShort(120);       // nADCNumChannels
        float sampleIntervalUs = buf.getFloat(122); // fADCSampleInterval (per channel, in µs)

        if (channelCount <= 0) {
            throw new IOException("Invalid channel count in ABF1 header: " + channelCount);
        }

        // In ABF1, fADCSampleInterval is per-channel (unlike ABF2 where sequence interval is divided by channels)
        double sampleIntervalSec = (sampleIntervalUs * channelCount) / 1_000_000.0;

        float fADCRange = buf.getFloat(244);
        int lADCResolution = buf.getInt(252);

        String[] channelNames = new String[channelCount];
        String[] channelUnits = new String[channelCount];
        double[] scaleFactors = new double[channelCount];
        double[] offsets = new double[channelCount];

        for (int i = 0; i < channelCount; i++) {
            // Logical-to-physical channel mapping table starts at offset 378 (16 shorts)
            int physCh = buf.getShort(378 + (i * 2));
            if (physCh < 0 || physCh >= 16) physCh = i;

            // Channel name (10 bytes each at offset 442) and units (8 bytes each at offset 602)
            channelNames[i] = readAscii(buf, 442 + (physCh * 10), 10);
            channelUnits[i] = readAscii(buf, 602 + (physCh * 8), 8);

            // Per-channel gain & offset arrays (16 floats each)
            float progGain = safeGain(buf.getFloat(730 + (physCh * 4)));
            float instScale = safeGain(buf.getFloat(922 + (physCh * 4)));
            float instOffset = buf.getFloat(986 + (physCh * 4));
            float sigGain = safeGain(buf.getFloat(1050 + (physCh * 4)));
            float sigOffset = buf.getFloat(1114 + (physCh * 4));

            short telegraphEnable = buf.getShort(4512 + (physCh * 2));
            float telegraphGain = (telegraphEnable == 1) ? safeGain(buf.getFloat(4544 + (physCh * 4))) : 1.0f;

            double scale = (double) fADCRange / lADCResolution;
            scale /= (instScale * sigGain * progGain * telegraphGain);

            scaleFactors[i] = scale;
            offsets[i] = instOffset - sigOffset;
        }

        int dataOffset = dataStartBlock * BLOCK_SIZE;
        double[][] splitData = extractSamples(buf, dataOffset, totalSamples, channelCount, dataFormat, scaleFactors, offsets);

        return new AbfRecording(fileName, "ABF1", channelCount, sampleIntervalSec, channelNames, channelUnits, splitData);
    }

    // =========================================================================
    // ABF v2 Parser (pCLAMP 10+ — dynamic section map starting at byte 76)
    // =========================================================================
    private static AbfRecording readAbf2(String fileName, ByteBuffer buf) throws IOException {
        short dataFormat = buf.getShort(30); // nDataFormat: 0 = int16, 1 = float32

        // Section Map entries (each is 16 bytes: int blockIndex, int byteSize, long numEntries)
        // ProtocolSection = byte 76, ADCSection = byte 92, DataSection = byte 236
        int protocolBlock = buf.getInt(76);
        int adcBlock = buf.getInt(92);
        int adcEntryBytes = buf.getInt(96);
        int channelCount = (int) buf.getLong(100);

        int dataStartBlock = buf.getInt(236);
        long totalSamples = buf.getLong(244);

        if (channelCount <= 0) {
            throw new IOException("Invalid channel count in ABF2 header: " + channelCount);
        }

        int protocolPos = protocolBlock * BLOCK_SIZE;
        float fADCSequenceInterval = buf.getFloat(protocolPos + 2); // µs between samples
        float fADCRange = buf.getFloat(protocolPos + 110);
        int lADCResolution = buf.getInt(protocolPos + 118);

        double sampleIntervalSec = fADCSequenceInterval / 1_000_000.0;

        int adcBasePos = adcBlock * BLOCK_SIZE;
        String[] channelNames = new String[channelCount];
        String[] channelUnits = new String[channelCount];
        double[] scaleFactors = new double[channelCount];
        double[] offsets = new double[channelCount];

        for (int i = 0; i < channelCount; i++) {
            int pos = adcBasePos + (i * adcEntryBytes);

            short telegraphEnable = buf.getShort(pos + 2);
            float telegraphGain = (telegraphEnable == 1) ? safeGain(buf.getFloat(pos + 6)) : 1.0f;
            float progGain = safeGain(buf.getFloat(pos + 28));
            float instScale = safeGain(buf.getFloat(pos + 40));
            float instOffset = buf.getFloat(pos + 44);
            float sigGain = safeGain(buf.getFloat(pos + 48));
            float sigOffset = buf.getFloat(pos + 52);

            channelNames[i] = "Ch " + i;
            channelUnits[i] = "";

            double scale = (double) fADCRange / lADCResolution;
            scale /= (instScale * sigGain * progGain * telegraphGain);

            scaleFactors[i] = scale;
            offsets[i] = instOffset - sigOffset;
        }

        int dataOffset = dataStartBlock * BLOCK_SIZE;
        double[][] splitData = extractSamples(buf, dataOffset, (int) totalSamples, channelCount, dataFormat, scaleFactors, offsets);

        return new AbfRecording(fileName, "ABF2", channelCount, sampleIntervalSec, channelNames, channelUnits, splitData);
    }

    // =========================================================================
    // Shared Sample Extraction & Helpers
    // =========================================================================
    private static double[][] extractSamples(ByteBuffer buf,
                                             int startOffset,
                                             int totalSamples,
                                             int channelCount,
                                             short dataFormat,
                                             double[] scaleFactors,
                                             double[] offsets) throws IOException {
        int samplesPerChannel = totalSamples / channelCount;
        double[][] splitData = new double[channelCount][samplesPerChannel];
        int pos = startOffset;

        for (int s = 0; s < samplesPerChannel; s++) {
            for (int ch = 0; ch < channelCount; ch++) {
                if (dataFormat == 1) {
                    // 32-bit IEEE float (already in physical units)
                    splitData[ch][s] = buf.getFloat(pos);
                    pos += 4;
                } else {
                    // 16-bit signed integer ADC count
                    short rawAdc = buf.getShort(pos);
                    pos += 2;
                    splitData[ch][s] = (rawAdc * scaleFactors[ch]) + offsets[ch];
                }
            }
        }
        return splitData;
    }

    private static float safeGain(float gain) {
        return (gain == 0.0f || Float.isNaN(gain)) ? 1.0f : gain;
    }

    private static String readAscii(ByteBuffer buf, int offset, int length) {
        byte[] strBytes = new byte[length];
        for (int i = 0; i < length; i++) {
            strBytes[i] = buf.get(offset + i);
        }
        return new String(strBytes, StandardCharsets.US_ASCII).trim();
    }
}
