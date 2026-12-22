# BrainFog Algorithmic Methodology (v1.0.0)

This document describes the signal processing, event detection, and quantitative scoring algorithms implemented in **BrainFog** (`com.app.analysis`) to support reproducible reporting in academic publications.

---

## 1. ABF1 & ABF2 Ingestion (`AbfReader`, `AbfRecording`)

BrainFog parses Axon Binary Format (`ABF1` and `ABF2`) recordings directly in Java without native C/C++ libraries:
* **Sampling Rate (\(f_s\)):** Extracted from the file header/protocol section and converted to Hz, yielding sample interval \(\Delta t = 1 / f_s\) (in seconds) and \(\Delta t_{\text{ms}} = 1000 / f_s\) (in milliseconds).
* **Multi-Channel & Episodic Support:** Channel scaling factors, offset corrections, and analog-to-digital gain multipliers are applied during deserialization so all downstream calculations operate in physical units (e.g., \(\text{mV}\) or \(\text{pA}\)).

---

## 2. Signal Conditioning & Robust Baseline Estimation (`SignalSmoother`, `BaselineStats`)

### A. Pre-Detection Smoothing (`SignalSmoother`)
To suppress high-frequency thermal and instrumentation noise before stimulus detection, BrainFog applies a symmetric moving-average filter to the raw trace \(V[n]\):

```math
V_{\text{smooth}}[n] = \frac{1}{2M + 1} \sum_{k=-M}^{M} V[n + k]
```

where \(M\) is the half-window sample radius. All final reported amplitudes, slopes, and areas are computed on the **unsmoothed raw voltage trace** \(V[n]\) to preserve true kinetic fidelity.

### B. MAD Noise Floor & Modified Z-Score (`BaselineStats`)
Because electrophysiology recordings contain large stimulus artifacts and synaptic responses that distort standard mean and variance, BrainFog estimates baseline noise using the **Median Absolute Deviation (MAD)**:

```math
\tilde{V}_{\text{base}} = \text{median}\left(V_{\text{base}}\right)
```

```math
\text{MAD} = \text{median}\left(\left|V_{\text{base}}[n] - \tilde{V}_{\text{base}}\right|\right)
```

```math
\hat{\sigma} = 1.4826 \times \text{MAD}
```

where \(1.4826\) is the scale factor equating MAD to the standard deviation of a normal distribution. Each sample's deviation from baseline is normalized as a modified z-score:

```math
z[n] = \frac{V[n] - \tilde{V}_{\text{base}}}{\hat{\sigma}}
```

---

## 3. Replenishment Protocol Stimulus Detection (`StimulusDetector`)

In **Replenishment** mode (`detectReplenishment`), BrainFog locates stimulus artifacts using a protocol-specific timing template configured for the 100 Hz train and recovery recordings used during development (for recordings with arbitrary stimulus timing, **Manual Mode** supports custom event placement):

1. **Initial Trigger Localization:** Skipping the initial \(10\text{ ms}\) of the recording, the detector identifies the first stimulus artifact peak exceeding the user-defined MAD threshold.
2. **Protocol Template Projection:** From the initial stimulus sample \(n_0\), BrainFog projects expected stimulus timestamps across two phases for a configured pulse count \(N\) (with \(N_{\text{train}} = \max(0, N - 9)\)):
   * **Conditioning Train (\(100\text{ Hz}\)):** \(N_{\text{train}}\) pulses spaced at \(\Delta t = 10\text{ ms}\) (advancing past any unrecorded remainder of a 50-pulse conditioning train plus a \(125\text{ ms}\) post-train interval).
   * **Recovery Phase (9 pulses):** Seven recovery pulses spaced at \(\Delta t = 125\text{ ms}\), followed by an eighth pulse at \(+1.000\text{ s}\) and a ninth pulse at \(+4.000\text{ s}\).
3. **Local Artifact Snapping:** Each projected timestamp is refined by snapping to the exact local voltage maximum within a \(\pm 5\text{ ms}\) search window (`snapToLocalMax`).

---

## 4. Candidate-Scored Peak-to-Dip fEPSP Slope (`SlopeAnalyzer`)

Following each stimulus marker \(t_{\text{stim}}[i]\), `SlopeAnalyzer` identifies the optimal pre-synaptic peak (\(n_{\text{peak}}\)) and postsynaptic trough (\(n_{\text{dip}}\)) pair and computes the peak-to-dip slope:

1. **Phase-Adaptive Search Windows:** After blanking the capacitive stimulus artifact by `frontBufferSamples`, the post-stimulus search window is bounded by:
   * **Conditioning Train (\(i < N - 9\)):** \(9.5\text{ ms}\) (preventing overlap into the subsequent \(10\text{ ms}\) train pulse).
   * **Recovery Pulses (\(i \ge N - 9\)):** \(30.0\text{ ms}\).
2. **Local Extrema Detection:** Within the search window, candidate peaks and dips are identified as points satisfying both immediate (\(\pm 1\) sample) and neighborhood (\(\pm 5\) samples) extrema criteria:

```math
V[s] \ge V[s \pm 1] \;\land\; V[s] \ge V[s \pm 5] \quad (\text{peaks})
```

```math
V[s] \le V[s \pm 1] \;\land\; V[s] \le V[s \pm 5] \quad (\text{dips})
```

3. **Two-Pass Slope & Gaussian Separation Scoring:** For every valid pair satisfying \(n_{\text{dip}} - n_{\text{peak}} > N_{\text{prox}}\) (`proximityLimitSamples`), the peak-to-dip slope is computed as:

```math
m(n_{\text{peak}}, n_{\text{dip}}) = \frac{V[n_{\text{dip}}] - V[n_{\text{peak}}]}{n_{\text{dip}} - n_{\text{peak}}}
```

Letting \(m_{\min} < 0\) denote the steepest downward slope among all valid pairs in the window, each candidate pair is scored by combining normalized negative slope steepness with a Gaussian time-separation bonus centered at \(\mu_{\text{sep}} = 3.0\text{ ms}\) (\(\sigma_{\text{sep}} = 1.5\text{ ms}\)):

```math
\text{Score}(n_{\text{peak}}, n_{\text{dip}}) = 100 \cdot \frac{m(n_{\text{peak}}, n_{\text{dip}})}{m_{\min}} + W_{\text{dist}} \cdot \exp\left(-\frac{1}{2}\left(\frac{\Delta t_{\text{ms}} - 3.0}{1.5}\right)^2\right)
```

where \(\Delta t_{\text{ms}} = 1000 \cdot (n_{\text{dip}} - n_{\text{peak}}) / f_s\), and the separation weight \(W_{\text{dist}}\) equals \(125.0\) during conditioning train pulses and \(75.0\) during recovery pulses. The pair maximizing \(\text{Score}\) is selected.

---

## 5. Theta-Burst Stimulus Detection & Chord-Area Scoring (`StimulusDetector`, `ThetaBurstAnalyzer`)

### A. Adaptive Burst Timing Detection (`detectThetaBurst`)
1. **Intra- & Inter-Burst Interval Measurement:** Skipping the initial \(200\text{ ms}\) baseline, `detectThetaBurst` locates the first threshold-crossing stimulus peak (\(n_1\)), measures the intra-burst pulse spacing \(\Delta n_{\text{intra}}\) from the second pulse (\(> 4.5\text{ ms}\) refractory guard; fallback \(10\text{ ms}\)), and measures the inter-burst gap \(\Delta n_{\text{inter}}\) following the 4th burst pulse (\(> 55\text{ ms}\) guard; fallback \(170\text{ ms}\)).
2. **Burst Projection & Snapping:** All \(N\) stimulus positions (grouped into 4-pulse bursts) are projected using \(\Delta n_{\text{intra}}\) and \(\Delta n_{\text{inter}}\) and snapped to the exact local voltage maximum within \(\pm 6\text{ ms}\) (`snapToLocalMax`).

### B. \(O(1)\) Prefix-Sum Chord-Enclosed Area (`ThetaBurstAnalyzer`)
For each pulse \(x\), `ThetaBurstAnalyzer` defines an analysis window from \(n_{\text{start}} = n_{\text{stim}}[x] + N_{\text{front}}\) up to \(0.5\text{ ms}\) before the next stimulus pulse (or \(15.0\text{ ms}\) post-stimulus on every 4th pulse of a burst). Precomputing a prefix sum \(P[k] = \sum_{j=0}^{k-1} y[n_{\text{start}} + j]\), the discrete negative area enclosed between the linear chord connecting \((f, y_f)\) to \((r, y_r)\) and the trace \(y\) over \(n = r - f\) samples is evaluated in \(O(1)\) time:

```math
A_{\text{samples}}(f, r) = \left[\frac{n}{2}(y_f + y_r) - \frac{1}{2}(y_r - y_f)\right] - \bigl(P[r] - P[f]\bigr)
```

Multiplying by the sample interval in milliseconds yields the physical integrated area \(A_{\text{phys}} = A_{\text{samples}} \cdot \Delta t_{\text{ms}}\) (in \(\text{mV}\cdot\text{ms}\)).

### C. Three-Component Candidate Boundary Scoring
Across all candidate onset/recovery pairs \((f, r)\) satisfying \(r - f > N_{\text{prox}}\) (`minPeakDistanceSamples`), `ThetaBurstAnalyzer` selects the boundary pair maximizing a composite score combining chord-enclosed area, trough capture depth, and an empirically calibrated Gaussian duration prior (\(\mu_d = 5.8085\text{ ms}\), \(\sigma_d = 1.3576\text{ ms}\)):

```math
\text{Score}(f, r) = \underbrace{150 \cdot \frac{A_{\text{samples}}(f, r)}{A_{\max}}}_{\text{Normalized Chord Area}} + \underbrace{50 \cdot \exp\!\left(-\frac{1}{2}\left(\frac{\Delta t_{\text{ms}} - 5.8085}{1.3576}\right)^2\right)}_{\text{Empirical Duration Prior}} + \underbrace{50 \cdot \min\!\left(\frac{y_{\min}(f, r)}{y_{\min,\text{win}}},\; \frac{y_{\min,\text{win}}}{y_{\min}(f, r)}\right)}_{\text{Trough Depth Capture}}
```

where \(A_{\max}\) is the maximum chord-enclosed area in the window, \(y_{\min}(f, r)\) is the minimum voltage spanned by \([f, r]\), and \(y_{\min,\text{win}}\) is the global minimum voltage in the post-stimulus window.

---

## 6. Interactive Curation & Manual Mode (`GraphViewerDialog`, `AnalysisResult`)

* **Trace Decimation:** `GraphViewerDialog` renders large recordings via peak-preserving min-max bucket decimation (retaining both the minimum and maximum sample per horizontal pixel column) so spike and artifact amplitudes never attenuate when zoomed out.
* **Metric Consistency:** Every marker adjustment—dragging an existing marker horizontally, inserting a marker or pair with `P`, or deleting an event with `Delete`/`Backspace`—invokes the exact same `SlopeAnalyzer` and `ThetaBurstAnalyzer` routines used during batch automation, ensuring identical mathematical definitions across automated and manually curated datasets.
