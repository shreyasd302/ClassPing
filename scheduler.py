"""Run once each minute from cron/worker. Live sends require approved WhatsApp template."""
import argparse
import csv
import sqlite3
from datetime import datetime
from pathlib import Path
from zoneinfo import ZoneInfo
from registration import connect
from reminders import due_notifications
from whatsapp import WhatsAppClient

ROOT = Path(__file__).resolve().parent

def run(classes_path, db_path, at):
    with open(classes_path, encoding='utf-8', newline='') as f: classes=list(csv.DictReader(f))
    client=WhatsAppClient()
    sent=0
    db = connect(db_path)
    try:
        users=[dict(row) for row in db.execute('SELECT * FROM students WHERE opted_in=1')]
        for phone,key,msg in due_notifications(classes,users,at):
            ckey=key.split('|')
            course=ckey[3]+(' ('+ckey[4]+')' if ckey[4] else '')
            start=ckey[1]+' '+ckey[2]+' IST'
            # Match original class (date/start/course/group) to get room.
            cls=next(c for c in classes if c['date']==ckey[1] and c['start']==ckey[2] and c['course_code']==ckey[3] and c['group']==ckey[4])
            # Guard against duplicate work across scheduler instances; do not mark dry runs as delivered.
            try:
                with db:
                    db.execute('INSERT INTO sent_reminders(reminder_key,status) VALUES (?,?)',(key,'pending'))
            except sqlite3.IntegrityError:
                continue
            try:
                result=client.send_reminder_template(phone,course,start,cls['room'],ckey[5])
                if result.get('dry_run'):
                    with db: db.execute('DELETE FROM sent_reminders WHERE reminder_key=?',(key,))
                else:
                    message_id=(result.get('messages') or [{}])[0].get('id')
                    with db: db.execute('UPDATE sent_reminders SET status=?,meta_message_id=?,updated_at=CURRENT_TIMESTAMP WHERE reminder_key=?',('submitted',message_id,key))
                sent+=1
            except Exception as exc:
                # Keep pending record to avoid accidentally duplicating a possibly accepted send.
                print(f'ERROR {key}: {exc}. Review pending status before retrying.')
    finally:
        db.close()
    return sent

if __name__=='__main__':
    p=argparse.ArgumentParser()
    p.add_argument('--classes',default=str(ROOT/'classes.csv'))
    p.add_argument('--db',default=str(ROOT/'classping.db'))
    p.add_argument('--at',help='YYYY-MM-DD HH:MM IST (default now)')
    args=p.parse_args()
    at=(datetime.strptime(args.at,'%Y-%m-%d %H:%M').replace(tzinfo=ZoneInfo('Asia/Kolkata')) if args.at else datetime.now(ZoneInfo('Asia/Kolkata')).replace(second=0,microsecond=0))
    print(f'Processed {run(args.classes,args.db,at)} reminder(s) at {at}')
