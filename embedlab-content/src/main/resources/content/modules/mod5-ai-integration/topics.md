# Module V — AI Integration in Embedded Systems

<!-- topic -->
```json
{
 "id": "m5-preprocessing",
 "title": "Sensor windowing and feature extraction",
 "summary": "Sampling, windows, DC removal, normalisation and RMS features for TinyML.",
 "objectives": [
  "Compute mean-removed, normalised windows",
  "Compute RMS and peak features"
 ],
 "keyPoints": [
  "Sample at more than twice the highest frequency of interest",
  "Window = fixed block of samples",
  "Remove the mean (DC), then scale to the training range",
  "RMS = sqrt(mean of squared deviations)"
 ],
 "formulas": [
  {
   "name": "Mean",
   "expr": "μ = (1/N) Σ xᵢ"
  },
  {
   "name": "RMS (centred)",
   "expr": "RMS = sqrt((1/N) Σ (xᵢ − μ)²)"
  }
 ],
 "tags": [
  "exp:exp13",
  "exp:exp15"
 ],
 "quiz": [
  {
   "q": "The mean of 102, 105, 110, 98, 120, 115, 101, 108 is:",
   "options": [
    "105",
    "107.375",
    "108",
    "110"
   ],
   "answer": 1,
   "explain": "859 / 8."
  },
  {
   "q": "Subtracting the window mean removes:",
   "options": [
    "Noise",
    "The DC offset",
    "The RMS",
    "Aliasing"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "At 100 Hz sampling, the highest frequency captured without aliasing is:",
   "options": [
    "25 Hz",
    "50 Hz",
    "100 Hz",
    "200 Hz"
   ],
   "answer": 1,
   "explain": "Nyquist."
  },
  {
   "q": "RMS measures:",
   "options": [
    "The average sign",
    "Signal energy",
    "The maximum",
    "Frequency"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "The mapping (raw / 4095) × 2 − 1 converts the ADC range to:",
   "options": [
    "0…1",
    "−1…+1",
    "0…4095",
    "−0.5…+0.5"
   ],
   "answer": 1,
   "explain": ""
  }
 ],
 "viva": [
  {
   "q": "Why must on-device preprocessing match training?",
   "a": "The model learned a particular input distribution; different scaling or windowing shifts the inputs and degrades accuracy."
  }
 ]
}
```
A model sees **features**, not raw samples. A typical pipeline: sample the sensor at a fixed rate (100 Hz in Exp 13),
collect a **window** of N samples, subtract the window's **mean** to remove the DC offset, scale to the range used in
training, and compute compact features such as **RMS** (signal energy) and **peak**.

Worked example (Exp 13 static): the samples 102, 105, 110, 98, 120, 115, 101, 108 sum to 859, so μ = 107.375. Dividing
the deviations by 20 gives −0.269, −0.119, 0.131, −0.469, 0.631, 0.381, −0.319, 0.031.

The device must preprocess **exactly** as during training — the same scale, offset and window length.

<!-- topic -->
```json
{
 "id": "m5-quantization",
 "title": "Int8 quantization and TensorFlow Lite Micro",
 "summary": "Affine quantization, calibration, model size and deploying a model as a C array.",
 "objectives": [
  "Quantize and dequantize values with scale and zero point",
  "Explain model size and the tensor arena"
 ],
 "keyPoints": [
  "q = round(x / scale) + zero_point, clamped to −128…127",
  "x = scale × (q − zero_point)",
  "Weights: symmetric int8; biases int32; activations asymmetric",
  "model_data.h = the .tflite file as an aligned C array"
 ],
 "formulas": [
  {
   "name": "Quantize",
   "expr": "q = clamp(round(x / s) + z, −128, 127)"
  },
  {
   "name": "Dequantize",
   "expr": "x = s × (q − z)"
  }
 ],
 "tags": [
  "exp:exp14"
 ],
 "quiz": [
  {
   "q": "With scale 1/127.5 and zero point 0, quantize(1.0) after clamping is:",
   "options": [
    "128",
    "127",
    "126",
    "1"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "quantize(−1.0) with the same parameters is:",
   "options": [
    "−127",
    "−128",
    "0",
    "−1"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "The dequantization formula is:",
   "options": [
    "x = q / s",
    "x = s × (q − z)",
    "x = q + z",
    "x = s + q"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "Int8 weights are smaller than float32 by a factor of:",
   "options": [
    "2",
    "4",
    "8",
    "16"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "The representative dataset is used to:",
   "options": [
    "Train the model",
    "Calibrate activation ranges",
    "Test accuracy only",
    "Compress the file"
   ],
   "answer": 1,
   "explain": ""
  }
 ],
 "viva": [
  {
   "q": "What is the tensor arena in TensorFlow Lite Micro?",
   "a": "A fixed RAM buffer that holds all intermediate tensors during inference; it must be large enough for the model's live activations."
  }
 ]
}
```
**Quantization** stores numbers as 8-bit integers with a **scale** s and **zero point** z: x ≈ s × (q − z). For inputs
in −1 … +1, s = 2/255 ≈ 0.007843 and z = 0, so quantize(1.0) = clamp(round(127.5)) = 127 and quantize(−1.0) = −128.

**Post-training quantization** converts a trained float model: weights become symmetric int8, biases int32, and
activation ranges are measured on a **representative dataset**. The result is about 4× smaller and runs with integer
arithmetic.

**TensorFlow Lite Micro** runs the `.tflite` FlatBuffer directly from flash: the file is compiled in as a C array
(`model_data.h`, 16-byte aligned) and all intermediate tensors live in a fixed RAM **tensor arena**.

<!-- topic -->
```json
{
 "id": "m5-edge-inference",
 "title": "Edge inference, thresholds and alarms",
 "summary": "Turning model scores into reliable decisions: thresholds, consecutive-frame filters, latching.",
 "objectives": [
  "Design a threshold and debounce rule",
  "Explain latching alarms and operator acknowledgement"
 ],
 "keyPoints": [
  "Score ≥ threshold → candidate event",
  "Require K consecutive frames to suppress spikes",
  "Latch the alarm until acknowledged",
  "Trade-off: false alarms vs missed detections"
 ],
 "tags": [
  "exp:exp15"
 ],
 "quiz": [
  {
   "q": "Scores 0.20, 0.85, 0.30, 0.82, 0.88, 0.91 with threshold 0.80 and K = 3 alarm at frame:",
   "options": [
    "1",
    "3",
    "4",
    "5"
   ],
   "answer": 3,
   "explain": "Streaks 0, 1, 0, 1, 2, 3."
  },
  {
   "q": "Requiring K consecutive frames mainly reduces:",
   "options": [
    "Latency",
    "False alarms from spikes",
    "Power",
    "Memory"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "A latched alarm turns off when:",
   "options": [
    "The vibration stops",
    "The operator acknowledges",
    "The next frame is low",
    "Wi-Fi reconnects"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "Raising the threshold from 0.80 to 0.95:",
   "options": [
    "Increases false alarms",
    "Reduces sensitivity",
    "Has no effect",
    "Makes inference faster"
   ],
   "answer": 1,
   "explain": ""
  },
  {
   "q": "A key advantage of on-device inference is:",
   "options": [
    "Works without the network",
    "Needs a GPU",
    "Larger models",
    "No sensors needed"
   ],
   "answer": 0,
   "explain": ""
  }
 ],
 "viva": [
  {
   "q": "What trade-off does the consecutive-frame rule introduce?",
   "a": "Fewer false alarms, but short real faults (shorter than K windows) can be missed and detection is delayed."
  }
 ]
}
```
A classifier produces a **confidence** between 0 and 1. A single threshold reacts to every noise spike, so edge
systems add **post-processing**: require K consecutive frames above the threshold (Exp 15 uses 0.80 and K = 3),
optionally with hysteresis, before raising an alarm.

Safety-related alarms are **latched**: once triggered they stay on until an operator acknowledges them, even if the
condition disappears. Running inference **on the device** gives millisecond reactions and keeps working without a
network.
