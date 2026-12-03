"""ClassPing: timetable importer for BITSoM XLSX and text-based PDF layouts.

Install: pip install artifact-tool pymupdf
Usage: python parser.py timetable.xlsx --output classes.csv --warnings warnings.txt
"""
import argparse
import csv
import re
from datetime import datetime
from pathlib import Path

TIME_RE = re.compile(r'\b(\d{1,2}[:.]\d{2})\s*[-–]\s*(\d{1,2}[:.]\d{2})', re.I)
COURSE_RE = re.compile(r'^([A-Z]{3,5})(?:_([A-Z]))?$')
DATE_RE = re.compile(r'^(Monday|Tuesday|Wednesday|Thursday|Friday|Saturday|Sunday),?\s+([A-Za-z]{3,9})\s+(\d{1,2})$',re.I)
YEAR = 2026
HEADERS = ['date','start','end','course_code','group','room','block','source','review_required']

def clean(v): return str(v).strip() if v is not None else ''
def parse_times(value):
    m = TIME_RE.search(value)
    if not m:return None
    return tuple(x.replace('.',':').zfill(5) for x in m.groups())
def parse_day(value, year, warnings=None):
    m=DATE_RE.match(value)
    if not m:return None
    day,mon,num=m.groups()
    try:
        d=datetime.strptime(f'{num} {mon[:3]} {year}','%d %b %Y').date()
    except Exception:
        return None
    if warnings is not None and d.strftime('%A').lower()!=day.lower():
        warnings.append(f'DATE MISMATCH: {value!r} in year {year} is {d:%A}. Verify source before sending reminders.')
    return d.isoformat()
def parse_code(value, known=None):
    m=COURSE_RE.match(value)
    if not m:return None
    if known and m.group(1) not in known:return None
    if m.group(1) in ('EXAM','HOLI','F01','F02','S01','S02','S03','S04'):return None
    return m.group(1),m.group(2) or ''

def parse_excel(path):
    entries=[]; warnings=[]
    try:
        from artifact_tool import Blob,SpreadsheetFile
        wb=SpreadsheetFile.import_xlsx(Blob.load(str(path)))
        sheets = [wb.worksheets.get_item_at(i) for i in range(100) if True]
        get_vals = lambda s: s.get_range('A1:AZ250').values
    except ImportError:
        import openpyxl
        wb = openpyxl.load_workbook(str(path), data_only=True)
        sheets = wb.worksheets
        get_vals = lambda s: [[cell.value for cell in row] for row in s.iter_rows(max_row=250, max_col=52)]

    for sheet in sheets:
        try:
            vals = get_vals(sheet)
        except Exception:
            break
        sheet_name = getattr(sheet, 'name', getattr(sheet, 'title', 'Sheet'))
        known={clean(r[3]) for r in vals if len(r)>4 and clean(r[4]).lower() in ('core','waw','elective') and clean(r[3])}
        if not known:warnings.append(f'{sheet_name}: course-code legend missing; parsing all matching codes')
        block=''; day_ranges=[]; rooms={}
        for i,row in enumerate(vals):
            c0=clean(row[0]); dates=[]
            for j,cell in enumerate(row):
                v=clean(cell)
                if DATE_RE.match(v): dates.append((j,v))
            if dates:
                if 'Block' in c0:block=c0
                elif 'Exam' in c0:block=c0
                day_ranges=[];rooms={}
                for k,(col,rawdate) in enumerate(dates):
                    last=dates[k+1][0] if k+1<len(dates) else len(row)
                    day_ranges.append((col,last,parse_day(rawdate,2027,warnings)))
                continue
            if c0.startswith('Block') and not dates:block=c0
            if not day_ranges:continue
            if not c0:
                # room label row, e.g. F01, F02, S03
                for j,v in enumerate(row):
                    vv=clean(v)
                    if re.fullmatch(r'[FSO]0\d',vv,re.I):
                        rooms[j]=vv.upper()
                        if vv.upper().startswith('SO'):warnings.append(f'UNVERIFIED ROOM: {vv!r} in Excel; confirm whether S04 was intended')
                continue
            times=parse_times(c0)
            if not times:continue
            for startcol,endcol,day in day_ranges:
                if not day:continue
                for j in range(max(startcol,1),endcol):
                    value=clean(row[j]); code=parse_code(value,known or None)
                    if not code:continue
                    course,group=code
                    room=rooms.get(j,'')
                    if not room:warnings.append(f'MISSING ROOM: {day} {value} (Excel column {j+1})')
                    entries.append(dict(date=day,start=times[0],end=times[1],course_code=course,group=group,room=room,block=block,source=path.name))
    return entries,warnings

def parse_pdf(path):
    import fitz
    path = Path(path)
    doc = fitz.open(str(path))
    entries = []
    warnings = []
    for pagenum, page in enumerate(doc):
        lines = []
        for block in page.get_text('dict')['blocks']:
            for line in block.get('lines', []):
                txt = ''.join(s['text'] for s in line['spans']).strip()
                if txt:
                    lines.append((line['bbox'][1], line['bbox'][0], txt))
        lines.sort()

        year = 2026
        date_rows = [(y, x, t) for y, x, t in lines if DATE_RE.match(t)]
        if not date_rows:
            warnings.append(f'Page {pagenum+1}: no readable date headings; scanned/image-only PDFs need OCR or Excel export')
            continue

        mondays = sorted(y for y, x, t in date_rows if t.startswith('Monday'))
        if not mondays:
            mondays = [date_rows[0][0]]

        for wi, week_y in enumerate(mondays):
            next_week = mondays[wi+1] if wi+1 < len(mondays) else page.rect.height
            week_dates = []
            for y, x, t in date_rows:
                if abs(y - week_y) < 12:
                    dt = parse_day(t, year, warnings)
                    if dt:
                        week_dates.append((x, dt))
            if not week_dates:
                continue
            week_dates.sort(key=lambda a: a[0])

            # Resolve actual header for week
            block = ''
            heading = [t for y, x, t in lines if abs(y - week_y) < 15 and ('Block ' in t or 'Week' in t)]
            if heading:
                block = heading[0]

            # Venues in this week band
            venue_candidates = []
            for y, x, t in lines:
                if week_y < y < next_week:
                    for v in re.findall(r'[FSO]0\d', t, re.I):
                        venue_candidates.append((y, x, v.upper()))

            # Times in this week band
            time_candidates = []
            for y, x, t in lines:
                if week_y < y < next_week:
                    tm = parse_times(t)
                    if tm and x < (week_dates[0][0] + 60):
                        time_candidates.append((y, tm))

            for y, x, t in lines:
                if not (week_y < y < next_week):
                    continue
                cm = parse_code(t, None)
                if not cm:
                    continue

                # Match closest time slot
                if not time_candidates:
                    continue
                time_matches = sorted(time_candidates, key=lambda a: abs(a[0] - y))
                if abs(time_matches[0][0] - y) > 25:
                    continue
                start, end = time_matches[0][1]

                # Match closest date column
                closest_date = min(week_dates, key=lambda a: abs(a[0] - x))
                if abs(closest_date[0] - x) > 75:
                    continue
                date_val = closest_date[1]

                # Match closest venue above this cell
                valid_venues = [v for v in venue_candidates if v[0] < y and abs(v[1] - x) < 55]
                room = min(valid_venues, key=lambda v: (y - v[0]) + abs(v[1] - x) * 2)[2] if valid_venues else ''

                entries.append(dict(
                    date=date_val,
                    start=start,
                    end=end,
                    course_code=cm[0],
                    group=cm[1],
                    room=room,
                    block=block,
                    source=path.name
                ))
    return entries, warnings

def import_file(path):
    path=Path(path)
    if path.suffix.lower() in ('.xlsx','.xlsm'):return parse_excel(path)
    if path.suffix.lower()=='.pdf':return parse_pdf(path)
    raise ValueError('Only .xlsx, .xlsm and text-based .pdf supported')

def normalize(rows):
    unique={}
    for r in rows:
        key=tuple(r[k] for k in ('date','start','end','course_code','group','room'))
        unique[key]=r
    return sorted(unique.values(),key=lambda r:(r['date'],r['start'],r['course_code'],r['group']))

def main():
    p=argparse.ArgumentParser();p.add_argument('files',nargs='+');p.add_argument('--output',default='classes.csv');p.add_argument('--warnings',default='warnings.txt');args=p.parse_args()
    rows=[];warnings=[]
    for f in args.files:
        extracted,issues=import_file(f);rows+=extracted;warnings+=issues
        print(f'{Path(f).name}: extracted {len(extracted)} classes, {len(issues)} warnings')
    rows=normalize(rows)
    invalid_dates=set()
    for warning in warnings:
        if warning.startswith('DATE MISMATCH:'):
            m=re.search(r"'[^']+?' in year (\d+)",warning)
            d=re.search(r"'([^']+)'",warning)
            if m and d:
                invalid_dates.add(datetime.strptime(d.group(1).split(', ',1)[1]+ ' '+m.group(1),'%b %d %Y').date().isoformat())
    for r in rows:
        r['review_required']='YES' if r['date'] in invalid_dates or not r['room'] or r['room'].startswith('SO') else 'NO'
    with open(args.output,'w',newline='',encoding='utf-8') as f:
        w=csv.DictWriter(f,fieldnames=HEADERS);w.writeheader();w.writerows(rows)
    Path(args.warnings).write_text('\n'.join(sorted(set(warnings)))+'\n',encoding='utf-8')
    print(f'Wrote {len(rows)} unique classes to {args.output}; {len(set(warnings))} unique issues in {args.warnings}')
if __name__=='__main__':main()
