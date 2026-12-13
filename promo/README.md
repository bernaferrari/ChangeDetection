# ChangeDetection promo

Run `uv run --python 3.12 promo/render.py` from the repository root with FFmpeg on PATH.
The render writes both 20-second MP4s, PNG covers and a stereo WAV to
`output/promo/final/`. Add `--proof` to regenerate just the covers and two
eight-frame storyboards.

The opening product listing is an illustration. The other product shots use the
English Android captures in `store-listing/en-US/raw/phone/light`. The enlarged
comparisons use crops from those same captures. Check the crops in `device()`
if you replace the screenshots.

Edit the headlines in `scene()`, the closing message in `identity()`, and the
cut times in `times`. Both layouts share a 120 BPM instrumental and sound effects
synthesized in `score.py`. The refresh taps, notification and transitions have
timings in the score that should move with those cuts.
