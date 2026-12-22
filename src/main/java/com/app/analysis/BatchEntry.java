package com.app.analysis;

import java.io.File;

public class BatchEntry {
    private final File file;
    private int targetChannelIndex = 0;
    private AnalysisResult analysisResult;
    private boolean edited;

    public BatchEntry(File file) {
        this.file = file;
    }

    public File getFile() {
        return file;
    }

    public String getFileName() {
        return file.getName();
    }

    public int getTargetChannelIndex() {
        return targetChannelIndex;
    }

    public void setTargetChannelIndex(int targetChannelIndex) {
        this.targetChannelIndex = targetChannelIndex;
    }

    public AnalysisResult getAnalysisResult() {
        return analysisResult;
    }

    public void setAnalysisResult(AnalysisResult analysisResult) {
        this.analysisResult = analysisResult;
        this.edited = false;
    }

    public boolean isAnalyzed() {
        return analysisResult != null;
    }

    public boolean isEdited() {
        return edited;
    }

    public void markEdited() {
        this.edited = true;
    }

    @Override
    public String toString() {
        String chTag = targetChannelIndex > 0 ? "[Ch " + targetChannelIndex + "] " : "";
        if (!isAnalyzed()) {
            return "[Pending]  " + chTag + file.getName();
        }
        return (edited ? "[Edited]   ✎ " : "[Analyzed] ✓ ") + chTag + file.getName();
    }
}
