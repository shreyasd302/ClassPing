import csv
import sqlite3
import tempfile
import unittest
from datetime import datetime
from pathlib import Path
from zoneinfo import ZoneInfo
from registration import connect, process_message, student
from scheduler import run

ROOT=Path(__file__).resolve().parent
NOW=datetime(2026,11,23,7,30,tzinfo=ZoneInfo('Asia/Kolkata'))
class RegistrationTests(unittest.TestCase):
    def setUp(self):
        self.temp=tempfile.TemporaryDirectory()
        self.dbpath=Path(self.temp.name)/'bot.db'
        self.db=connect(self.dbpath)
        self.phone='919888888888'
    def tearDown(self):
        self.db.close()
        self.temp.cleanup()
    def say(self,s,message_id=None):return process_message(self.db,self.phone,s,ROOT/'classes.csv',message_id=message_id,now=NOW)
    def test_opt_in_and_stop(self):
        self.assertIn('select your section',self.say('START'))
        self.say('A')
        self.assertEqual(student(self.db,self.phone)['opted_in'],0)
        self.say('30'); self.say('START')
        self.assertEqual(student(self.db,self.phone)['opted_in'],1)
        self.assertIn('NEGA',self.say('TODAY'))
        self.say('STOP')
        self.assertEqual(student(self.db,self.phone)['opted_in'],0)
    def test_duplicate_message(self):
        self.say('A', 'wamid.1')
        self.assertIsNone(self.say('STOP','wamid.1'))
    def test_elective_add_remove(self):
        choices=self.say('ELECTIVES')
        self.assertIn('ENFD:',choices)
        self.say('ADD ENFD:X')
        self.assertEqual(student(self.db,self.phone)['elective_groups'],'ENFD:X')
        self.say('REMOVE ENFD:X')
        self.assertEqual(student(self.db,self.phone)['elective_groups'],'')
    def test_scheduler_dry_run(self):
        self.say('A'); self.say('START')
        self.assertEqual(run(ROOT/'classes.csv',self.dbpath,NOW),1)
        # Dry-run does not permanently mark delivery; can be re-previewed.
        self.assertEqual(run(ROOT/'classes.csv',self.dbpath,NOW),1)

if __name__=='__main__':unittest.main()
