"""Persistent opt-in WhatsApp onboarding and timetable lookup (stdlib only)."""
import csv
import re
import sqlite3
from datetime import datetime, timedelta
from pathlib import Path
from zoneinfo import ZoneInfo

IST = ZoneInfo('Asia/Kolkata')
SECTIONS = {'A', 'B', 'C', 'D'}
PHONE_RE = re.compile(r'^\d{8,15}$')


def normalize_phone(raw):
    phone = re.sub(r'\D', '', str(raw))
    if not PHONE_RE.fullmatch(phone):
        raise ValueError('Invalid WhatsApp phone number')
    return phone


def connect(path):
    db = sqlite3.connect(str(path))
    db.row_factory = sqlite3.Row
    db.execute('PRAGMA busy_timeout=5000')
    db.execute('PRAGMA journal_mode=WAL')
    db.executescript('''
    CREATE TABLE IF NOT EXISTS students (
        phone TEXT PRIMARY KEY,
        section TEXT NOT NULL DEFAULT '',
        remind_minutes INTEGER NOT NULL DEFAULT 30,
        opted_in INTEGER NOT NULL DEFAULT 0,
        elective_groups TEXT NOT NULL DEFAULT '',
        course_codes TEXT NOT NULL DEFAULT '',
        last_inbound_at TEXT,
        updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
    );
    CREATE TABLE IF NOT EXISTS inbound_messages (
        message_id TEXT PRIMARY KEY,
        received_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
    );
    CREATE TABLE IF NOT EXISTS sent_reminders (
        reminder_key TEXT PRIMARY KEY,
        status TEXT NOT NULL,
        updated_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP,
        meta_message_id TEXT
    );
    ''')
    db.commit()
    return db


def student(db, phone):
    record = db.execute('SELECT * FROM students WHERE phone=?', (phone,)).fetchone()
    return dict(record) if record else None


def options_for_courses(classes_path):
    electives = set()
    ungrouped = set()
    with open(classes_path, newline='', encoding='utf-8') as f:
        for row in csv.DictReader(f):
            course, group = row['course_code'].upper(), row['group'].upper()
            if group and group not in SECTIONS:
                electives.add(f'{course}:{group}')
            elif not group:
                ungrouped.add(course)
    return electives, ungrouped


def format_today(db, phone, classes_path, target_date=None):
    from reminders import should_notify
    s = student(db, phone)
    if not s or not s['opted_in']:
        return 'Please register first. Reply HI to start.'
    day = target_date or datetime.now(IST).date().isoformat()
    matches = []
    with open(classes_path, newline='', encoding='utf-8') as f:
        for c in csv.DictReader(f):
            if c['date'] == day and should_notify({**s, 'opted_in': 'true'}, c):
                matches.append(c)
    matches.sort(key=lambda c: (c['start'], c['course_code']))
    if not matches:
        return f'No confirmed classes found for {day}. (Unreviewed entries are excluded.)'
    lines = [f'📅 Your classes for {day}:']
    for c in matches:
        lines.append(f"• {c['start']}–{c['end']} {c['course_code']}{' ('+c['group']+')' if c['group'] else ''} — {c['room'] or 'Room TBC'}")
    return '\n'.join(lines)


def process_message(db, phone, incoming, classes_path, message_id=None, now=None):
    """Return response text or None (duplicate webhook). Mutations committed atomically."""
    phone = normalize_phone(phone)
    raw = (incoming or '').strip()
    value = re.sub(r'\s+', ' ', raw).upper()
    now = now or datetime.now(IST)
    if message_id:
        try:
            db.execute('INSERT INTO inbound_messages (message_id) VALUES (?)', (message_id,))
        except sqlite3.IntegrityError:
            return None
    db.execute('INSERT OR IGNORE INTO students (phone) VALUES (?)', (phone,))
    db.execute('UPDATE students SET last_inbound_at=?,updated_at=CURRENT_TIMESTAMP WHERE phone=?', (now.isoformat(),phone))
    s = student(db, phone)
    reply = None
    if value in {'STOP', 'UNSUBSCRIBE', 'CANCEL'}:
        db.execute('UPDATE students SET opted_in=0 WHERE phone=?', (phone,))
        reply = '🔕 Class reminders stopped. Reply START anytime to opt in again.'
    elif value in {'HI', 'HELLO', 'HELP', 'MENU'}:
        reply = ('👋 Welcome to ClassPing!\n'
                 'To subscribe, reply: START\n'
                 'To choose your section: A, B, C, or D\n'
                 'Reminder timing: 30 or 60\n'
                 'Elective enrollment: ADD ENFD:X (example)\n'
                 'Remove elective: REMOVE ENFD:X\n'
                 'See classes: TODAY or TOMORROW\n'
                 'See settings: STATUS\n'
                 'Opt out: STOP')
    elif value == 'START':
        if not s['section']:
            reply = 'To opt in, please select your section first: A, B, C or D.'
        else:
            db.execute('UPDATE students SET opted_in=1 WHERE phone=?', (phone,))
            reply = f'✅ Subscribed to class reminders for Section {s["section"]}, {s["remind_minutes"]} minutes before class. Reply STOP anytime.'
    elif value in SECTIONS or value in {f'SECTION {x}' for x in SECTIONS}:
        section = value[-1]
        # A section selection does not itself opt the user in.
        db.execute('UPDATE students SET section=? WHERE phone=?', (section, phone))
        reply = f'✅ Section {section} saved. Reply START to consent to receiving automatic reminders. Reply 30 or 60 to choose your reminder time.'
    elif value in {'30', '60'}:
        db.execute('UPDATE students SET remind_minutes=? WHERE phone=?', (int(value),phone))
        reply = f'⏰ Reminder set to {value} minutes before class.'
    elif value.startswith('ADD ') or value.startswith('REMOVE '):
        operation, item = value.split(' ', 1)
        item = item.strip().replace(' ', '')
        groups, courses = options_for_courses(classes_path)
        if item not in groups and item not in courses:
            reply = f'Unknown elective/course: {item}. Reply ELECTIVES to see available choices.'
        else:
            field = 'elective_groups' if ':' in item else 'course_codes'
            current = {x for x in s[field].split(';') if x}
            if operation == 'ADD': current.add(item)
            else: current.discard(item)
            db.execute(f'UPDATE students SET {field}=? WHERE phone=?', (';'.join(sorted(current)),phone))
            reply = f'✅ {item} {"added" if operation == "ADD" else "removed"}. '
            if not s['opted_in']: reply += 'Reply START to opt in to reminders.'
    elif value == 'ELECTIVES':
        groups,courses = options_for_courses(classes_path)
        choices = sorted(groups | courses)
        reply = ('Elective/group options in the timetable:\n' + ', '.join(choices[:80]) +
                 (' …' if len(choices)>80 else '') + '\nReply ADD CODE:GROUP or ADD CODE to subscribe.') if choices else 'No elective groups found in the loaded timetable.'
    elif value == 'STATUS':
        s = student(db, phone)
        reply = (f'Section: {s["section"] or "not set"}\nReminders: {"ON" if s["opted_in"] else "OFF"}\n'
                 f'Lead time: {s["remind_minutes"]} min\n'
                 f'Electives: {s["elective_groups"] or "none"}\nOther courses: {s["course_codes"] or "none"}')
    elif value in {'TODAY', 'TOMORROW'}:
        day=(now.date()+timedelta(days=1 if value=='TOMORROW' else 0)).isoformat()
        reply=format_today(db,phone,classes_path,day)
    else:
        reply = 'Sorry, I did not understand. Reply MENU to see available commands.'
    db.commit()
    return reply
