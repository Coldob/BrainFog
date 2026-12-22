package com.app.ui;

import com.app.analysis.AbfReader;
import com.app.analysis.AbfRecording;
import com.app.analysis.AnalysisResult;
import com.app.analysis.AnalysisResult.MarkerSelection;
import com.app.analysis.AnalysisResult.MarkerType;
import com.app.analysis.BatchEntry;
import com.formdev.flatlaf.FlatClientProperties;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class GraphViewerDialog extends JDialog {
    private static final int LRU_CACHE_SIZE = 5;

    @FunctionalInterface
    public interface ChannelReanalyzer {
        AnalysisResult reanalyze(BatchEntry entry, AbfRecording recording, int channelIndex);
    }

    private final Map<File, AbfRecording> recordingCache = new LinkedHashMap<>(LRU_CACHE_SIZE, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<File, AbfRecording> eldest) {
            return size() > LRU_CACHE_SIZE;
        }
    };

    private List<BatchEntry> batchEntries;
    private int currentIndex = 0;
    private AbfRecording currentRecording;
    private AnalysisResult workingResult;
    private boolean hasUnsavedChanges = false;
    private boolean manualModeActive = false;

    private final Runnable onEntrySavedCallback;
    private final ChannelReanalyzer channelReanalyzer;

    private final JButton prevFileBtn = new JButton("◀ Prev");
    private final JComboBox<String> fileComboBox = new JComboBox<>();
    private final JButton nextFileBtn = new JButton("Next ▶");
    private boolean suppressFileComboEvent = false;

    private final TraceCanvas canvas;
    private final JComboBox<String> channelBox = new JComboBox<>();
    private final JButton reanalyzeChBtn = new JButton("Re-analyze Ch");
    private final JLabel statusLabel;
    private final JButton saveBtn = new JButton("Save");

    public GraphViewerDialog(Window owner,
                             List<BatchEntry> entries,
                             int initialIndex,
                             boolean manualMode,
                             Runnable onEntrySavedCallback,
                             ChannelReanalyzer channelReanalyzer) {
        super((Window) null, "Trace Viewer", ModalityType.MODELESS);
        this.manualModeActive = manualMode;
        this.onEntrySavedCallback = onEntrySavedCallback;
        this.channelReanalyzer = channelReanalyzer;

        setSize(1140, 620);
        setMinimumSize(new Dimension(820, 440));
        setLocationRelativeTo(owner);
        setLayout(new BorderLayout());
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (confirmDiscardOrSaveIfDirty()) {
                    dispose();
                }
            }
        });

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 8));
        toolbar.setBorder(new EmptyBorder(4, 8, 4, 8));

        fileComboBox.setPreferredSize(new Dimension(230, 26));
        prevFileBtn.setToolTipText("Previous File ([)");
        nextFileBtn.setToolTipText("Next File (])");
        reanalyzeChBtn.setToolTipText("Run stimulus & slope/burst detection on the currently selected channel");
        reanalyzeChBtn.setEnabled(!manualMode);

        JButton xInBtn = new JButton("X+");
        JButton xOutBtn = new JButton("X-");
        JButton yInBtn = new JButton("Y+");
        JButton yOutBtn = new JButton("Y-");
        JButton autoYBtn = new JButton("Fit Y");
        JButton resetBtn = new JButton("Reset All");

        xInBtn.setToolTipText("Zoom In X-Axis (Right Arrow)");
        xOutBtn.setToolTipText("Zoom Out X-Axis (Left Arrow)");
        yInBtn.setToolTipText("Zoom In Y-Axis (Up Arrow)");
        yOutBtn.setToolTipText("Zoom Out Y-Axis (Down Arrow)");
        autoYBtn.setToolTipText("Auto-fit Y-Axis to visible window");
        resetBtn.setToolTipText("Reset X & Y to full trace (R)");

        toolbar.add(prevFileBtn);
        toolbar.add(fileComboBox);
        toolbar.add(nextFileBtn);
        toolbar.add(new JSeparator(SwingConstants.VERTICAL));
        toolbar.add(new JLabel("Ch:"));
        toolbar.add(channelBox);
        toolbar.add(reanalyzeChBtn);
        toolbar.add(new JSeparator(SwingConstants.VERTICAL));
        toolbar.add(xInBtn);
        toolbar.add(xOutBtn);
        toolbar.add(yInBtn);
        toolbar.add(yOutBtn);
        toolbar.add(autoYBtn);
        toolbar.add(resetBtn);

        JPanel bottomBar = new JPanel(new BorderLayout(10, 0));
        bottomBar.setBorder(new EmptyBorder(4, 12, 8, 12));

        statusLabel = new JLabel(getDefaultHelpText());
        statusLabel.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        statusLabel.setForeground(new Color(180, 188, 200));

        saveBtn.setEnabled(false);
        saveBtn.setToolTipText("Save marker changes for the current trace (Cmd+S / Ctrl+S)");
        saveBtn.addActionListener(e -> saveCurrentEdits());

        bottomBar.add(statusLabel, BorderLayout.CENTER);
        bottomBar.add(saveBtn, BorderLayout.EAST);

        canvas = new TraceCanvas();

        prevFileBtn.addActionListener(e -> requestSwitchToFile(currentIndex - 1));
        nextFileBtn.addActionListener(e -> requestSwitchToFile(currentIndex + 1));
        fileComboBox.addActionListener(e -> {
            if (!suppressFileComboEvent && fileComboBox.getSelectedIndex() >= 0) {
                int target = fileComboBox.getSelectedIndex();
                if (target != currentIndex) {
                    requestSwitchToFile(target);
                }
            }
        });

        channelBox.addActionListener(e -> {
            if (channelBox.getSelectedIndex() >= 0) {
                int newCh = channelBox.getSelectedIndex();
                canvas.setChannel(newCh);
                if (manualModeActive && currentRecording != null) {
                    BatchEntry entry = batchEntries.get(currentIndex);
                    entry.setTargetChannelIndex(newCh);
                    if (workingResult == null || workingResult.getChannelIndex() != newCh) {
                        workingResult = AnalysisResult.emptyManual(newCh);
                        setDirty(false);
                    }
                }
                canvas.requestFocusInWindow();
            }
        });

        reanalyzeChBtn.addActionListener(e -> {
            if (manualModeActive || batchEntries == null || currentRecording == null || channelReanalyzer == null) return;
            int selectedCh = channelBox.getSelectedIndex();
            if (selectedCh < 0) return;

            BatchEntry entry = batchEntries.get(currentIndex);
            AnalysisResult fresh = channelReanalyzer.reanalyze(entry, currentRecording, selectedCh);
            this.workingResult = (fresh != null) ? fresh.copy() : null;
            setDirty(false);
            refreshFileComboLabels();
            canvas.setChannel(selectedCh);
            canvas.autoFitY();
            updateLiveReadoutLabel(null);
            canvas.requestFocusInWindow();
        });

        xInBtn.addActionListener(e -> { canvas.zoomX(0.7, 0.5); canvas.requestFocusInWindow(); });
        xOutBtn.addActionListener(e -> { canvas.zoomX(1.4, 0.5); canvas.requestFocusInWindow(); });
        yInBtn.addActionListener(e -> { canvas.zoomY(0.7, 0.5); canvas.requestFocusInWindow(); });
        yOutBtn.addActionListener(e -> { canvas.zoomY(1.4, 0.5); canvas.requestFocusInWindow(); });
        autoYBtn.addActionListener(e -> { canvas.autoFitY(); canvas.requestFocusInWindow(); });
        resetBtn.addActionListener(e -> { canvas.resetView(); canvas.requestFocusInWindow(); });

        add(toolbar, BorderLayout.NORTH);
        add(canvas, BorderLayout.CENTER);
        add(bottomBar, BorderLayout.SOUTH);

        setBatchEntries(entries, initialIndex, manualMode, true);
        SwingUtilities.invokeLater(canvas::requestFocusInWindow);
    }

    private String getDefaultHelpText() {
        return manualModeActive
                ? "Manual Mode: Hover trace & press P to add point • Drag or Arrows to nudge • Del to remove • [ / ] switch files"
                : "Press P at cursor to add point pair • Drag marker or Arrows to nudge • Del to remove • [ / ] switch files";
    }

    public void setBatchEntries(List<BatchEntry> entries, int initialIndex, boolean manualMode, boolean resetZoom) {
        if (!confirmDiscardOrSaveIfDirty()) {
            return;
        }
        this.manualModeActive = manualMode;
        this.reanalyzeChBtn.setEnabled(!manualMode);
        this.batchEntries = entries;
        refreshFileComboLabels();
        if (entries != null && !entries.isEmpty()) {
            int safeIdx = Math.max(0, Math.min(entries.size() - 1, initialIndex));
            selectFileIndex(safeIdx, resetZoom);
        }
    }

    private void requestSwitchToFile(int targetIndex) {
        if (batchEntries == null || targetIndex < 0 || targetIndex >= batchEntries.size()) return;
        if (!confirmDiscardOrSaveIfDirty()) {
            suppressFileComboEvent = true;
            fileComboBox.setSelectedIndex(currentIndex);
            suppressFileComboEvent = false;
            canvas.requestFocusInWindow();
            return;
        }
        selectFileIndex(targetIndex, false);
    }

    private boolean confirmDiscardOrSaveIfDirty() {
        if (!hasUnsavedChanges || batchEntries == null || currentIndex < 0 || currentIndex >= batchEntries.size()) {
            return true;
        }
        String fileName = batchEntries.get(currentIndex).getFileName();
        Object[] options = {"Save", "Discard", "Cancel"};
        int choice = JOptionPane.showOptionDialog(
                this,
                "You have unsaved marker changes on \"" + fileName + "\".\nWould you like to save them before continuing?",
                "Unsaved Changes",
                JOptionPane.YES_NO_CANCEL_OPTION,
                JOptionPane.WARNING_MESSAGE,
                null,
                options,
                options[0]
        );

        if (choice == 0) {
            saveCurrentEdits();
            return true;
        } else if (choice == 1) {
            setDirty(false);
            return true;
        } else {
            return false;
        }
    }

    private void saveCurrentEdits() {
        if (batchEntries == null || currentIndex < 0 || currentIndex >= batchEntries.size()) return;
        if (workingResult == null) return;

        BatchEntry entry = batchEntries.get(currentIndex);
        entry.setTargetChannelIndex(workingResult.getChannelIndex());
        entry.setAnalysisResult(workingResult.copy());
        entry.markEdited();
        setDirty(false);
        refreshFileComboLabels();

        if (onEntrySavedCallback != null) {
            onEntrySavedCallback.run();
        }
        canvas.requestFocusInWindow();
    }

    private void setDirty(boolean dirty) {
        this.hasUnsavedChanges = dirty;
        saveBtn.setEnabled(dirty && workingResult != null);
        if (dirty) {
            saveBtn.putClientProperty(FlatClientProperties.STYLE, "font: bold; background: $Component.accentColor; foreground: #ffffff;");
        } else {
            saveBtn.putClientProperty(FlatClientProperties.STYLE, "");
        }
        updateWindowTitle();
    }

    private void updateWindowTitle() {
        if (currentRecording == null || batchEntries == null) {
            setTitle("Trace Viewer");
            return;
        }
        String dirtyMark = hasUnsavedChanges ? " *" : "";
        setTitle("Trace Viewer — " + currentRecording.getFileName() + dirtyMark
                + " (" + (currentIndex + 1) + " of " + batchEntries.size() + ")");
    }

    public void refreshFileComboLabels() {
        if (batchEntries == null) return;
        suppressFileComboEvent = true;
        int prevSel = currentIndex;
        fileComboBox.removeAllItems();
        for (int i = 0; i < batchEntries.size(); i++) {
            BatchEntry entry = batchEntries.get(i);
            String badge = !entry.isAnalyzed() ? "" : (entry.isEdited() ? "✎ " : "✓ ");
            fileComboBox.addItem((i + 1) + "/" + batchEntries.size() + "  " + badge + entry.getFileName());
        }
        if (prevSel >= 0 && prevSel < fileComboBox.getItemCount()) {
            fileComboBox.setSelectedIndex(prevSel);
        }
        suppressFileComboEvent = false;
    }

    public void selectFileIndex(int index, boolean resetZoom) {
        if (batchEntries == null || index < 0 || index >= batchEntries.size()) return;

        this.currentIndex = index;
        BatchEntry entry = batchEntries.get(index);

        try {
            AbfRecording rec = recordingCache.get(entry.getFile());
            if (rec == null) {
                rec = AbfReader.read(entry.getFile());
                recordingCache.put(entry.getFile(), rec);
            }

            this.currentRecording = rec;
            if (entry.getAnalysisResult() != null) {
                this.workingResult = entry.getAnalysisResult().copy();
            } else if (manualModeActive) {
                this.workingResult = AnalysisResult.emptyManual(entry.getTargetChannelIndex());
            } else {
                this.workingResult = null;
            }
            setDirty(false);

            channelBox.removeAllItems();
            for (int i = 0; i < rec.getChannelCount(); i++) {
                String name = rec.getChannelNames()[i];
                String unit = rec.getChannelUnits()[i];
                channelBox.addItem((unit != null && !unit.isEmpty()) ? name + " (" + unit + ")" : name);
            }

            int targetCh = (workingResult != null)
                    ? workingResult.getChannelIndex()
                    : entry.getTargetChannelIndex();
            targetCh = Math.max(0, Math.min(rec.getChannelCount() - 1, targetCh));
            channelBox.setSelectedIndex(targetCh);
            canvas.setChannel(targetCh);

            suppressFileComboEvent = true;
            fileComboBox.setSelectedIndex(index);
            suppressFileComboEvent = false;

            prevFileBtn.setEnabled(index > 0);
            nextFileBtn.setEnabled(index < batchEntries.size() - 1);

            canvas.onRecordingChanged(resetZoom);
            updateLiveReadoutLabel(null);
            canvas.requestFocusInWindow();

        } catch (Exception ex) {
            JOptionPane.showMessageDialog(this,
                    "Failed to load " + entry.getFileName() + ":\n" + ex.getMessage(),
                    "ABF Read Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void updateLiveReadoutLabel(MarkerSelection sel) {
        if (workingResult == null || sel == null) {
            statusLabel.setText(getDefaultHelpText());
            return;
        }
        int idx = sel.pulseIndex;
        double[] peaks = workingResult.getPeakMarkersSec();

        if (workingResult.isManualMode()) {
            if (peaks != null && idx >= 0 && idx < peaks.length && currentRecording != null) {
                double tSec = peaks[idx];
                double[] trace = currentRecording.getChannel(workingResult.getChannelIndex());
                int sIdx = Math.max(0, Math.min(trace.length - 1, (int) Math.round(tSec * currentRecording.getSampleRateHz())));
                double yVal = trace.length > 0 ? trace[sIdx] : 0.0;
                statusLabel.setText(String.format(
                        "Point #%d | X: %.3f ms (%.5f s) | Y: %.4f  (Arrows: ±1 sample, Del: delete, Esc: deselect)",
                        idx + 1, tSec * 1000.0, tSec, yVal
                ));
            } else {
                statusLabel.setText(getDefaultHelpText());
            }
            return;
        }

        double[] stims = workingResult.getStimulusMarkersSec();
        double[] dips = workingResult.getDipMarkersSec();
        double[] slopes = workingResult.getSlopes();

        String stimStr = (stims != null && idx >= 0 && idx < stims.length && stims[idx] > 0) ? String.format("%.2f ms", stims[idx] * 1000.0) : "-";
        String peakStr = (peaks != null && idx >= 0 && idx < peaks.length) ? String.format("%.2f ms", peaks[idx] * 1000.0) : "-";
        String dipStr  = (dips  != null && idx >= 0 && idx < dips.length)  ? String.format("%.2f ms", dips[idx]  * 1000.0) : "-";
        String valStr  = (slopes != null && idx >= 0 && idx < slopes.length) ? String.format("%.4f", slopes[idx]) : "-";

        statusLabel.setText(String.format(
                "Pulse #%d [%s] | Stim: %s | Peak (t1): %s | Dip (t2): %s | Metric: %s  (Arrows: ±1 sample, Del: delete, Esc: deselect)",
                idx + 1, sel.type.name(), stimStr, peakStr, dipStr, valStr
        ));
    }

    private class TraceCanvas extends JPanel {
        private static final int PAD_LEFT = 68;
        private static final int PAD_RIGHT = 20;
        private static final int PAD_TOP = 20;
        private static final int PAD_BOTTOM = 35;
        private static final int HIT_TOLERANCE_PX = 6;

        private int channelIdx = 0;
        private int startSample = 0;
        private int endSample = 0;
        private double minY = -1.0;
        private double maxY = 1.0;
        private Point lastDragPoint = null;
        private int lastMouseX = -1;

        private MarkerSelection hoveredMarker = null;
        private MarkerSelection activeMarker = null;
        private boolean isDraggingMarker = false;

        public TraceCanvas() {
            setBackground(new Color(24, 26, 30));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFocusable(true);

            addMouseWheelListener(e -> {
                if (currentRecording == null) return;
                double rotation = e.getPreciseWheelRotation();
                if (rotation == 0) return;

                double factor = Math.pow(1.08, rotation);
                int plotW = Math.max(1, getWidth() - PAD_LEFT - PAD_RIGHT);
                int plotH = Math.max(1, getHeight() - PAD_TOP - PAD_BOTTOM);

                if (e.isShiftDown()) {
                    double yRatio = Math.max(0.0, Math.min(1.0, (double) (e.getY() - PAD_TOP) / plotH));
                    zoomY(factor, yRatio);
                } else {
                    double xRatio = Math.max(0.0, Math.min(1.0, (double) (e.getX() - PAD_LEFT) / plotW));
                    zoomX(factor, xRatio);
                }
            });

            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    requestFocusInWindow();
                    lastMouseX = e.getX();
                    MarkerSelection hit = findMarkerAtX(e.getX());
                    if (hit != null && SwingUtilities.isLeftMouseButton(e)) {
                        activeMarker = hit;
                        isDraggingMarker = true;
                        updateLiveReadoutLabel(activeMarker);
                        repaint();
                    } else {
                        activeMarker = null;
                        isDraggingMarker = false;
                        lastDragPoint = e.getPoint();
                        updateLiveReadoutLabel(null);
                        repaint();
                    }
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    isDraggingMarker = false;
                    lastDragPoint = null;
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    if (hoveredMarker != null) {
                        hoveredMarker = null;
                        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                        if (activeMarker == null) {
                            updateLiveReadoutLabel(null);
                        }
                        repaint();
                    }
                }
            });

            addMouseMotionListener(new MouseMotionAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    lastMouseX = e.getX();
                    MarkerSelection hit = findMarkerAtX(e.getX());
                    if (!Objects.equals(hit, hoveredMarker)) {
                        hoveredMarker = hit;
                        setCursor(hit != null
                                ? Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR)
                                : Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                        if (activeMarker == null) {
                            updateLiveReadoutLabel(hoveredMarker);
                        }
                        repaint();
                    }
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    lastMouseX = e.getX();
                    if (isDraggingMarker && activeMarker != null && workingResult != null && currentRecording != null) {
                        double dt = currentRecording.getSampleIntervalSec();
                        if (dt <= 0) return;

                        double newTime = screenXToTimeSec(e.getX());
                        int updatedIdx = workingResult.updateMarkerTime(
                                activeMarker.type,
                                activeMarker.pulseIndex,
                                newTime,
                                currentRecording.getChannel(channelIdx),
                                1.0 / dt
                        );
                        activeMarker = new MarkerSelection(activeMarker.type, updatedIdx);
                        setDirty(true);
                        updateLiveReadoutLabel(activeMarker);
                        repaint();
                    } else if (lastDragPoint != null) {
                        int dx = e.getX() - lastDragPoint.x;
                        int dy = e.getY() - lastDragPoint.y;
                        lastDragPoint = e.getPoint();
                        pan(dx, dy);
                    }
                }
            });

            addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
                    if ((e.getModifiersEx() & menuMask) != 0 && e.getKeyCode() == KeyEvent.VK_S) {
                        if (hasUnsavedChanges) {
                            saveCurrentEdits();
                        }
                        return;
                    }

                    if (e.getKeyCode() == KeyEvent.VK_P && currentRecording != null) {
                        handleAddPointAtCursor();
                        return;
                    }

                    if ((e.getKeyCode() == KeyEvent.VK_DELETE || e.getKeyCode() == KeyEvent.VK_BACK_SPACE)
                            && activeMarker != null && workingResult != null) {
                        workingResult.removeEntryAt(activeMarker.pulseIndex);
                        activeMarker = null;
                        hoveredMarker = null;
                        setDirty(true);
                        updateLiveReadoutLabel(null);
                        repaint();
                        return;
                    }

                    if (activeMarker != null && workingResult != null && currentRecording != null) {
                        double dt = currentRecording.getSampleIntervalSec();
                        int stepSamples = e.isShiftDown() ? 10 : 1;
                        double deltaSec = stepSamples * dt;

                        if (e.getKeyCode() == KeyEvent.VK_LEFT) {
                            double cur = getMarkerTime(activeMarker);
                            int updatedIdx = workingResult.updateMarkerTime(
                                    activeMarker.type, activeMarker.pulseIndex, cur - deltaSec,
                                    currentRecording.getChannel(channelIdx), 1.0 / dt
                            );
                            activeMarker = new MarkerSelection(activeMarker.type, updatedIdx);
                            setDirty(true);
                            updateLiveReadoutLabel(activeMarker);
                            repaint();
                            return;
                        } else if (e.getKeyCode() == KeyEvent.VK_RIGHT) {
                            double cur = getMarkerTime(activeMarker);
                            int updatedIdx = workingResult.updateMarkerTime(
                                    activeMarker.type, activeMarker.pulseIndex, cur + deltaSec,
                                    currentRecording.getChannel(channelIdx), 1.0 / dt
                            );
                            activeMarker = new MarkerSelection(activeMarker.type, updatedIdx);
                            setDirty(true);
                            updateLiveReadoutLabel(activeMarker);
                            repaint();
                            return;
                        } else if (e.getKeyCode() == KeyEvent.VK_ESCAPE) {
                            activeMarker = null;
                            updateLiveReadoutLabel(null);
                            repaint();
                            return;
                        }
                    }

                    switch (e.getKeyCode()) {
                        case KeyEvent.VK_OPEN_BRACKET -> requestSwitchToFile(currentIndex - 1);
                        case KeyEvent.VK_CLOSE_BRACKET -> requestSwitchToFile(currentIndex + 1);
                        case KeyEvent.VK_RIGHT -> {
                            if (e.isShiftDown()) pan(-60, 0);
                            else zoomX(0.75, 0.5);
                        }
                        case KeyEvent.VK_LEFT -> {
                            if (e.isShiftDown()) pan(60, 0);
                            else zoomX(1.33, 0.5);
                        }
                        case KeyEvent.VK_UP -> {
                            if (e.isShiftDown()) pan(0, 40);
                            else zoomY(0.75, 0.5);
                        }
                        case KeyEvent.VK_DOWN -> {
                            if (e.isShiftDown()) pan(0, -40);
                            else zoomY(1.33, 0.5);
                        }
                        case KeyEvent.VK_R, KeyEvent.VK_0 -> resetView();
                    }
                }
            });
        }

        private void handleAddPointAtCursor() {
            int plotW = Math.max(1, getWidth() - PAD_LEFT - PAD_RIGHT);
            int targetX = (lastMouseX >= PAD_LEFT && lastMouseX <= PAD_LEFT + plotW)
                    ? lastMouseX
                    : (PAD_LEFT + plotW / 2);

            double dt = currentRecording.getSampleIntervalSec();
            double sr = 1.0 / dt;
            double[] trace = currentRecording.getChannel(channelIdx);
            double maxTime = (trace.length - 1) * dt;
            double tCursor = Math.max(0.0, Math.min(maxTime, screenXToTimeSec(targetX)));

            if (workingResult == null || workingResult.getChannelIndex() != channelIdx) {
                workingResult = AnalysisResult.emptyManual(channelIdx);
            }

            if (workingResult.isManualMode()) {
                int newIdx = workingResult.addManualPointSec(tCursor, trace, sr);
                activeMarker = new MarkerSelection(MarkerType.PEAK_START, newIdx);
            } else {
                double visibleSec = Math.max(dt, (endSample - startSample) * dt);
                double offsetSec = Math.max(dt, (16.0 / plotW) * visibleSec);
                double t2 = Math.min(maxTime, tCursor + offsetSec);
                int newIdx = workingResult.addMeasurementPairSec(tCursor, t2, trace, sr);
                activeMarker = new MarkerSelection(MarkerType.DIP_END, newIdx);
            }

            hoveredMarker = null;
            setDirty(true);
            updateLiveReadoutLabel(activeMarker);
            repaint();
        }

        public void onRecordingChanged(boolean resetZoom) {
            this.activeMarker = null;
            this.hoveredMarker = null;
            if (currentRecording == null) return;

            int total = currentRecording.getSamplesPerChannel();
            if (resetZoom || endSample <= startSample || startSample >= total) {
                resetView();
            } else {
                endSample = Math.min(total, endSample);
                if (endSample - startSample < 20) {
                    startSample = Math.max(0, total - 20);
                    endSample = total;
                }
                repaint();
            }
        }

        private int timeSecToScreenX(double timeSec) {
            double dt = currentRecording.getSampleIntervalSec();
            int plotW = Math.max(1, getWidth() - PAD_LEFT - PAD_RIGHT);
            int visibleSamples = Math.max(1, endSample - startSample);
            double samplePos = timeSec / dt;
            return PAD_LEFT + (int) (((samplePos - startSample) / visibleSamples) * plotW);
        }

        private double screenXToTimeSec(int screenX) {
            double dt = currentRecording.getSampleIntervalSec();
            int plotW = Math.max(1, getWidth() - PAD_LEFT - PAD_RIGHT);
            int visibleSamples = Math.max(1, endSample - startSample);
            double frac = (double) (screenX - PAD_LEFT) / plotW;
            double samplePos = startSample + frac * visibleSamples;
            return samplePos * dt;
        }

        private double getMarkerTime(MarkerSelection sel) {
            double[] arr = switch (sel.type) {
                case PEAK_START -> workingResult.getPeakMarkersSec();
                case DIP_END -> workingResult.getDipMarkersSec();
                case STIMULUS -> workingResult.getStimulusMarkersSec();
            };
            if (arr == null || sel.pulseIndex < 0 || sel.pulseIndex >= arr.length) return 0.0;
            return arr[sel.pulseIndex];
        }

        private MarkerSelection findMarkerAtX(int mouseX) {
            if (workingResult == null || currentRecording == null || workingResult.getChannelIndex() != channelIdx) {
                return null;
            }

            MarkerSelection bestMatch = null;
            int bestDist = HIT_TOLERANCE_PX + 1;

            bestMatch = checkArray(workingResult.getPeakMarkersSec(), MarkerType.PEAK_START, mouseX, bestMatch, bestDist);
            if (bestMatch != null) {
                bestDist = Math.abs(timeSecToScreenX(workingResult.getPeakMarkersSec()[bestMatch.pulseIndex]) - mouseX);
            }

            if (workingResult.isManualMode()) {
                return bestMatch;
            }

            MarkerSelection dipMatch = checkArray(workingResult.getDipMarkersSec(), MarkerType.DIP_END, mouseX, bestMatch, bestDist);
            if (dipMatch != null) {
                bestMatch = dipMatch;
                bestDist = Math.abs(timeSecToScreenX(workingResult.getDipMarkersSec()[bestMatch.pulseIndex]) - mouseX);
            }

            MarkerSelection stimMatch = checkArray(workingResult.getStimulusMarkersSec(), MarkerType.STIMULUS, mouseX, bestMatch, bestDist);
            if (stimMatch != null) {
                bestMatch = stimMatch;
            }

            return bestMatch;
        }

        private MarkerSelection checkArray(double[] times, MarkerType type, int mouseX, MarkerSelection currentBest, int bestDist) {
            if (times == null) return currentBest;
            for (int i = 0; i < times.length; i++) {
                if (times[i] < 0) continue;
                int sx = timeSecToScreenX(times[i]);
                int dist = Math.abs(sx - mouseX);
                if (dist <= HIT_TOLERANCE_PX && dist < bestDist) {
                    bestDist = dist;
                    currentBest = new MarkerSelection(type, i);
                }
            }
            return currentBest;
        }

        public void setChannel(int idx) {
            this.channelIdx = idx;
            this.activeMarker = null;
            this.hoveredMarker = null;
            repaint();
        }

        public void resetView() {
            if (currentRecording == null) return;
            this.startSample = 0;
            this.endSample = currentRecording.getSamplesPerChannel();
            autoFitY();
        }

        public void autoFitY() {
            if (currentRecording == null) return;
            double[] data = currentRecording.getChannel(channelIdx);
            if (data.length == 0 || endSample <= startSample) return;

            double lo = Double.POSITIVE_INFINITY;
            double hi = Double.NEGATIVE_INFINITY;
            for (int i = startSample; i < endSample; i++) {
                double v = data[i];
                if (v < lo) lo = v;
                if (v > hi) hi = v;
            }
            if (lo == hi) {
                lo -= 1.0;
                hi += 1.0;
            }
            double margin = (hi - lo) * 0.06;
            this.minY = lo - margin;
            this.maxY = hi + margin;
            repaint();
        }

        public void zoomX(double factor, double anchorRatio) {
            if (currentRecording == null) return;
            int total = currentRecording.getSamplesPerChannel();
            if (total <= 1) return;

            int span = endSample - startSample;
            int newSpan = (int) Math.max(20, Math.min(total, span * factor));
            int anchorSample = startSample + (int) (span * anchorRatio);

            startSample = Math.max(0, anchorSample - (int) (newSpan * anchorRatio));
            endSample = Math.min(total, startSample + newSpan);
            if (endSample - startSample < newSpan) {
                startSample = Math.max(0, endSample - newSpan);
            }
            repaint();
        }

        public void zoomY(double factor, double anchorRatioFromTop) {
            double span = maxY - minY;
            double newSpan = Math.max(1e-6, span * factor);
            double anchorVal = maxY - (span * anchorRatioFromTop);

            maxY = anchorVal + (newSpan * anchorRatioFromTop);
            minY = maxY - newSpan;
            repaint();
        }

        private void pan(int dxPixels, int dyPixels) {
            if (currentRecording == null) return;
            int plotW = Math.max(1, getWidth() - PAD_LEFT - PAD_RIGHT);
            int plotH = Math.max(1, getHeight() - PAD_TOP - PAD_BOTTOM);

            int total = currentRecording.getSamplesPerChannel();
            int xSpan = endSample - startSample;
            int sampleShift = (int) (-dxPixels * ((double) xSpan / plotW));
            if (startSample + sampleShift < 0) sampleShift = -startSample;
            if (endSample + sampleShift > total) sampleShift = total - endSample;
            startSample += sampleShift;
            endSample += sampleShift;

            double ySpan = maxY - minY;
            double valShift = dyPixels * (ySpan / plotH);
            minY += valShift;
            maxY += valShift;

            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (currentRecording == null) return;

            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int plotW = getWidth() - PAD_LEFT - PAD_RIGHT;
            int plotH = getHeight() - PAD_TOP - PAD_BOTTOM;
            if (plotW <= 10 || plotH <= 10) {
                g2.dispose();
                return;
            }

            double[] data = currentRecording.getChannel(channelIdx);
            if (data.length == 0 || endSample <= startSample) {
                g2.dispose();
                return;
            }

            g2.setColor(new Color(45, 49, 56));
            g2.drawRect(PAD_LEFT, PAD_TOP, plotW, plotH);

            g2.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 11));
            for (int i = 0; i <= 4; i++) {
                double frac = i / 4.0;
                int y = PAD_TOP + (int) (frac * plotH);
                double val = maxY - frac * (maxY - minY);
                g2.setColor(new Color(38, 42, 48));
                g2.drawLine(PAD_LEFT, y, PAD_LEFT + plotW, y);
                g2.setColor(new Color(160, 168, 180));
                g2.drawString(String.format("%.2f", val), 8, y + 4);
            }

            double dt = currentRecording.getSampleIntervalSec();
            for (int i = 0; i <= 4; i++) {
                double frac = i / 4.0;
                int x = PAD_LEFT + (int) (frac * plotW);
                int sampleAtTick = startSample + (int) (frac * (endSample - startSample));
                double timeSec = sampleAtTick * dt;
                g2.drawString(String.format("%.3fs", timeSec), x - 18, PAD_TOP + plotH + 20);
            }

            Shape oldClip = g2.getClip();
            g2.setClip(PAD_LEFT, PAD_TOP, plotW, plotH);

            Path2D.Double path = new Path2D.Double();
            int visibleSamples = endSample - startSample;
            double samplesPerPixel = (double) visibleSamples / plotW;
            double yScale = plotH / (maxY - minY);

            boolean started = false;
            if (samplesPerPixel <= 2.0) {
                for (int i = startSample; i < endSample; i++) {
                    double x = PAD_LEFT + ((double) (i - startSample) / visibleSamples) * plotW;
                    double y = padTopY(data[i], yScale);
                    if (!started) {
                        path.moveTo(x, y);
                        started = true;
                    } else {
                        path.lineTo(x, y);
                    }
                }
            } else {
                for (int px = 0; px < plotW; px++) {
                    int bStart = startSample + (int) (px * samplesPerPixel);
                    int bEnd = Math.min(endSample, startSample + (int) ((px + 1) * samplesPerPixel));
                    if (bStart >= bEnd) continue;

                    double bucketMin = Double.POSITIVE_INFINITY;
                    double bucketMax = Double.NEGATIVE_INFINITY;
                    for (int i = bStart; i < bEnd; i++) {
                        double v = data[i];
                        if (v < bucketMin) bucketMin = v;
                        if (v > bucketMax) bucketMax = v;
                    }

                    double x = PAD_LEFT + px;
                    double yTop = padTopY(bucketMax, yScale);
                    double yBot = padTopY(bucketMin, yScale);

                    if (!started) {
                        path.moveTo(x, yTop);
                        started = true;
                    } else {
                        path.lineTo(x, yTop);
                    }
                    path.lineTo(x, yBot);
                }
            }

            g2.setColor(new Color(78, 168, 255));
            g2.setStroke(new BasicStroke(1.2f));
            g2.draw(path);

            if (workingResult != null && workingResult.getChannelIndex() == channelIdx) {
                if (workingResult.isManualMode()) {
                    drawManualPoints(g2, workingResult.getPeakMarkersSec(), data, yScale, plotW, plotH, dt);
                } else {
                    drawVerticalMarkers(g2, workingResult.getStimulusMarkersSec(), MarkerType.STIMULUS, new Color(65, 145, 255, 190), 1.3f, plotW, plotH, dt);
                    drawVerticalMarkers(g2, workingResult.getPeakMarkersSec(), MarkerType.PEAK_START, new Color(60, 215, 110, 210), 1.3f, plotW, plotH, dt);
                    drawVerticalMarkers(g2, workingResult.getDipMarkersSec(), MarkerType.DIP_END, new Color(255, 175, 55, 220), 1.3f, plotW, plotH, dt);
                }
            }

            g2.setClip(oldClip);
            g2.dispose();
        }

        private double padTopY(double val, double yScale) {
            return PAD_TOP + (maxY - val) * yScale;
        }

        private void drawManualPoints(Graphics2D g2, double[] timesSec, double[] data, double yScale, int plotW, int plotH, double dt) {
            if (timesSec == null || dt <= 0) return;

            int visibleSamples = endSample - startSample;
            for (int i = 0; i < timesSec.length; i++) {
                double t = timesSec[i];
                if (t < 0) continue;
                double samplePos = t / dt;
                if (samplePos >= startSample && samplePos <= endSample) {
                    int x = PAD_LEFT + (int) (((samplePos - startSample) / visibleSamples) * plotW);
                    int sIdx = Math.max(0, Math.min(data.length - 1, (int) Math.round(samplePos)));
                    double y = padTopY(data[sIdx], yScale);

                    boolean isHighlighted = (hoveredMarker != null && hoveredMarker.type == MarkerType.PEAK_START && hoveredMarker.pulseIndex == i)
                            || (activeMarker != null && activeMarker.type == MarkerType.PEAK_START && activeMarker.pulseIndex == i);

                    Color baseColor = new Color(60, 215, 110, 220);
                    g2.setColor(isHighlighted ? baseColor.brighter() : baseColor);
                    g2.setStroke(new BasicStroke(isHighlighted ? 2.4f : 1.3f));
                    g2.drawLine(x, PAD_TOP, x, PAD_TOP + plotH);

                    double r = isHighlighted ? 4.5 : 3.5;
                    g2.fill(new Ellipse2D.Double(x - r, y - r, r * 2, r * 2));
                }
            }
        }

        private void drawVerticalMarkers(Graphics2D g2, double[] timesSec, MarkerType type, Color color, float strokeWidth, int plotW, int plotH, double dt) {
            if (timesSec == null || dt <= 0) return;

            int visibleSamples = endSample - startSample;
            for (int i = 0; i < timesSec.length; i++) {
                double t = timesSec[i];
                if (t <= 0) continue;
                double samplePos = t / dt;
                if (samplePos >= startSample && samplePos <= endSample) {
                    int x = PAD_LEFT + (int) (((samplePos - startSample) / visibleSamples) * plotW);

                    boolean isHighlighted = (hoveredMarker != null && hoveredMarker.type == type && hoveredMarker.pulseIndex == i)
                            || (activeMarker != null && activeMarker.type == type && activeMarker.pulseIndex == i);

                    if (isHighlighted) {
                        g2.setColor(color.brighter());
                        g2.setStroke(new BasicStroke(2.6f));
                    } else {
                        g2.setColor(color);
                        g2.setStroke(new BasicStroke(strokeWidth));
                    }
                    g2.drawLine(x, PAD_TOP, x, PAD_TOP + plotH);
                }
            }
        }
    }
}
