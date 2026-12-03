"""Local reminder preview engine. Never sends WhatsApp messages.

Users CSV schema: phone,section,remind_minutes,opted_in,elective_groups,course_codes
Example: +919999999999,D,30,true,ENFD:X;MNAC:Y,NPSD

Usage: python reminders.py classes.csv students.csv --at '2026-11-23 07:30'
"""
import argparse,csv
from datetime import datetime, timedelta
from zoneinfo import ZoneInfo
IST=ZoneInfo('Asia/Kolkata')

def should_notify(user,cls):
    if str(user.get('opted_in','')).lower() not in ('yes','true','1'):return False
    if cls.get('review_required')=='YES':return False
    section=user.get('section','').strip().upper()
    course=cls['course_code']; group=cls['group'].upper()
    enrolled_courses={v.strip().upper() for v in user.get('course_codes','').split(';') if v.strip()}
    enrolled_groups={v.strip().upper() for v in user.get('elective_groups','').split(';') if v.strip()}
    if group in ('A','B','C','D'):return group==section
    if group:return f'{course}:{group}' in enrolled_groups
    return course in enrolled_courses

def due_notifications(classes,users,now):
    """Yield (phone, stable_reminder_key, text) for exact minute due. Caller must persist key after successful send."""
    for c in classes:
        if not c['room']:continue
        start=datetime.fromisoformat(c['date']+'T'+c['start']).replace(tzinfo=IST)
        for u in users:
            if not should_notify(u,c):continue
            try:lead=int(u.get('remind_minutes','30'))
            except ValueError:continue
            if start-timedelta(minutes=lead) != now.replace(second=0,microsecond=0):continue
            phone=u['phone'].strip()
            key='|'.join([phone,c['date'],c['start'],c['course_code'],c['group'],str(lead)])
            msg=(f'📚 Class reminder: {c["course_code"]}'+(f' (Group {c["group"]})' if c['group'] else '')+f' starts in {lead} minutes.\n🕒 {c["start"]}–{c["end"]} IST\n📍 Room: {c["room"]}')
            yield phone,key,msg

def main():
    p=argparse.ArgumentParser();p.add_argument('classes');p.add_argument('students');p.add_argument('--at',required=True,help='YYYY-MM-DD HH:MM in IST');args=p.parse_args()
    with open(args.classes,encoding='utf-8',newline='') as f:classes=list(csv.DictReader(f))
    with open(args.students,encoding='utf-8',newline='') as f:users=list(csv.DictReader(f))
    at=datetime.strptime(args.at,'%Y-%m-%d %H:%M').replace(tzinfo=IST)
    due=list(due_notifications(classes,users,at))
    if not due:print('No reminders due.')
    for phone,key,msg in due:print(f'\nTO {phone} | {key}\n{msg}')
if __name__=='__main__':main()
