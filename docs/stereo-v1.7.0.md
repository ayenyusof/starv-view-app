# Stereo hardware validation
Separate app ID .stereo and branch experimental/starv-stereo; v1.6.2 untouched. Close other StarV apps before using USB controls. No new HID commands or capture; existing 3D switch is manual.
1. AR Space > Stereoscopic 3D Explorer. Scan and copy report in 2D.
2. Stop preview, enable existing Glasses > 3D (side-by-side) switch if available; rescan. No forced display mode.
3. Select external display, start 60s preview. Test seated. Briefly cover each eye separately without pressure, check L/R; stop if uncomfortable.
4. Zero disparity must fuse comfortably before testing a tiny disparity.
5. Copy report; report actual optical result, not merely resolution. Check active mode and presentation surface independently.
6. Stop; switch back to 2D. No head tracking or VR runtime in this milestone.
