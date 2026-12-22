# BrainFog

[![DOI](https://zenodo.org/badge/github/1506593884.svg)](https://doi.org/10.5281/zenodo.25518775)

**BrainFog** is a fast, cross-platform, zero-native-dependency desktop application for analyzing Axon Binary Format (`ABF1` and `ABF2`) electrophysiology traces. Built in Java 17 with a modern dark-mode UI, it automates stimulus artifact detection, fEPSP slope quantification, and theta-burst area scoring—while giving researchers full interactive control to inspect and refine markers on every trace.

---

## Key Features

* **Native ABF1 & ABF2 Reader:** Pure-Java parser (`AbfReader`) with no C/C++ DLLs or external runtime dependencies.
* **Three Analysis Modes:**
  * **Replenishment:** Quantifies paired/train stimulus responses, peak-to-dip slopes, amplitudes, and baseline deflections.
  * **ThetaBurst:** Detects high-frequency theta-burst stimulus trains and scores individual burst envelope areas using O(1) prefix-sum chord integration and duration weighting.
  * **Manual Mode:** Click-to-place (`P`), drag-to-nudge, and delete (`Delete`/`Backspace`) markers directly on the trace for custom or edge-case recordings.
* **Interactive Java2D Trace Viewer (`GraphViewerDialog`):**
  * High-speed min-max peak-preserving decimation for multi-million-sample recordings.
  * Independent X/Y axis zooming, panning, per-file channel switching, and persistent zoom/channel state across batch files.
  * Real-time visual overlay of baseline windows, stimulus artifacts, peak starts, and dip ends.
* **Batch Processing & Flexible Export:**
  * Multi-file background queue (`SwingWorker`) with per-file review and re-analysis.
  * Export customizable columns (`X`, `Y`, `Slope`, `Mean Y`, `Area`) to horizontal `.csv` or formatted `.xlsx` workbooks.

---

## Installation

Download the native installer for your operating system from the [GitHub Releases](https://github.com/Coldob/BrainFog/releases) page (each installer bundles its own Java 17 runtime—no separate Java installation required):

| Operating System | Installer | Notes |
| :--- | :--- | :--- |
| **macOS** (Apple Silicon & Intel) | `BrainFog-1.0.0.dmg` | Open the `.dmg` and drag **BrainFog** to `Applications`. *(If Gatekeeper warns on an unsigned build, right-click the app → **Open**, or run `xattr -cr /Applications/BrainFog.app`.)* |
| **Windows** (64-bit) | `BrainFog-1.0.0.exe` | Run the installer wizard; creates a Start Menu shortcut. |
| **Linux** (Debian/Ubuntu) | `brainfog_1.0.0_amd64.deb` | Install via `sudo apt install ./brainfog_1.0.0_amd64.deb`. |

### Building from Source
Requires **JDK 17+** and **Maven 3.8+**:
```bash
git clone https://github.com/Coldob/BrainFog
cd BrainFog
mvn clean package
java -jar target/BrainFog-1.0.0.jar
```

---

## Usage Workflow

1. **Select Input & Output:** Choose one or more `.abf` files (or a folder) and specify an output directory.
2. **Choose Analysis Mode:** Select **Replenishment**, **ThetaBurst**, or **Manual**, and configure your sigma threshold and millisecond buffer windows.
3. **Run & Inspect:** Click **Run** to batch-analyze all queued files, then click **View Graph** to inspect each recording in `GraphViewerDialog`.
* **Zoom / Pan:** Scroll to zoom X/Y axes; drag background to pan; press `R` to reset view.
* **Adjust Markers:** Drag any marker horizontally to refine its timestamp, press `P` at the cursor to insert a point/pair in Manual mode, or select a marker and press `Delete` to remove it.
4. **Export:** Select your desired output metrics (`X`, `Y`, `Slope`, `Mean Y`, `Area`) and export to `.csv` or `.xlsx`.

---

## Author's Note

Hi, this project took a long time to build in order to save me time. I will try my best to resolve any issues that occur or implement suggested changes (some of which I have already thought of—TBD). You can reach me by email at coledobar@gmail.com; I will try to respond in a timely manner, though I do get busy. Special thanks to the Arancio Lab for data and to Aolin Gong for early conceptual ideas toward the ThetaBurst analysis.

---

## Algorithmic Methodology & Citation

Full mathematical definitions of BrainFog's signal processing, baseline MAD thresholding, slope regression, and theta-burst area scoring are documented in **[METHODS.md](METHODS.md)** for direct inclusion in academic manuscripts.

The citation for BrainFog can be found in the metadata in **[CITATION.cff](CITATION.cff)** (or click **"Cite this repository"** in the right-hand sidebar on GitHub to copy BibTeX/APA citations) and is permanently archived via Zenodo at **[10.5281/zenodo.25518775](https://doi.org/10.5281/zenodo.25518775)**.
