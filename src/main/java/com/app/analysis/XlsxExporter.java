package com.app.analysis;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class XlsxExporter {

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
            if (opts.includeX()) headers.add(tag + " X (ms)");
            if (opts.includeY()) headers.add(tag + " Y");
            if (opts.includeSlope()) headers.add(tag + " Pair Slope (units/ms)");
            if (opts.includeMeanY()) headers.add(tag + " Pair Mean Y");
            if (opts.includeArea()) headers.add(tag + " Pair Area (units*ms)");
        } else {
            if (opts.includeX()) {
                headers.add(tag + " t1 (ms)");
                headers.add(tag + " t2 (ms)");
            }
            if (opts.includeY()) {
                headers.add(tag + " y1");
                headers.add(tag + " y2");
            }
            if (opts.includeSlope()) headers.add(tag + " Slope (units/ms)");
            if (opts.includeMeanY()) headers.add(tag + " Mean Y");
            if (opts.includeArea()) headers.add(tag + " Area (units*ms)");
        }

        List<String[]> rowsData = CsvExporter.buildFormattedRows(trace, sampleRateHz, result, opts);

        try (Workbook wb = openOrCreateWorkbook(outputFile)) {
            Sheet sheet = wb.getNumberOfSheets() > 0 ? wb.getSheetAt(0) : wb.createSheet("Results");
            Row headerRow = getOrCreateRow(sheet, 0);

            int startCol = Math.max(0, (int) headerRow.getLastCellNum());
            if (startCol == 0) {
                Cell indexCell = headerRow.createCell(0);
                indexCell.setCellValue(isManual ? "Point" : "Pulse");
                indexCell.setCellStyle(createHeaderStyle(wb));
                startCol = 1;
            }

            CellStyle headerStyle = createHeaderStyle(wb);
            for (int c = 0; c < headers.size(); c++) {
                Cell hCell = headerRow.createCell(startCol + c);
                hCell.setCellValue(headers.get(c));
                hCell.setCellStyle(headerStyle);
            }

            for (int r = 0; r < rowsData.size(); r++) {
                Row row = getOrCreateRow(sheet, r + 1);
                if (row.getCell(0) == null) {
                    row.createCell(0).setCellValue(r + 1);
                }

                String[] vals = rowsData.get(r);
                for (int c = 0; c < vals.length; c++) {
                    String s = vals[c];
                    if (s == null || s.isEmpty()) continue;
                    Cell cell = row.createCell(startCol + c);
                    try {
                        cell.setCellValue(Double.parseDouble(s));
                    } catch (NumberFormatException ex) {
                        cell.setCellValue(s);
                    }
                }
            }

            try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                wb.write(fos);
            }
        }
    }

    private static Workbook openOrCreateWorkbook(File outFile) throws IOException {
        if (outFile.exists() && outFile.length() > 0) {
            try (FileInputStream fis = new FileInputStream(outFile)) {
                return new XSSFWorkbook(fis);
            }
        }
        return new XSSFWorkbook();
    }

    private static Row getOrCreateRow(Sheet sheet, int rowIdx) {
        Row row = sheet.getRow(rowIdx);
        return (row != null) ? row : sheet.createRow(rowIdx);
    }

    private static CellStyle createHeaderStyle(Workbook wb) {
        CellStyle style = wb.createCellStyle();
        Font font = wb.createFont();
        font.setBold(true);
        style.setFont(font);
        return style;
    }
}
