"""Export classes.csv to classes.json for the Android app assets."""
import csv
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent
CSV_PATH = ROOT / 'classes.csv'
OUT_JSON = ROOT / 'classes.json'
ANDROID_ASSETS = ROOT / 'android' / 'app' / 'src' / 'main' / 'assets' / 'classes.json'

def export():
    if not CSV_PATH.exists():
        print(f"Error: {CSV_PATH} not found.")
        return
    with open(CSV_PATH, 'r', encoding='utf-8') as f:
        reader = csv.DictReader(f)
        items = []
        for r in reader:
            items.append({
                'date': r.get('date', '').strip(),
                'start': r.get('start', '').strip(),
                'end': r.get('end', '').strip(),
                'course_code': r.get('course_code', '').strip().upper(),
                'group': r.get('group', '').strip().upper(),
                'room': r.get('room', '').strip(),
                'block': r.get('block', '').strip(),
                'review_required': r.get('review_required', 'NO').strip().upper()
            })
    with open(OUT_JSON, 'w', encoding='utf-8') as f:
        json.dump(items, f, indent=2)
    print(f"Exported {len(items)} classes to {OUT_JSON.name}")

    if ANDROID_ASSETS.parent.exists():
        with open(ANDROID_ASSETS, 'w', encoding='utf-8') as f:
            json.dump(items, f, indent=2)
        print(f"Updated Android assets: {ANDROID_ASSETS}")

if __name__ == '__main__':
    export()
