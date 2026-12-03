"""Fills in the reasons the bootstrap left as TODO in android/strings/map.json (ADR 0009 §3.3)."""
import io, json, sys

path = sys.argv[1]
m = json.load(io.open(path, encoding="utf-8"))
S, I = m["strings"], m["iosOnly"]

NOT_IN_CATALOG = "iOS uses this text (String(localized:)) but it is not in App/Localizable.xcstrings yet; map it once it is"
android_why = {
    "recovery_": NOT_IN_CATALOG,
    "unit_mi": "unit symbol; iOS gets it from MeasurementFormatter",
    "unit_ft": "unit symbol; iOS gets it from MeasurementFormatter",
    "unit_m": "unit symbol; iOS gets it from MeasurementFormatter",
    "unit_km": "unit symbol; iOS gets it from MeasurementFormatter",
    "highest_point_line": "one string for iOS's two ('Highest point · %@ · km %@' / 'mile %@'): the unit word is an argument",
    "back": "Android navigation bar back button label (iOS draws its own back button)",
    "area_label": "the core fills %s (AndroidCore areaFormat); iOS key '%@ area'",
    "date_at_time": "Android joins localized date and time; iOS formats them in one call",
    "map_outside_window": NOT_IN_CATALOG,
    "see_pro": NOT_IN_CATALOG,
    "roadprint_pro": "Android paywall stub until Play billing (B6)",
    "pro_unavailable": "Android paywall stub until Play billing (B6); iOS shows it when offers fail",
    "print_summit_label": "iOS 'Highest point · %@' is built in PrintCardContent; same text",
    "card_trips": "the number arrives formatted (%s); iOS key '%lld trips'",
    "format_video_pro": "iOS builds it from '%@ · Pro'",
    "notification_": "Android foreground-service notification; iOS has none",
    "storage_unavailable_message": NOT_IN_CATALOG,
    "debug_add_sample": "debug builds only",
}
for name, entry in S.items():
    if name.startswith("//") or "why" not in entry or not entry["why"].startswith("TODO"):
        continue
    for prefix, why in android_why.items():
        if name == prefix or (prefix.endswith("_") and name.startswith(prefix)):
            entry["why"] = why
            break

ios_why = {
    "iCloud": "iCloud sync has no Android twin (PARITY_SPEC §12, ADR 0008)",
    "Trips will stay only on this phone.": "iCloud sync off alert; no Android twin (ADR 0008)",
    "Turn off": "iCloud sync off alert; no Android twin (ADR 0008)",
    "Your trips are safe on this phone.": "iCloud storage full banner; no Android twin (ADR 0008)",
    "Sign in to iCloud": "iCloud banner; no Android twin (ADR 0008)",
    "Tokens": "debug token gallery (iOS only)", "End of tokens": "debug token gallery (iOS only)",
    "Buttons": "debug token gallery (iOS only)", "Colours": "debug token gallery (iOS only)", "Typography": "debug token gallery (iOS only)",
    "Disabled": "debug token gallery (iOS only)", "Normal": "debug token gallery (iOS only)", "Pressed": "debug token gallery (iOS only)",
    "Primary": "debug token gallery (iOS only)", "Secondary": "debug token gallery (iOS only)", "Segment": "debug token gallery (iOS only)",
    "RoadPrint 0123456789": "debug token gallery (iOS only)", "About": "debug token gallery (iOS only)",
    "Import test file": "debug UI-test import (iOS only)", "Replay finished": "debug replay (iOS only)",
    "Altitude": "Swift Charts axis names (accessibility); Android chart reads its values directly",
    "Distance": "Swift Charts axis names (accessibility); Android chart reads its values directly",
    "Route": "debug map gallery (iOS only)",
    "Career km": "Print card career stat; shown only with a starting career distance (unset in release, PARITY_SPEC §15.10)",
    "Career miles": "Print card career stat; shown only with a starting career distance (unset in release, PARITY_SPEC §15.10)",
    "The Terrain card: your run across the land in 3D.": "paywall benefit; Android paywall arrives with B6",
    "Made with Natural Earth. Free vector and raster map data at naturalearthdata.com.": "older credits text, unused",
    "%@ area": "Android area_label (core placeholder %s)",
    "%@ · Pro": "Android format_video_pro and the locked style label",
    "%lld trips": "Android card_trips (formatted number)",
    "Highest point · %@ · km %@": "Android highest_point_line",
    "Highest point · %@ · mile %@": "Android highest_point_line",
    "RoadPrint can't save trips right now, so recording is turned off. Restart the app or free up space on your iPhone.":
        "Android storage_unavailable_message (curly apostrophe, 'phone')",
}
for key in list(I):
    if not I[key].startswith("TODO"):
        continue
    for prefix, why in ios_why.items():
        if key == prefix or key.startswith(prefix):
            I[key] = why
            break

# Stale catalog entries (no Swift code uses them): iOS should delete them.
for key in ["End it at the stop?", "This trip has been parked for hours. End it where you stopped?"]:
    if key in I:
        I[key] = "stale catalog entry: no Swift code uses it (delete it from the catalog)"
# iOS strings Android now uses too (accessibility names and the storage error).
new = {"a11y_card_style": "Card style", "opens_settings": "Opens Settings", "picker_area": "Part of the world",
       "picker_period": "Period", "picker_year": "Year", "picker_place": "Place", "picker_road": "Road",
       "storage_error_default": "Your trips could not be opened."}
if any(k not in S for k in new):
    S["// accessibility"] = "Accessibility names and the storage error, as iOS"
for name, key in new.items():
    if name not in S:
        S[name] = {"ios": key}
    I.pop(key, None)

io.open(path, "w", encoding="utf-8", newline="\n").write(json.dumps(m, ensure_ascii=False, indent=2) + "\n")
left = [k for k, v in S.items() if isinstance(v, dict) and v.get("why", "").startswith("TODO")] + [k for k, v in I.items() if v.startswith("TODO")]
print("TODO left:", left)
