# Frame generation

- **Bloodframe** (github.com/ducvd89/bloodframe, MIT, see `LICENSE_bloodframe.txt`): built by `tools/android/build_framegen.sh`
  into `libbloodframe.so`, loaded only when frame generation is on. The part in the SDK is patch `99zz-wwe2k17-bloodframe.diff`.
- **MAKO FG** by Eugenio Segala (huggingface.co/eugeniosegala/MAKO-FG, CC BY-NC 4.0, **non-commercial use only**): the model that
  makes the pictures. It is not in this repository and not in the APK; the app downloads it after the player says yes.
