package com.app.ui;

import com.app.analysis.*;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public class MainPanel extends JPanel {
    private final JToggleButton replenishmentBtn = new JToggleButton("Replenishment", true);
    private final JToggleButton thetaBurstBtn = new JToggleButton("ThetaBurst");
    private final JToggleButton manualBtn = new JToggleButton("Manual");

    private final DefaultListModel<BatchEntry> batchListModel = new DefaultListModel<>();
    private final JList<BatchEntry> batchFileList = new JList<>(batchListModel);
    private final JTextField outputFileField = new JTextField();

    private final JCheckBox exportXBox = new JCheckBox("X (Time)", false);
    private final JCheckBox exportYBox = new JCheckBox("Y (Amp)", false);
    private final JCheckBox exportSlopeBox = new JCheckBox("Slope", true);
    private final JCheckBox exportMeanYBox = new JCheckBox("Mean Y", false);
    private final JCheckBox exportAreaBox = new JCheckBox("Area", false);

    private final JSpinner pointCountSpinner = new JSpinner(new SpinnerNumberModel(50, 1, 100000, 1));
    private final JSpinner sigmaThresholdSpinner = new JSpinner(new SpinnerNumberModel(5.5, 1.0, 100.0, 0.5));
    private final JSpinner frontBufferMsSpinner = new JSpinner(new SpinnerNumberModel(1.0, 0.0, 1000.0, 0.1));
    private final JSpinner backBufferMsSpinner = new JSpinner(new SpinnerNumberModel(1.0, 0.0, 1000.0, 0.1));
    private final JSpinner proximityBufferMsSpinner = new JSpinner(new SpinnerNumberModel(1.0, 0.0, 1000.0, 0.1));

    private final JTextArea consoleArea = new JTextArea();
    private final JButton viewGraphBtn = new JButton("View / Edit Graphs");
    private final JButton runBtn = new JButton("Run Analysis");
    private final JButton exportCsvBtn = new JButton("Export Results");

    private GraphViewerDialog graphDialog;
    private File lastUsedDirectory = new File(System.getProperty("user.home"));

    public MainPanel() {
        setLayout(new BorderLayout(12, 12));
        setBorder(new EmptyBorder(16, 16, 16, 16));

        add(buildTopControlsPanel(), BorderLayout.NORTH);
        add(buildConsolePanel(), BorderLayout.CENTER);
        add(buildActionBar(), BorderLayout.SOUTH);

        wireEvents();
        log("UI initialized. Add one or more .abf files to begin.");
    }

    private JPanel buildTopControlsPanel() {
        JPanel container = new JPanel();
        container.setLayout(new BoxLayout(container, BoxLayout.Y_AXIS));

        // 1. Mode Selection Card
        JPanel modeCard = createCardPanel("Analysis Mode");
        modeCard.setLayout(new FlowLayout(FlowLayout.LEFT, 10, 6));
        ButtonGroup modeGroup = new ButtonGroup();
        modeGroup.add(replenishmentBtn);
        modeGroup.add(thetaBurstBtn);
        modeGroup.add(manualBtn);
        modeCard.add(replenishmentBtn);
        modeCard.add(thetaBurstBtn);
        modeCard.add(manualBtn);

        // 2. Batch Files & Output Card
        JPanel fileCard = createCardPanel("Batch Recordings & Output");
        fileCard.setLayout(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(6, 6, 6, 6);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        batchFileList.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        batchFileList.setVisibleRowCount(4);
        JScrollPane listScroll = new JScrollPane(batchFileList);
        listScroll.setPreferredSize(new Dimension(420, 96));

        JPanel listBtnCol = new JPanel(new GridLayout(3, 1, 0, 4));
        JButton addFilesBtn = new JButton("Add Files...");
        JButton removeFileBtn = new JButton("Remove");
        JButton clearFilesBtn = new JButton("Clear");
        listBtnCol.add(addFilesBtn);
        listBtnCol.add(removeFileBtn);
        listBtnCol.add(clearFilesBtn);

        addFilesBtn.addActionListener(e -> chooseInputFiles());
        removeFileBtn.addActionListener(e -> removeSelectedFiles());
        clearFilesBtn.addActionListener(e -> clearAllFiles());

        outputFileField.setEditable(false);
        outputFileField.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, "Select output destination (.csv or .xlsx)...");
        JButton browseOutputBtn = new JButton("Browse...");
        browseOutputBtn.addActionListener(e -> chooseOutputFile());

        JPanel exportColsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        exportColsRow.add(exportXBox);
        exportColsRow.add(exportYBox);
        exportColsRow.add(exportSlopeBox);
        exportColsRow.add(exportMeanYBox);
        exportColsRow.add(exportAreaBox);

        // Row 0: Batch File List
        gbc.gridx = 0; gbc.gridy = 0; gbc.weightx = 0; gbc.anchor = GridBagConstraints.NORTHWEST;
        fileCard.add(new JLabel("ABF Queue:"), gbc);
        gbc.gridx = 1; gbc.weightx = 1.0; gbc.fill = GridBagConstraints.BOTH;
        fileCard.add(listScroll, gbc);
        gbc.gridx = 2; gbc.weightx = 0; gbc.fill = GridBagConstraints.NONE;
        fileCard.add(listBtnCol, gbc);

        // Row 1: Output File
        gbc.gridx = 0; gbc.gridy = 1; gbc.weightx = 0; gbc.anchor = GridBagConstraints.CENTER; gbc.fill = GridBagConstraints.HORIZONTAL;
        fileCard.add(new JLabel("Output File:"), gbc);
        gbc.gridx = 1; gbc.weightx = 1.0;
        fileCard.add(outputFileField, gbc);
        gbc.gridx = 2; gbc.weightx = 0;
        fileCard.add(browseOutputBtn, gbc);

        // Row 2: Export Column Checkboxes
        gbc.gridx = 0; gbc.gridy = 2; gbc.weightx = 0; gbc.anchor = GridBagConstraints.WEST;
        fileCard.add(new JLabel("Export Columns:"), gbc);
        gbc.gridx = 1; gbc.gridwidth = 2; gbc.weightx = 1.0;
        fileCard.add(exportColsRow, gbc);
        gbc.gridwidth = 1;

        // 3. Parameters Card
        JPanel paramCard = createCardPanel("Parameters");
        paramCard.setLayout(new GridLayout(3, 4, 12, 8));
        paramCard.setBorder(BorderFactory.createCompoundBorder(
                paramCard.getBorder(),
                new EmptyBorder(6, 8, 8, 8)
        ));

        paramCard.add(new JLabel("Point Count:"));
        paramCard.add(pointCountSpinner);
        paramCard.add(new JLabel("Threshold (σ):"));
        paramCard.add(sigmaThresholdSpinner);

        paramCard.add(new JLabel("Front Buffer (ms):"));
        paramCard.add(frontBufferMsSpinner);
        paramCard.add(new JLabel("Back Buffer (ms):"));
        paramCard.add(backBufferMsSpinner);

        paramCard.add(new JLabel("Proximity (ms):"));
        paramCard.add(proximityBufferMsSpinner);
        paramCard.add(new JLabel(""));
        paramCard.add(new JLabel(""));

        container.add(modeCard);
        container.add(Box.createVerticalStrut(10));
        container.add(fileCard);
        container.add(Box.createVerticalStrut(10));
        container.add(paramCard);

        return container;
    }

    private JPanel buildConsolePanel() {
        JPanel consoleCard = createCardPanel("Console Output");
        consoleCard.setLayout(new BorderLayout());
        consoleCard.setBorder(BorderFactory.createCompoundBorder(
                consoleCard.getBorder(),
                new EmptyBorder(6, 6, 6, 6)
        ));

        consoleArea.setEditable(false);
        consoleArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        consoleArea.setLineWrap(true);
        consoleArea.setWrapStyleWord(true);

        JScrollPane scrollPane = new JScrollPane(consoleArea);
        consoleCard.add(scrollPane, BorderLayout.CENTER);
        return consoleCard;
    }

    private JPanel buildActionBar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        runBtn.putClientProperty(FlatClientProperties.STYLE, "font: bold; background: $Component.accentColor; foreground: #ffffff;");
        exportCsvBtn.putClientProperty(FlatClientProperties.STYLE, "font: bold;");

        bar.add(viewGraphBtn);
        bar.add(runBtn);
        bar.add(exportCsvBtn);
        return bar;
    }

    private JPanel createCardPanel(String title) {
        JPanel panel = new JPanel();
        TitledBorder border = BorderFactory.createTitledBorder(title);
        panel.setBorder(border);
        return panel;
    }

    private JFileChooser createSessionFileChooser() {
        File startDir = (lastUsedDirectory != null && lastUsedDirectory.isDirectory())
                ? lastUsedDirectory
                : new File(System.getProperty("user.home"));

        JFileChooser chooser = new JFileChooser(startDir);
        Action detailsAction = chooser.getActionMap().get("viewTypeDetails");
        if (detailsAction != null) {
            detailsAction.actionPerformed(null);
        }
        return chooser;
    }

    private void chooseInputFiles() {
        JFileChooser chooser = createSessionFileChooser();
        chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
        chooser.setMultiSelectionEnabled(true);
        chooser.setFileFilter(new FileNameExtensionFilter("Axon Binary Files (*.abf)", "abf"));
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File[] selected = chooser.getSelectedFiles();
            if (selected.length > 0 && selected[0].getParentFile() != null) {
                lastUsedDirectory = selected[0].getParentFile();
            }
            int added = 0;
            for (File f : selected) {
                if (!containsFile(f)) {
                    batchListModel.addElement(new BatchEntry(f));
                    added++;
                }
            }
            if (added > 0) {
                log("Added " + added + " file(s) to batch queue (Total: " + batchListModel.size() + ").");
                updateButtonStates();
            }
        }
    }

    private boolean containsFile(File f) {
        for (int i = 0; i < batchListModel.size(); i++) {
            if (batchListModel.get(i).getFile().equals(f)) return true;
        }
        return false;
    }

    private void removeSelectedFiles() {
        int[] indices = batchFileList.getSelectedIndices();
        for (int i = indices.length - 1; i >= 0; i--) {
            batchListModel.remove(indices[i]);
        }
        updateButtonStates();
    }

    private void clearAllFiles() {
        batchListModel.clear();
        updateButtonStates();
        log("Cleared batch queue.");
    }

    private void chooseOutputFile() {
        JFileChooser chooser = createSessionFileChooser();
        chooser.setDialogTitle("Save Output Data File");

        FileNameExtensionFilter csvFilter = new FileNameExtensionFilter("CSV Files (*.csv)", "csv");
        FileNameExtensionFilter xlsxFilter = new FileNameExtensionFilter("Excel Workbooks (*.xlsx)", "xlsx");
        chooser.setAcceptAllFileFilterUsed(false);
        chooser.addChoosableFileFilter(csvFilter);
        chooser.addChoosableFileFilter(xlsxFilter);
        chooser.setFileFilter(csvFilter);

        chooser.setSelectedFile(new File(lastUsedDirectory, "output.csv"));

        // Automatically swap extension in filename box when user changes the format filter dropdown
        chooser.addPropertyChangeListener(JFileChooser.FILE_FILTER_CHANGED_PROPERTY, evt -> {
            File cur = chooser.getSelectedFile();
            String baseName = "output";
            if (cur != null && !cur.getName().isBlank()) {
                baseName = cur.getName().replaceFirst("(?i)\\.(csv|xlsx)$", "");
            }
            String newExt = (evt.getNewValue() == xlsxFilter) ? ".xlsx" : ".csv";
            chooser.setSelectedFile(new File(chooser.getCurrentDirectory(), baseName + newExt));
        });

        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            File selected = chooser.getSelectedFile();
            if (selected.getParentFile() != null) {
                lastUsedDirectory = selected.getParentFile();
            }

            boolean wantsXlsx = (chooser.getFileFilter() == xlsxFilter);
            String baseName = selected.getName().replaceFirst("(?i)\\.(csv|xlsx)$", "");
            String ext = wantsXlsx ? ".xlsx" : ".csv";
            selected = new File(selected.getParentFile(), baseName + ext);

            outputFileField.setText(selected.getAbsolutePath());
            log("Output destination: " + selected.getName());
            updateButtonStates();
        }
    }

    private List<BatchEntry> getBatchEntriesList() {
        List<BatchEntry> list = new ArrayList<>(batchListModel.size());
        for (int i = 0; i < batchListModel.size(); i++) {
            list.add(batchListModel.get(i));
        }
        return list;
    }

    private void setAutoParametersEnabled(boolean enabled) {
        pointCountSpinner.setEnabled(enabled);
        sigmaThresholdSpinner.setEnabled(enabled);
        frontBufferMsSpinner.setEnabled(enabled);
        backBufferMsSpinner.setEnabled(enabled);
        proximityBufferMsSpinner.setEnabled(enabled);
    }

    private void updateButtonStates() {
        boolean hasFiles = !batchListModel.isEmpty();
        boolean isManual = manualBtn.isSelected();
        boolean anyReadyToExport = false;

        for (int i = 0; i < batchListModel.size(); i++) {
            AnalysisResult res = batchListModel.get(i).getAnalysisResult();
            if (res != null && res.getPeakMarkersSec() != null && res.getPeakMarkersSec().length > 0) {
                anyReadyToExport = true;
                break;
            }
        }

        setAutoParametersEnabled(!isManual);
        viewGraphBtn.setEnabled(hasFiles);
        runBtn.setEnabled(hasFiles && !isManual);
        exportCsvBtn.setEnabled(anyReadyToExport);
    }

    private void wireEvents() {
        updateButtonStates();

        batchFileList.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && !batchListModel.isEmpty()) {
                    int idx = batchFileList.locationToIndex(e.getPoint());
                    if (idx >= 0) {
                        openGraphViewerAt(idx, true);
                    }
                }
            }
        });

        replenishmentBtn.addActionListener(e -> {
            pointCountSpinner.setValue(50);
            frontBufferMsSpinner.setValue(1.0);
            backBufferMsSpinner.setValue(1.0);
            proximityBufferMsSpinner.setValue(1.0);

            exportXBox.setSelected(false);
            exportYBox.setSelected(false);
            exportSlopeBox.setSelected(true);
            exportMeanYBox.setSelected(false);
            exportAreaBox.setSelected(false);

            updateButtonStates();
            log("Mode switched to: Replenishment (50 pts, 1.0 ms buffers)");
        });

        thetaBurstBtn.addActionListener(e -> {
            pointCountSpinner.setValue(40);
            frontBufferMsSpinner.setValue(2.0);
            backBufferMsSpinner.setValue(2.0);
            proximityBufferMsSpinner.setValue(1.0);

            exportXBox.setSelected(true);
            exportYBox.setSelected(true);
            exportSlopeBox.setSelected(false);
            exportMeanYBox.setSelected(true);
            exportAreaBox.setSelected(true);

            updateButtonStates();
            log("Mode switched to: ThetaBurst (40 pts, 2.0 ms front/back, 1.0 ms proximity)");
        });

        manualBtn.addActionListener(e -> {
            exportXBox.setSelected(true);
            exportYBox.setSelected(true);
            exportSlopeBox.setSelected(false);
            exportMeanYBox.setSelected(false);
            exportAreaBox.setSelected(false);

            updateButtonStates();
            log("Mode switched to: Manual (click 'View / Edit Graphs' and press P to place points)");
        });

        viewGraphBtn.addActionListener(e -> {
            if (batchListModel.isEmpty()) {
                log("Add at least one .abf file first.");
                return;
            }
            int selectedIdx = Math.max(0, batchFileList.getSelectedIndex());
            openGraphViewerAt(selectedIdx, true);
        });

        runBtn.addActionListener(e -> runBatchAnalysis());
        exportCsvBtn.addActionListener(e -> exportBatchResults());
    }

    private void openGraphViewerAt(int index, boolean resetZoom) {
        List<BatchEntry> entries = getBatchEntriesList();
        if (entries.isEmpty()) return;

        boolean isManual = manualBtn.isSelected();
        Window owner = SwingUtilities.getWindowAncestor(this);
        if (graphDialog == null || !graphDialog.isDisplayable()) {
            graphDialog = new GraphViewerDialog(
                    owner,
                    entries,
                    index,
                    isManual,
                    () -> {
                        batchFileList.repaint();
                        updateButtonStates();
                    },
                    this::reanalyzeEntryOnChannel
            );
        } else {
            graphDialog.setBatchEntries(entries, index, isManual, resetZoom);
        }
        graphDialog.setVisible(true);
    }

    private AnalysisResult reanalyzeEntryOnChannel(BatchEntry entry, AbfRecording rec, int newChannelIndex) {
        entry.setTargetChannelIndex(newChannelIndex);
        AnalysisResult updated = analyzeSingleRecording(rec, newChannelIndex);
        entry.setAnalysisResult(updated);
        batchFileList.repaint();
        updateButtonStates();
        log(String.format("Re-analyzed %s on Ch %d (%s) | Markers: %d",
                entry.getFileName(), newChannelIndex, updated.getMode(), updated.getPeakMarkersSec().length));
        return updated;
    }

    private void runBatchAnalysis() {
        if (batchListModel.isEmpty()) {
            log("Please add one or more .abf files first.");
            return;
        }
        if (manualBtn.isSelected()) {
            openGraphViewerAt(Math.max(0, batchFileList.getSelectedIndex()), true);
            return;
        }

        String mode = replenishmentBtn.isSelected() ? "Replenishment" : "ThetaBurst";
        List<BatchEntry> entries = getBatchEntriesList();

        runBtn.setEnabled(false);
        exportCsvBtn.setEnabled(false);
        log("Starting batch analysis (" + mode + ") for " + entries.size() + " file(s)...");

        new SwingWorker<Integer, String>() {
            @Override
            protected Integer doInBackground() {
                int successCount = 0;
                for (int i = 0; i < entries.size(); i++) {
                    BatchEntry entry = entries.get(i);
                    try {
                        AbfRecording rec = AbfReader.read(entry.getFile());
                        AnalysisResult result = analyzeSingleRecording(rec, entry.getTargetChannelIndex());
                        entry.setAnalysisResult(result);
                        successCount++;
                        publish(String.format("[%d/%d] Analyzed %s (Ch %d) | Baseline: %.2f | Points: %d",
                                i + 1, entries.size(), entry.getFileName(),
                                result.getChannelIndex(), result.getBaseline(), result.getPeakMarkersSec().length));
                    } catch (Exception ex) {
                        publish(String.format("[%d/%d] ERROR on %s: %s",
                                i + 1, entries.size(), entry.getFileName(), ex.getMessage()));
                    }
                }
                return successCount;
            }

            @Override
            protected void process(List<String> chunks) {
                for (String msg : chunks) {
                    log(msg);
                }
                batchFileList.repaint();
            }

            @Override
            protected void done() {
                try {
                    int count = get();
                    log("Batch analysis finished (" + count + "/" + entries.size() + " succeeded). Review markers in Graph Viewer, then click Export Results.");
                    batchFileList.repaint();
                    updateButtonStates();
                    if (count > 0) {
                        openGraphViewerAt(0, true);
                    }
                } catch (Exception ex) {
                    log("Batch worker error: " + ex.getMessage());
                    updateButtonStates();
                }
            }
        }.execute();
    }

    private AnalysisResult analyzeSingleRecording(AbfRecording rec, int targetCh) {
        boolean isReplenishment = replenishmentBtn.isSelected();
        String mode = isReplenishment ? "Replenishment" : "ThetaBurst";

        int points = ((Number) pointCountSpinner.getValue()).intValue();
        double sigmaThresh = ((Number) sigmaThresholdSpinner.getValue()).doubleValue();
        double frontMs = ((Number) frontBufferMsSpinner.getValue()).doubleValue();
        double backMs = ((Number) backBufferMsSpinner.getValue()).doubleValue();
        double proxMs = ((Number) proximityBufferMsSpinner.getValue()).doubleValue();

        int safeCh = Math.max(0, Math.min(rec.getChannelCount() - 1, targetCh));
        double[] trace = rec.getChannel(safeCh);
        double sr = rec.getSampleRateHz();

        int frontSamples = Math.max(0, (int) Math.round((frontMs / 1000.0) * sr));
        int backSamples = Math.max(0, (int) Math.round((backMs / 1000.0) * sr));
        int proxSamples = Math.max(0, (int) Math.round((proxMs / 1000.0) * sr));

        BaselineStats stats = BaselineStats.analyze(trace, sigmaThresh);

        if (isReplenishment) {
            double[] stimMarkers = StimulusDetector.detectReplenishment(trace, stats.getPeakThreshold(), points, sr);
            SlopeAnalyzer.SlopeDetectionOutput slopeOut =
                    SlopeAnalyzer.analyze(trace, stimMarkers, frontSamples, proxSamples, sr);
            return new AnalysisResult(
                    mode, safeCh, stats.getBaseline(), stats.getPeakThreshold(),
                    stimMarkers, slopeOut.peakTimesSec, slopeOut.dipTimesSec, slopeOut.slopes
            );
        } else {
            double[] stimMarkers = StimulusDetector.detectThetaBurst(trace, stats.getPeakThreshold(), points, sr);
            ThetaBurstAnalyzer.ThetaDetectionOutput thetaOut =
                    ThetaBurstAnalyzer.analyze(trace, stimMarkers, frontSamples, proxSamples, sr);
            return new AnalysisResult(
                    mode, safeCh, stats.getBaseline(), stats.getPeakThreshold(),
                    stimMarkers, thetaOut.frontTimesSec, thetaOut.rearTimesSec, thetaOut.areasMsMv
            );
        }
    }

    private void exportBatchResults() {
        ExportOptions opts = new ExportOptions(
                exportXBox.isSelected(),
                exportYBox.isSelected(),
                exportSlopeBox.isSelected(),
                exportMeanYBox.isSelected(),
                exportAreaBox.isSelected()
        );
        if (!opts.hasAnySelection()) {
            log("Please check at least one Export Column (X, Y, Slope, Mean Y, or Area).");
            return;
        }

        List<BatchEntry> entries = getBatchEntriesList();
        List<BatchEntry> ready = new ArrayList<>();
        for (BatchEntry e : entries) {
            AnalysisResult res = e.getAnalysisResult();
            if (res != null && res.getPeakMarkersSec() != null && res.getPeakMarkersSec().length > 0) {
                ready.add(e);
            }
        }

        if (ready.isEmpty()) {
            log("No analyzed or manually marked recordings ready to export.");
            return;
        }

        String outPath = outputFileField.getText().trim();
        if (outPath.isEmpty()) {
            chooseOutputFile();
            outPath = outputFileField.getText().trim();
            if (outPath.isEmpty()) return;
        }

        String lowerPath = outPath.toLowerCase();
        if (!lowerPath.endsWith(".csv") && !lowerPath.endsWith(".xlsx")) {
            log("ERROR: Output file must end with .csv or .xlsx.");
            return;
        }

        boolean isXlsx = lowerPath.endsWith(".xlsx");
        File outFile = new File(outPath);
        int exported = 0;

        for (BatchEntry entry : ready) {
            try {
                AbfRecording rec = AbfReader.read(entry.getFile());
                AnalysisResult res = entry.getAnalysisResult();
                if (isXlsx) {
                    XlsxExporter.export(outFile, rec, res, opts);
                } else {
                    CsvExporter.export(outFile, rec, res, opts);
                }
                exported++;
            } catch (Exception ex) {
                log("ERROR exporting " + entry.getFileName() + ": " + ex.getMessage());
            }
        }

        log("Exported " + exported + " recording(s) to: " + outFile.getName());
    }

    public void log(String message) {
        String timestamp = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"));
        consoleArea.append("[" + timestamp + "] " + message + "\n");
        consoleArea.setCaretPosition(consoleArea.getDocument().getLength());
    }
}
