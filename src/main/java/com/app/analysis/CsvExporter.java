package com.app.analysis;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class CsvExporter {

    public static void export(File outputFile,
                              AbfRecording recording,
                              AnalysisResult result,
                              ExportOptions opts) throws IOException {
        if (outputFile == null) {
            throw new IOException("No output file specified.");
        }
        if (opts == null || !opts.hasAnySelection()) {
            throw new IOException("Select at least one export column (X, Y, Slope, Mean Y, or Area).");
        }

        File parent = outputFile.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }

        double[] trace = recording.getChannel(result.getChannelIndex());
        double sampleRateHz = recording.getSampleRateHz();
        String tag = recording.getFileName() + " (Ch " + result.getChannelIndex() + ")";
        boolean isManual = result.isManualMode();

        List<String> headers = new ArrayList<>();
        if (isManual) {
            if (opts.includeX()) headers.add(sanitizeCsvCell(tag + " X (ms)"));
            if (opts.includeY()) headers.add(sanitizeCsvCell(tag + " Y"));
            if (opts.includeSlope()) headers.add(sanitizeCsvCell(tag + " Pair Slope (units/ms)"));
            if (opts.includeMeanY()) headers.add(sanitizeCsvCell(tag + " Pair Mean Y"));
            if (opts.includeArea()) headers.add(sanitizeCsvCell(tag + " Pair Area (units*ms)"));
        } else {
            if (opts.includeX()) {
                headers.add(sanitizeCsvCell(tag + " t1 (ms)"));
                headers.add(sanitizeCsvCell(tag + " t2 (ms)"));
            }
            if (opts.includeY()) {
                headers.add(sanitizeCsvCell(tag + " y1"));
                headers.add(sanitizeCsvCell(tag + " y2"));
            }
            if (opts.includeSlope()) headers.add(sanitizeCsvCell(tag + " Slope (units/ms)"));
            if (opts.includeMeanY()) headers.add(sanitizeCsvCell(tag + " Mean Y"));
            if (opts.includeArea()) headers.add(sanitizeCsvCell(tag + " Area (units*ms)"));
        }

        int colWidth = headers.size();
        String blockHeader = String.join(",", headers);
        List<String[]> rowsData = buildFormattedRows(trace, sampleRateHz, result, opts);
        int count = rowsData.size();

        Path path = outputFile.toPath();
        List<String> outLines = new ArrayList<>();
        String emptyBlock = ",".repeat(Math.max(0, colWidth - 1));

        if (outputFile.exists() && outputFile.length() > 0) {
            List<String> existingLines = Files.readAllLines(path, StandardCharsets.UTF_8);
            int existingColCount = existingLines.get(0).split(",", -1).length;
            int totalRows = Math.max(existingLines.size(), count + 1);

            for (int row = 0; row < totalRows; row++) {
                String baseRow;
                if (row < existingLines.size()) {
                    baseRow = existingLines.get(row);
                } else {
                    StringBuilder pad = new StringBuilder(String.valueOf(row));
                    for (int c = 1; c < existingColCount; c++) {
                        pad.append(",");
                    }
                    baseRow = pad.toString();
                }

                if (row == 0) {
                    outLines.add(baseRow + "," + blockHeader);
                } else {
                    int idx = row - 1;
                    String block = (idx < count) ? String.join(",", rowsData.get(idx)) : emptyBlock;
                    outLines.add(baseRow + "," + block);
                }
            }
        } else {
            String indexHeader = isManual ? "Point" : "Pulse";
            outLines.add(indexHeader + "," + blockHeader);
            for (int i = 0; i < count; i++) {
                outLines.add((i + 1) + "," + String.join(",", rowsData.get(i)));
            }
        }

        Files.write(path, outLines, StandardCharsets.UTF_8);
    }

    static List<String[]> buildFormattedRows(double[] trace,
                                             double sampleRateHz,
                                             AnalysisResult result,
                                             ExportOptions opts) {
        List<String[]> rows = new ArrayList<>();
        double[] t1Arr = result.getPeakMarkersSec();
        if (t1Arr == null || t1Arr.length == 0) return rows;

        if (result.isManualMode()) {
            for (int i = 0; i < t1Arr.length; i++) {
                List<String> cells = new ArrayList<>();
                double t = t1Arr[i];
                int idx = clampIndex((int) Math.round(t * sampleRateHz), trace.length);
                double y = trace.length > 0 ? trace[idx] : 0.0;

                if (opts.includeX()) cells.add(String.format("%.4f", t * 1000.0));
                if (opts.includeY()) cells.add(String.format("%.6f", y));

                // Pairwise metrics for consecutive pairs (0-1, 2-3, ...); safely blank on odd trailing point
                boolean isPairStart = (i % 2 == 0) && (i + 1 < t1Arr.length);
                if (isPairStart) {
                    double tNext = t1Arr[i + 1];
                    int idxNext = clampIndex((int) Math.round(tNext * sampleRateHz), trace.length);
                    double yNext = trace.length > 0 ? trace[idxNext] : 0.0;
                    double dtMs = (tNext - t) * 1000.0;

                    double slope = (dtMs > 0) ? ((yNext - y) / dtMs) : Double.NaN;
                    double meanY = computeMeanY(trace, idx, idxNext, y, yNext);
                    double area = (((y + yNext) / 2.0) - meanY) * dtMs;

                    if (opts.includeSlope()) cells.add(Double.isFinite(slope) ? String.format("%.6f", slope) : "");
                    if (opts.includeMeanY()) cells.add(String.format("%.6f", meanY));
                    if (opts.includeArea()) cells.add(String.format("%.6f", area));
                } else {
                    if (opts.includeSlope()) cells.add("");
                    if (opts.includeMeanY()) cells.add("");
                    if (opts.includeArea()) cells.add("");
                }
                rows.add(cells.toArray(new String[0]));
            }
        } else {
            double[] t2Arr = result.getDipMarkersSec();
            int count = Math.min(t1Arr.length, t2Arr != null ? t2Arr.length : 0);

            for (int i = 0; i < count; i++) {
                List<String> cells = new ArrayList<>();
                double t1 = t1Arr[i];
                double t2 = t2Arr[i];
                boolean valid = (t1 >= 0 && t2 > t1 && trace.length > 0);

                if (!valid) {
                    if (opts.includeX()) { cells.add(""); cells.add(""); }
                    if (opts.includeY()) { cells.add(""); cells.add(""); }
                    if (opts.includeSlope()) cells.add("");
                    if (opts.includeMeanY()) cells.add("");
                    if (opts.includeArea()) cells.add("");
                    rows.add(cells.toArray(new String[0]));
                    continue;
                }

                int idx1 = clampIndex((int) Math.round(t1 * sampleRateHz), trace.length);
                int idx2 = clampIndex((int) Math.round(t2 * sampleRateHz), trace.length);
                double y1 = trace[idx1];
                double y2 = trace[idx2];
                double dtMs = (t2 - t1) * 1000.0;

                double slope = (dtMs > 0) ? ((y2 - y1) / dtMs) : Double.NaN;
                double meanY = computeMeanY(trace, idx1, idx2, y1, y2);
                double area = (((y1 + y2) / 2.0) - meanY) * dtMs;

                if (opts.includeX()) {
                    cells.add(String.format("%.4f", t1 * 1000.0));
                    cells.add(String.format("%.4f", t2 * 1000.0));
                }
                if (opts.includeY()) {
                    cells.add(String.format("%.6f", y1));
                    cells.add(String.format("%.6f", y2));
                }
                if (opts.includeSlope()) cells.add(Double.isFinite(slope) ? String.format("%.6f", slope) : "");
                if (opts.includeMeanY()) cells.add(String.format("%.6f", meanY));
                if (opts.includeArea()) cells.add(String.format("%.6f", area));

                rows.add(cells.toArray(new String[0]));
            }
        }
        return rows;
    }

    private static double computeMeanY(double[] trace, int idx1, int idx2, double y1, double y2) {
        int lo = Math.min(idx1, idx2);
        int hi = Math.max(idx1, idx2);
        int numSamples = 0;
        double sumY = 0.0;
        for (int s = lo; s < hi && s < trace.length; s++) {
            sumY += trace[s];
            numSamples++;
        }
        return numSamples > 0 ? (sumY / numSamples) : ((y1 + y2) / 2.0);
    }

    private static int clampIndex(int idx, int length) {
        return Math.max(0, Math.min(length - 1, idx));
    }

    private static String sanitizeCsvCell(String text) {
        if (text == null) return "";
        if (text.contains(",") || text.contains("\"")) {
            return "\"" + text.replace("\"", "\"\"") + "\"";
        }
        return text;
    }
}
