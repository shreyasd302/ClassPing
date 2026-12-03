import csv
from datetime import datetime, timedelta

def test_timetable():
    with open('classes.csv', encoding='utf-8') as f:
        rows = [r for r in csv.DictReader(f) if 'Term 2' in r['source']]

    print(f"=== Term 2 (Block 10 & 11) Timetable Test ===")
    print(f"Total extracted classes from this timetable: {len(rows)}\n")

    lead_minutes = 30

    for section in ['A', 'B', 'C', 'D']:
        sec_classes = [r for r in rows if r['group'] == section]
        print(f"--- Section {section}: {len(sec_classes)} classes total ---")
        
        # Group by week/block
        blocks = {}
        for c in sec_classes:
            blocks.setdefault(c['block'], []).append(c)

        for block_name, bclasses in blocks.items():
            print(f"\n  📁 {block_name}:")
            for c in bclasses:
                # Compute exact reminder notification time
                start_dt = datetime.strptime(f"{c['date']} {c['start']}", "%Y-%m-%d %H:%M")
                remind_dt = start_dt - timedelta(minutes=lead_minutes)
                
                print(f"    • {c['date']} ({start_dt.strftime('%a')}) | Class: {c['start']}–{c['end']} | Course: {c['course_code']} | 📍 Room: {c['room']}")
                print(f"      🔔 Notification triggers at: {remind_dt.strftime('%H:%M')} IST ({lead_minutes}m before)")
        print("\n" + "="*50 + "\n")

if __name__ == '__main__':
    test_timetable()
