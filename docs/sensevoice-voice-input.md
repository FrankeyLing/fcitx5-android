# SenseVoice voice input

The keyboard can run the pinned [SenseVoice.cpp](https://github.com/lovemefan/SenseVoice.cpp) runtime locally when the user holds the space key. The Android integration is deliberately separated from the existing Fcitx JNI library:

- Runtime source is the MIT-licensed SenseVoice.cpp submodule at commit `6503f51c2357034e1443c86dabeb24ad026c4b45`.
- Its ggml submodule is pinned by the upstream repository and is built as a CPU-only static dependency for all four Android ABIs. The Android wrapper keeps the upstream core on C++17 because this pinned source still uses `std::result_of`.
- The JNI boundary accepts an opaque recognizer handle and 16-bit PCM, then returns UTF-8 text. Native model state is serialized with a mutex and released explicitly on service shutdown.

## Model provisioning

The Q4 GGUF model is **not bundled** in the APK. Import `sense-voice-small-q4_k.gguf` from the keyboard behavior settings. The importer streams it to the app-private `filesDir/models` directory, limits the input to 512 MiB, writes a SHA-256 provenance file, and atomically replaces the active model only after the complete file has been written. The model must be obtained from a source whose distribution terms permit use; the upstream runtime license does not automatically determine the model's license. Record the download URL, model revision, license, and SHA-256 when distributing a model to a device.

The upstream runtime and example model references are:

- Runtime: <https://github.com/lovemefan/SenseVoice.cpp>
- Q4 model page: <https://huggingface.co/lovemefan/sense-voice-gguf>
- Alternative model page: <https://www.modelscope.cn/models/lovemefan/SenseVoiceGGUF>

The vendored runtime's MIT notice is at `app/src/main/cpp/third_party/SenseVoice.cpp/LICENSE` and must remain with source redistributions.

## Hold-to-speak behavior

Choose **Space key long press behavior → Hold to speak with SenseVoice**. The settings page explains and requests `RECORD_AUDIO`; declining the request leaves the previous long-press behavior unchanged. A short space tap still inserts a normal space. Once the configured long-press threshold is reached, the space action is consumed and recording begins. Releasing the key stops capture, runs one final full-window recognition, and commits the result. During capture, drafts replace one composing span rather than appending repeated partial strings.

Capture uses `AudioRecord` at 16 kHz, mono, PCM-16. Each buffer has its DC offset removed before a conservative peak/RMS gate. A silent or nearly silent capture skips both draft and final inference, preventing punctuation-only model output from being committed; this gate is not a speech segmenter and does not replace future VAD work. Recognition is segmented/full-window inference with a 15-second cap. Q4 quantization reduces model size but does not make this upstream API intrinsically streaming; drafts therefore trade latency for repeated full-window inference. A later implementation can add explicit VAD segmentation without changing the JNI contract.

Capture diagnostics log lifecycle milestones plus sample count, peak/RMS levels, signal detection, and result length, but never log recognized text. This makes microphone/model failures diagnosable without copying dictated content into logcat.

Voice input is disabled for password and sensitive editor fields. Input lifecycle changes and service shutdown cancel capture, clear any composing draft, stop/release `AudioRecord`, and destroy the native recognizer. Audio remains on-device; this feature has no network upload path.

## Validation limits

The project build verifies the JNI and runtime compilation for `arm64-v8a`, `armeabi-v7a`, `x86`, and `x86_64`. Functional transcription requires a real compatible Q4 GGUF file and a microphone-capable target. Without that separately provisioned model, emulator checks can verify installation and the settings/permission path only; they cannot establish recognition quality or end-to-end voice transcription.
