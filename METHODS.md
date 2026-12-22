# BrainFog Algorithmic Methodology (v1.0.0)

This document describes the signal processing, event detection, and quantitative scoring algorithms implemented in **BrainFog** (`com.app.analysis`) to support reproducible reporting in academic publications.

---

## 1. ABF1 & ABF2 Ingestion (`AbfReader`, `AbfRecording`)

BrainFog parses Axon Binary Format (`ABF1` and `ABF2`) recordings directly in Java without native C/C++ libraries:
* **Sampling Rate (*f*<sub>s</sub>):** Extracted from the file header/protocol section and converted to Hz, yielding sample interval Δ*t* = 1 / *f*<sub>s</sub> (in seconds) and Δ*t*<sub>ms</sub> = 1000 / *f*<sub>s</sub> (in milliseconds).
* **Multi-Channel & Episodic Support:** Channel scaling factors, offset corrections, and analog-to-digital gain multipliers are applied during deserialization so all downstream calculations operate in physical units (e.g.,mV or pA).

---

## 2. Signal Conditioning & Robust Baseline Estimation (`SignalSmoother`, `BaselineStats`)

### A. Pre-Detection Smoothing (`SignalSmoother`)
To suppress high-frequency thermal and instrumentation noise before stimulus detection, BrainFog applies a symmetric moving-average filter to the raw trace *V*[*n*]:

```math
V_{\text{smooth}}[n] = \frac{1}{2M + 1} \sum_{k=-M}^{M} V[n + k]
```

where *M* is the half-window sample radius. All final reported amplitudes, slopes, and areas are computed on the **unsmoothed raw voltage trace** *V*[*n*] to preserve true kinetic fidelity.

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

where 1.4826 is the scale factor equating MAD to the standard deviation of a normal distribution. Each sample's deviation from baseline is normalized as a modified z-score:

```math
z[n] = \frac{V[n] - \tilde{V}_{\text{base}}}{\hat{\sigma}}
```

---

## 3. Replenishment Protocol Stimulus Detection (`StimulusDetector`)

In **Replenishment** mode (`detectReplenishment`), BrainFog locates stimulus artifacts using a protocol-specific timing template configured for the 100 Hz train and recovery recordings used during development (for recordings with arbitrary stimulus timing, **Manual Mode** supports custom event placement):

1. **Initial Trigger Localization:** Skipping the initial 10 ms of the recording, the detector identifies the first stimulus artifact peak exceeding the user-defined MAD threshold.
2. **Protocol Template Projection:** From the initial stimulus sample *n*<sub>0</sub>, BrainFog projects expected stimulus timestamps across two phases for a configured pulse count *N* (with *N*<sub>train</sub> = max(0, *N* − 9)):
   * **Conditioning Train (100 Hz):** *N*<sub>train</sub> pulses spaced at Δ*t* = 10 ms (advancing past any unrecorded remainder of a 50-pulse conditioning train plus a \(125\text{ ms}\) post-train interval).
   * **Recovery Phase (9 pulses):** Seven recovery pulses spaced at Δ*t* = 125 ms, followed by an eighth pulse at +1.000 s and a ninth pulse at +4.000 s.
3. **Local Artifact Snapping:** Each projected timestamp is refined by snapping to the exact local voltage maximum within a ±5 search window (`snapToLocalMax`).

---

## 4. Candidate-Scored Peak-to-Dip fEPSP Slope (`SlopeAnalyzer`)

Following each stimulus marker *t*<sub>stim</sub>[*i*], `SlopeAnalyzer` identifies the optimal pre-synaptic peak (*n*<sub>peak</sub>) and postsynaptic trough (*n*<sub>dip</sub>) pair and computes the peak-to-dip slope:

1. **Phase-Adaptive Search Windows:** After blanking the capacitive stimulus artifact by `frontBufferSamples`, the post-stimulus search window is bounded by:
   * **Conditioning Train (*i* < *N* − 9):** 9.5 ms (preventing overlap into the subsequent 10 ms train pulse).
   * **Recovery Pulses (*i* ≥ *N* − 9):** 30.0 ms.
2. **Local Extrema Detection:** Within the search window, candidate peaks and dips are identified as points satisfying both immediate (±1 sample) and neighborhood (±5 samples) extrema criteria:

```math
V[s] \ge V[s \pm 1] \;\land\; V[s] \ge V[s \pm 5] \quad (\text{peaks})
```

```math
V[s] \le V[s \pm 1] \;\land\; V[s] \le V[s \pm 5] \quad (\text{dips})
```

3. **Two-Pass Slope & Gaussian Separation Scoring:** For every valid pair satisfying *n*<sub>dip</sub> − *n*<sub>peak</sub> > *N*<sub>prox</sub> (`proximityLimitSamples`), the peak-to-dip slope is computed as:

```math
m(n_{\text{peak}}, n_{\text{dip}}) = \frac{V[n_{\text{dip}}] - V[n_{\text{peak}}]}{n_{\text{dip}} - n_{\text{peak}}}
```

Letting *m*<sub>min</sub> < 0 denote the steepest downward slope among all valid pairs in the window, each candidate pair is scored by combining normalized negative slope steepness with a Gaussian time-separation bonus centered at μ<sub>sep</sub> = 3.0 ms (σ<sub>sep</sub> = 1.5 ms):

```math
\text{Score}(n_{\text{peak}}, n_{\text{dip}}) = 100 \cdot \frac{m(n_{\text{peak}}, n_{\text{dip}})}{m_{\min}} + W_{\text{dist}} \cdot \exp\left(-\frac{1}{2}\left(\frac{\Delta t_{\text{ms}} - 3.0}{1.5}\right)^2\right)
```

where Δ*t*<sub>ms</sub> = 1000 · (*n*<sub>dip</sub> − *n*<sub>peak</sub>) / *f*<sub>s</sub>, and the separation weight *W*<sub>dist</sub> equals 125.0 during conditioning train pulses and 75.0 during recovery pulses. The pair maximizing Score is selected.

---

## 5. Theta-Burst Stimulus Detection & Chord-Area Scoring (`StimulusDetector`, `ThetaBurstAnalyzer`)

### A. Adaptive Burst Timing Detection (`detectThetaBurst`)
1. **Intra- & Inter-Burst Interval Measurement:** Skipping the initial 200 ms baseline, `detectThetaBurst` locates the first threshold-crossing stimulus peak (*n*<sub>1</sub>), measures the intra-burst pulse spacing Δ*n*<sub>intra</sub> from the second pulse (> 4.5 ms refractory guard; fallback 10 ms), and measures the inter-burst gap Δ*n*<sub>inter</sub> following the 4th burst pulse (> 55 ms guard; fallback 170 ms).
2. **Burst Projection & Snapping:** All *N* stimulus positions (grouped into 4-pulse bursts) are projected using Δ*n*<sub>intra</sub> and Δ*n*<sub>inter</sub> and snapped to the exact local voltage maximum within ±6 ms (`snapToLocalMax`).

### B. O(1) Prefix-Sum Chord-Enclosed Area (`ThetaBurstAnalyzer`)
For each pulse *x*, `ThetaBurstAnalyzer` defines an analysis window from *n*<sub>start</sub> = *n*<sub>stim</sub>[*x*] + *N*<sub>front</sub> up to 0.5 ms before the next stimulus pulse (or 15.0 ms post-stimulus on every 4th pulse of a burst). Precomputing a prefix sum *P*[*k*] = Σ *y*[*n*<sub>start</sub> + *j*] for *j* = 0 to *k* − 1, the discrete negative area enclosed between the linear chord connecting (*f*, *y*<sub>f</sub>) to (*r*, *y*<sub>r</sub>) and the trace *y* over *n* = *r* − *f* samples is evaluated in *O*(1) time:

```math
A_{\text{samples}}(f, r) = \left[\frac{n}{2}(y_f + y_r) - \frac{1}{2}(y_r - y_f)\right] - \bigl(P[r] - P[f]\bigr)
```

Multiplying by the sample interval in milliseconds yields the physical integrated area *A*<sub>phys</sub> = *A*<sub>samples</sub> · Δ*t*<sub>ms</sub> (in mV·ms).

### C. Three-Component Candidate Boundary Scoring
Across all candidate onset/recovery pairs (*f*, *r*) satisfying *r* − *f* > *N*<sub>prox</sub> (`minPeakDistanceSamples`), `ThetaBurstAnalyzer` selects the boundary pair maximizing a composite score combining chord-enclosed area, trough capture depth, and an empirically calibrated Gaussian duration prior (μ<sub>d</sub> = 5.8085 ms, σ<sub>d</sub> = 1.3576 ms):

```math
\text{Score}(f, r) = \underbrace{150 \cdot \frac{A_{\text{samples}}(f, r)}{A_{\max}}}_{\text{Normalized Chord Area}} + \underbrace{50 \cdot \exp\!\left(-\frac{1}{2}\left(\frac{\Delta t_{\text{ms}} - 5.8085}{1.3576}\right)^2\right)}_{\text{Empirical Duration Prior}} + \underbrace{50 \cdot \min\!\left(\frac{y_{\min}(f, r)}{y_{\min,\text{win}}},\; \frac{y_{\min,\text{win}}}{y_{\min}(f, r)}\right)}_{\text{Trough Depth Capture}}
```

where *A*<sub>max</sub> is the maximum chord-enclosed area in the window, *y*<sub>min</sub>(*f*, *r*) is the minimum voltage spanned by [*f*, *r*], and *y*<sub>min,win</sub> is the global minimum voltage in the post-stimulus window.

---

## 6. Interactive Curation & Manual Mode (`GraphViewerDialog`, `AnalysisResult`)

* **Trace Decimation:** `GraphViewerDialog` renders large recordings via peak-preserving min-max bucket decimation (retaining both the minimum and maximum sample per horizontal pixel column) so spike and artifact amplitudes never attenuate when zoomed out.
* **Metric Consistency:** Every marker adjustment—dragging an existing marker horizontally, inserting a marker or pair with `P`, or deleting an event with `Delete`/`Backspace`—invokes the exact same `SlopeAnalyzer` and `ThetaBurstAnalyzer` routines used during batch automation, ensuring identical mathematical definitions across automated and manually curated datasets.
