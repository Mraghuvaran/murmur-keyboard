import json
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
PACKS = {
    # New TinyASR v11 English model (TZF8, ~33.7 MiB, punctuation + capitalization built in).
    # The engine also recognizes en-CA, en-GB and en-AU from this file; the app exposes the
    # default en-US variant as "English" so the language picker stays one entry per language.
    "en": [("en-US", "English")],
    "en-ru-uk": [("en", "English"), ("ru", "Russian"), ("uk", "Ukrainian")],
    "en-es-it-pt": [("en", "English"), ("es", "Spanish"), ("it", "Italian"), ("pt", "Portuguese")],
    "en-fa": [("en", "English"), ("fa", "Persian")],
    "en-km": [("en", "English"), ("km", "Khmer")],
    "fr-de": [("fr", "French"), ("de", "German")],
    "hi-mr-ur": [("hi", "Hindi"), ("mr", "Marathi"), ("ur", "Urdu")],
    "gu-bn-pa-si-or-as": [("gu", "Gujarati"), ("bn", "Bengali"), ("pa", "Punjabi"), ("si", "Sinhala"), ("or", "Odia"), ("as", "Assamese")],
    "bg-sr-hr-bs-sl-mk": [("bg", "Bulgarian"), ("sr", "Serbian"), ("hr", "Croatian"), ("bs", "Bosnian"), ("sl", "Slovenian"), ("mk", "Macedonian")],
    "pl-cs-sk": [("pl", "Polish"), ("cs", "Czech"), ("sk", "Slovak")],
    "ro-sq": [("ro", "Romanian"), ("sq", "Albanian")],
    "lt-lv": [("lt", "Lithuanian"), ("lv", "Latvian")],
    "ka-hy": [("ka", "Georgian"), ("hy", "Armenian")],
    "kk-ky": [("kk", "Kazakh"), ("ky", "Kyrgyz")],
    "ta-te-kn-ml": [("ta", "Tamil"), ("te", "Telugu"), ("kn", "Kannada"), ("ml", "Malayalam")],
    "nl-sv-no-da-is-af": [("nl", "Dutch"), ("af", "Afrikaans"), ("sv", "Swedish"), ("da", "Danish"), ("nb", "Norwegian"), ("is", "Icelandic")],
    "hu-fi-et": [("hu", "Hungarian"), ("fi", "Finnish"), ("et", "Estonian")],
    "id-ms": [("id", "Indonesian"), ("ms", "Malay")],
    "th-lo": [("th", "Thai"), ("lo", "Lao")],
    "tr-az": [("tr", "Turkish"), ("az", "Azerbaijani")],
    "uz": [("uz-Latn", "Uzbek · Latin"), ("uz-Cyrl", "Uzbek · Cyrillic")],
    "ku": [("ku-Kurmanji", "Kurdish · Kurmanji"), ("ku-Sorani", "Kurdish · Sorani")],
    "yue": [("yue", "Cantonese")],
    "zh": [("zh", "Chinese · Simplified"), ("zh-Hant", "Chinese · Traditional")],
    "ja": [("ja", "Japanese")],
    "ko": [("ko", "Korean")],
    "my": [("my", "Burmese")],
    "vi": [("vi", "Vietnamese")],
    "am": [("am", "Amharic")],
    "ar": [("ar", "Arabic")],
    "be": [("be", "Belarusian")],
    "bn": [("bn", "Bengali")],
    "el": [("el", "Greek")],
    "fa": [("fa", "Persian")],
    "he": [("he", "Hebrew")],
    "mn": [("mn", "Mongolian")],
    "tg": [("tg", "Tajik")],
    "tk": [("tk", "Turkmen")],
    "tt-ba": [("tt", "Tatar"), ("ba", "Bashkir")],
}

url = "https://huggingface.co/api/models/TelegramMessenger/TinyASR/tree/main/models?recursive=true&expand=true"
items = json.load(urllib.request.urlopen(url))
files = {item["path"].split("/")[-1]: item for item in items if item.get("type") == "file"}
result = []
for pack, languages in PACKS.items():
    filename = f"{pack}.tzf.gz"
    meta = files[filename]
    result.append({
        "id": pack,
        "fileName": filename,
        "bytes": meta["size"],
        "sha256": meta["lfs"]["oid"],
        "languages": [{"code": code, "name": name} for code, name in languages],
    })
out = ROOT / "app/src/main/assets/models.json"
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(json.dumps(result, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
print(f"Wrote {len(result)} language packs to {out}")
