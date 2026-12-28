# DK Pro Template Factory

500 one-tap templates in 10 sections (50 each), downloaded by the app (`CloudTemplates.kt`).
Templates already in the app (`OneTapTemplates.kt`) are only referenced as `builtinRefs`, never duplicated.

| file | section |
|---|---|
| 01_cartoon_2d_story.json | कार्टून स्टोरी |
| 02_facts_mystery_shorts.json | फ़ैक्ट्स / मिस्ट्री |
| 03_vlog_travel.json | प्रो व्लॉग / ट्रैवल |
| 04_talking_head_creator.json | टॉकिंग हेड क्रिएटर |
| 05_reels_velocity_beatsync.json | रील्स वेलोसिटी / बीट |
| 06_cinematic_mass_entry.json | सिनेमैटिक मास एंट्री (21:9) |
| 07_business_ecommerce.json | बिज़नेस / ई-कॉमर्स |
| 08_emotional_lyrical_status.json | इमोशनल / लिरिकल स्टेटस |
| 09_gaming_action_montage.json | गेमिंग / एक्शन मोंटाज |
| 10_festivals_wedding_events.json | त्योहार / शादी / इवेंट |

- `templates_index.json`: every template (builtin + cloud) with sceneTags, hasFacePriority, lightingMatch, durationRangeSec.
- `asset_manifest.json`: SFX, BGM, LUT, effect and font files the templates use (all downloaded on first use).
- `tools/template_factory.py`: generator + `ProQualityValidator` (cubic-bezier easing, skin-safe LUTs, face retouch,
  fonts / safe zones, the 5 pro SFX, BGM ducking 18 %, micro zoom <= 1.06, no heavy shake / glitch outside action).

```
python3 templates/tools/template_factory.py           # regenerate + validate
python3 templates/tools/template_factory.py --check   # validate only
python3 templates/tools/template_factory.py --export-cube OUT   # .cube files of the LUTs used
```
